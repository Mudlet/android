package org.mudlet.android.protocol

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** The phone's side of pairing with Mudlet on a PC and connecting to it, against a stand-in for WebRTC. */
class RemoteLinkTest {
    private val pool = Executors.newCachedThreadPool()
    private val secret = ByteArray(32) { it.toByte() }
    private val pcFingerprint = "AB:".repeat(31) + "CD"
    private val pairing = RemotePairing("wss://intro.example.org/ws", "AAAAAAAAAAAAAAAAAAAAAA", pcFingerprint, secret)

    @After
    fun tearDown() {
        pool.shutdownNow()
    }

    // WebRTC as the phone sees it, with the test as the introducing server and the PC
    private class FakeRtc(private val gathers: Boolean = true, private val socketOpens: Boolean = true) : Rtc {
        val phoneFingerprint = "11:".repeat(31) + "22"
        val toIntroducer = LinkedBlockingQueue<JSONObject>()
        val toPc = LinkedBlockingQueue<String>()
        val answers = LinkedBlockingQueue<String>()
        val peers = LinkedBlockingQueue<PeerEvents>()
        val closedPeers = LinkedBlockingQueue<Int>()
        val closedSockets = LinkedBlockingQueue<Int>()

        @Volatile var socket: SocketEvents? = null

        // Set, it answers each offer as the paired PC would and opens the channel
        @Volatile var pcAnswers: ((offer: JSONObject, socket: SocketEvents, peer: PeerEvents) -> Unit)? = null
        private var n = 0

        override fun offer(iceServers: List<String>, label: String, events: PeerEvents): RtcPeer {
            assertEquals("mudlet", label)
            val number = ++n
            peers.put(events)
            if (gathers) Thread { events.onGathered(sdp(phoneFingerprint)) }.start()
            return object : RtcPeer {
                val closed = AtomicBoolean()
                override fun localDescription() = sdp(phoneFingerprint)
                override fun answer(sdp: String) = answers.put(sdp)
                override fun send(text: String) = !closed.get() && toPc.add(text)
                override fun path() = "host host"
                override fun close() {
                    // Not put(), which throws on a thread that was interrupted
                    if (closed.compareAndSet(false, true)) closedPeers.add(number)
                }
            }
        }

        override fun webSocket(url: String, caFile: String?, events: SocketEvents): RtcSocket {
            socket = events
            Thread { if (socketOpens) events.onOpen() else events.onError("connection refused") }.start()
            val peer = peers.last()
            return object : RtcSocket {
                override fun send(text: String): Boolean {
                    val offer = JSONObject(text)
                    toIntroducer.put(offer)
                    pcAnswers?.let { answer -> Thread { answer(offer, events, peer) }.start() }
                    return true
                }
                override fun close() = closedSockets.put(1)
            }
        }

        companion object {
            fun sdp(fingerprint: String) = "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\na=group:BUNDLE 0\r\n" +
                "m=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\nc=IN IP4 0.0.0.0\r\n" +
                "a=fingerprint:sha-256 $fingerprint\r\na=setup:actpass\r\na=sctp-port:5000\r\n"
        }
    }

    private fun answer(fingerprint: String) = JSONObject().put("t", "answer").put("sdp", FakeRtc.sdp(fingerprint)).toString()

    private fun connector(rtc: Rtc, openMs: Long = 5000, quietMs: Long = 60_000) = RemoteConnector(pairing, rtc, gatherMs = 2000, openMs = openMs, quietMs = quietMs)

    private fun connecting(c: RemoteConnector): Future<Transport> = pool.submit<Transport> { c.connect() }

    private fun refusal(future: Future<Transport>): RemoteRefusal {
        try {
            future.get(10, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is RemoteException) return cause.refusal
            throw e
        }
        throw AssertionError("connected, where it should have been refused")
    }

    private fun link(): String {
        val json = JSONObject()
            .put("s", "wss://intro.example.org/ws")
            .put("id", "AAAAAAAAAAAAAAAAAAAAAA")
            .put("fp", pcFingerprint.lowercase())
            .put("k", Base64.getUrlEncoder().withoutPadding().encodeToString(secret))
        return "https://intro.example.org/#" + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toString().toByteArray())
    }

    @Test
    fun aPairingLinkAsMudletMakesItIsRead() {
        val read = RemotePairing.parse(link())
        assertNotNull(read)
        assertEquals("wss://intro.example.org/ws", read!!.server)
        assertEquals("AAAAAAAAAAAAAAAAAAAAAA", read.id)
        assertEquals(pcFingerprint, read.fingerprint)
        assertArrayEquals(secret, read.secret)
        assertEquals(read, RemotePairing.parse("Pair with my PC: ${link()} (from Mudlet)"))
        assertEquals(read, RemotePairing.fromJson(read.toJson()))
    }

    @Test
    fun aPairingThatCannotBeUsedIsNotRead() {
        fun with(key: String, value: String): String {
            val json = JSONObject(String(Base64.getUrlDecoder().decode(link().substringAfter('#')))).put(key, value)
            return "https://x/#" + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toString().toByteArray())
        }
        assertNull(RemotePairing.parse("https://intro.example.org/"))
        assertNull(RemotePairing.parse("https://intro.example.org/#not-json"))
        // Plain WebSocket only to this device, as Mudlet makes its links
        assertNull(RemotePairing.parse(with("s", "ws://intro.example.org/ws")))
        assertNull(RemotePairing.parse(with("s", "https://intro.example.org/ws")))
        assertNotNull(RemotePairing.parse(with("s", "ws://127.0.0.1:8765/ws")))
        // A name anyone can register, not this device
        assertNull(RemotePairing.parse(with("s", "ws://127.evil.example/ws")))
        assertNull(RemotePairing.parse(with("fp", "AB:CD")))
        assertNull(RemotePairing.parse(with("id", "short")))
        assertNull(RemotePairing.parse(with("k", "AAEC")))
    }

    @Test
    fun aServersSchemeIsPassedOnInLowerCaseAsLibdatachannelTakesIt() {
        val json = JSONObject(pairing.toJson()).put("s", "WSS://intro.example.org/ws")
        assertEquals("wss://intro.example.org/ws", RemotePairing.fromJson(json.toString())?.server)
    }

    @Test
    fun aLongSharedTextIsLookedThroughAtOnce() {
        val t0 = System.nanoTime()
        assertNull(RemotePairing.parse("a".repeat(40_000)))
        assertNull(RemotePairing.parse("https://".repeat(5_000)))
        assertTrue("took ${(System.nanoTime() - t0) / 1_000_000} ms", System.nanoTime() - t0 < TimeUnit.MILLISECONDS.toNanos(500))
    }

    @Test
    fun theProofIsTheHmacOfThePhonesFingerprint() {
        // Python's hmac.new(bytes(range(32)), b"AB:...:CD", sha256).hexdigest(), as Mudlet's TRemoteIdentity::macFor
        assertEquals("09b3f786a62878a6a22ac12a4febd9cef26d6a37bdb74daa08e7e1781c254e45", pairing.proof(pcFingerprint.lowercase()))
    }

    @Test
    fun onlyOneSha256FingerprintIsTaken() {
        assertEquals(pcFingerprint, RemoteSdp.fingerprint(FakeRtc.sdp(pcFingerprint.lowercase())))
        assertNull(RemoteSdp.fingerprint(FakeRtc.sdp(pcFingerprint) + "a=fingerprint:sha-256 $pcFingerprint\r\n"))
        assertNull(RemoteSdp.fingerprint(FakeRtc.sdp(pcFingerprint).replace("sha-256", "sha-1")))
        assertNull(RemoteSdp.fingerprint("v=0\r\n"))
    }

    @Test
    fun aPairedPcsAnswerOpensAChannelThatCarriesFrames() {
        val rtc = FakeRtc()
        val c = connector(rtc)
        val future = connecting(c)
        val offer = rtc.toIntroducer.poll(5, TimeUnit.SECONDS)!!
        assertEquals("offer", offer.getString("t"))
        assertEquals(pairing.id, offer.getString("id"))
        assertEquals(rtc.phoneFingerprint, RemoteSdp.fingerprint(offer.getString("sdp")))
        assertEquals(pairing.proof(rtc.phoneFingerprint), offer.getString("mac"))
        rtc.socket!!.onMessage(answer(pcFingerprint))
        assertNotNull(rtc.answers.poll(5, TimeUnit.SECONDS))
        rtc.peers.peek()!!.onOpen()
        val transport = future.get(5, TimeUnit.SECONDS)
        assertEquals("the introducing server's part ends once the channel is open", 1, rtc.closedSockets.poll(5, TimeUnit.SECONDS))
        assertEquals("host host", c.path)

        FrameWriter(transport.output).write(Requests.send("look"))
        assertEquals("look", JSONObject(rtc.toPc.poll(5, TimeUnit.SECONDS)!!).getString("text"))
        rtc.peers.peek()!!.onMessage("""{"t":"hello","v":54,"pid":7,"instance":"pc-1"}""")
        assertEquals(EngineMessage.Hello(54, 7, "pc-1"), FrameReader(transport.input).read())
    }

    @Test
    fun anAnswerFromAnotherCertificateIsRefused() {
        val rtc = FakeRtc()
        val future = connecting(connector(rtc))
        rtc.toIntroducer.poll(5, TimeUnit.SECONDS)!!
        rtc.socket!!.onMessage(answer("EE:".repeat(31) + "EE"))
        assertEquals(RemoteRefusal.WRONG_PC, refusal(future))
        assertTrue("the answer was never taken", rtc.answers.isEmpty())
        assertNotNull("the peer is closed", rtc.closedPeers.poll(5, TimeUnit.SECONDS))
    }

    @Test
    fun theIntroducersRefusalsAreTold() {
        for ((reason, expected) in listOf("pc-offline" to RemoteRefusal.PC_OFFLINE, "not-paired" to RemoteRefusal.NOT_PAIRED, "pc-error" to RemoteRefusal.FAILED)) {
            val rtc = FakeRtc()
            val future = connecting(connector(rtc))
            rtc.toIntroducer.poll(5, TimeUnit.SECONDS)!!
            rtc.socket!!.onMessage(JSONObject().put("t", "error").put("reason", reason).toString())
            assertEquals(reason, expected, refusal(future))
        }
    }

    @Test
    fun anAnswerWithNoPathBetweenIsNoDirectPath() {
        val rtc = FakeRtc()
        val future = connecting(connector(rtc, openMs = 500))
        rtc.toIntroducer.poll(5, TimeUnit.SECONDS)!!
        rtc.socket!!.onMessage(answer(pcFingerprint))
        assertEquals(RemoteRefusal.NO_PATH, refusal(future))
    }

    @Test
    fun anIntroducerOutOfReachIsTold() {
        assertEquals(RemoteRefusal.INTRODUCER_UNREACHABLE, refusal(connecting(connector(FakeRtc(socketOpens = false)))))
    }

    @Test
    fun anOfferIsSentWhenGatheringTakesTooLong() {
        val rtc = FakeRtc(gathers = false)
        connecting(connector(rtc))
        assertEquals(rtc.phoneFingerprint, RemoteSdp.fingerprint(rtc.toIntroducer.poll(5, TimeUnit.SECONDS)!!.getString("sdp")))
    }

    @Test
    fun aConnectionThatGoesQuietEndsAndOneThatAnswersDoesNot() {
        val rtc = FakeRtc()
        rtc.pcAnswers = { _, socket, peer ->
            socket.onMessage(answer(pcFingerprint))
            peer.onOpen()
        }
        val transport = connecting(connector(rtc, quietMs = 500)).get(5, TimeUnit.SECONDS)
        val peer = rtc.peers.peek()!!
        val ended = pool.submit<Unit> { while (transport.input.read() != -1) Unit }
        peer.onMessage("""{"t":"hello","v":54,"pid":7,"instance":"pc-1"}""")
        repeat(4) {
            val ping = JSONObject(rtc.toPc.poll(5, TimeUnit.SECONDS)!!)
            assertEquals("ping", ping.getString("t"))
            peer.onMessage("""{"t":"pong","id":${ping.getLong("id")}}""")
        }
        // A Mudlet busy with a script answers late
        repeat(2) { assertNotNull(rtc.toPc.poll(5, TimeUnit.SECONDS)) }
        peer.onMessage("""{"t":"pong","id":0}""")
        repeat(2) { assertNotNull(rtc.toPc.poll(5, TimeUnit.SECONDS)) }
        assertFalse(ended.isDone)
        // The path goes, which WebRTC does not tell of for up to half a minute
        ended.get(5, TimeUnit.SECONDS)
    }

    @Test
    fun aLinkThatReconnectsPicksUpAfterTheLastLineItHas() {
        val rtc = FakeRtc()
        rtc.pcAnswers = { _, socket, peer ->
            socket.onMessage(answer(pcFingerprint))
            peer.onOpen()
        }
        val c = connector(rtc)
        val attaches = LinkedBlockingQueue<Boolean>()
        val link = EngineLink(
            { c.connect() },
            object : EngineLink.Listener {
                override fun onAttached(hello: EngineMessage.Hello, sameInstance: Boolean) = attaches.put(sameInstance)
                override fun onMessage(message: EngineMessage) {}
                override fun onDetached(reason: String) {}
            },
            retryDelay = { 50 },
        )
        link.start()
        try {
            val first = JSONObject(rtc.toPc.poll(5, TimeUnit.SECONDS)!!)
            assertEquals("hello", first.getString("t"))
            assertFalse(first.has("instance"))
            val peer = rtc.peers.peek()!!
            peer.onMessage("""{"t":"hello","v":54,"pid":7,"instance":"pc-1"}""")
            assertEquals(false, attaches.poll(5, TimeUnit.SECONDS))
            for (seq in 1..3) peer.onMessage("""{"t":"line","seq":$seq,"text":"line $seq","runs":[],"prompt":false,"time":0}""")
            peer.onMessage("""{"t":"synced","seq":3}""")
            // The phone's network goes, as when it leaves Wi-Fi: the PC's end of the channel closes
            peer.onClosed()

            val again = JSONObject(rtc.toPc.poll(5, TimeUnit.SECONDS)!!)
            assertEquals("hello", again.getString("t"))
            assertEquals("pc-1", again.getString("instance"))
            assertEquals(3L, again.getLong("lastSeq"))
            rtc.peers.last().onMessage("""{"t":"hello","v":54,"pid":7,"instance":"pc-1"}""")
            assertEquals(true, attaches.poll(5, TimeUnit.SECONDS))
        } finally {
            link.stop()
        }
    }

    @Test
    fun aStopEndsAConnectWaitingForTheAnswer() {
        val rtc = FakeRtc()
        val failures = LinkedBlockingQueue<IOException>()
        val link = EngineLink(
            { connector(rtc, openMs = 60_000).connect() },
            object : EngineLink.Listener {
                override fun onAttached(hello: EngineMessage.Hello, sameInstance: Boolean) {}
                override fun onMessage(message: EngineMessage) {}
                override fun onDetached(reason: String) {}
                override fun onConnectFailed(attempt: Int, error: IOException) = failures.put(error)
            },
        )
        link.start()
        rtc.toIntroducer.poll(5, TimeUnit.SECONDS)!!
        link.stop()
        assertNotNull("the peer of the stopped connect is closed", rtc.closedPeers.poll(5, TimeUnit.SECONDS))
        assertNull("a stopped link tells of no failure", failures.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun aTransportClosesOnAnInterruptedThread() {
        // As EngineLink.stop() leaves the link's thread; what a thread throws there ends the app
        val rtc = FakeRtc()
        rtc.pcAnswers = { _, socket, peer ->
            socket.onMessage(answer(pcFingerprint))
            peer.onOpen()
        }
        val transport = connecting(connector(rtc)).get(5, TimeUnit.SECONDS)
        pool.submit {
            Thread.currentThread().interrupt()
            transport.close()
        }.get(5, TimeUnit.SECONDS)
        assertNotNull("the peer is closed", rtc.closedPeers.poll(5, TimeUnit.SECONDS))
        assertEquals(-1, transport.input.read())
    }

    @Test
    fun aLinkWaitsBetweenTriesAsLongAsItIsGiven() {
        val asked = LinkedBlockingQueue<Int>()
        val listener = object : EngineLink.Listener {
            override fun onAttached(hello: EngineMessage.Hello, sameInstance: Boolean) = Unit
            override fun onMessage(message: EngineMessage) = Unit
            override fun onDetached(reason: String) = Unit
            override fun onConnectFailed(attempt: Int, error: IOException) = Unit
        }
        val link = EngineLink({ throw IOException("out of reach") }, listener, retryDelay = { attempt ->
            asked.add(attempt)
            1
        })
        link.start()
        try {
            assertEquals(listOf(1, 2, 3), List(3) { asked.poll(5, TimeUnit.SECONDS) })
        } finally {
            link.stop()
        }
    }

    // A link to a PC that lets every connect in and then does [pc] with it, and what the link's waits were asked for
    private fun waitsWith(tries: Int, failures: LinkedBlockingQueue<IOException>, pc: (hello: JSONObject, peer: PeerEvents) -> Unit): List<Int> {
        val rtc = FakeRtc()
        rtc.pcAnswers = { _, socket, peer ->
            socket.onMessage(answer(pcFingerprint))
            peer.onOpen()
            pc(JSONObject(rtc.toPc.take()), peer)
        }
        val asked = LinkedBlockingQueue<Int>()
        val c = connector(rtc)
        val link = EngineLink(
            { c.connect() },
            object : EngineLink.Listener {
                override fun onAttached(hello: EngineMessage.Hello, sameInstance: Boolean) {}
                override fun onMessage(message: EngineMessage) {}
                override fun onDetached(reason: String) {}
                override fun onConnectFailed(attempt: Int, error: IOException) = failures.put(error)
            },
            retryDelay = {
                asked.add(it)
                1
            },
            settledMs = 60_000,
        )
        link.start()
        try {
            return List(tries) { asked.poll(5, TimeUnit.SECONDS) ?: error("the link did not wait") }
        } finally {
            link.stop()
        }
    }

    @Test
    fun aPcOfAnotherVersionIsToldAndNotAskedOverAndOver() {
        val failures = LinkedBlockingQueue<IOException>()
        val waits = waitsWith(3, failures) { _, peer ->
            peer.onMessage("""{"t":"error","message":"expected hello with v=53"}""")
            peer.onClosed()
        }
        assertEquals(listOf(1, 2, 3), waits)
        assertTrue("${failures.peek()}", failures.peek() is HelloRefusedException)
    }

    @Test
    fun aPhoneAnotherTookOverFromWaitsLongerEachTime() {
        val failures = LinkedBlockingQueue<IOException>()
        val waits = waitsWith(3, failures) { _, peer ->
            peer.onMessage("""{"t":"hello","v":54,"pid":7,"instance":"pc-1"}""")
            peer.onClosed()
        }
        assertEquals(listOf(1, 2, 3), waits)
        assertTrue("${failures.peek()}", failures.peek() is ConnectionEndedException)
    }

    @Test
    fun theRetriesBackOffToHalfAMinute() {
        assertEquals(1000L, RemoteConnector.retryDelayMs(1))
        assertEquals(2000L, RemoteConnector.retryDelayMs(2))
        assertEquals(30_000L, RemoteConnector.retryDelayMs(10))
    }
}
