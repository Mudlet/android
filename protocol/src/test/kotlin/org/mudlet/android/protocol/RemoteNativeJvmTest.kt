package org.mudlet.android.protocol

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The phone's whole way to Mudlet on a PC, through libmudletrtc and libdatachannel at both ends: an introducing server,
 * the offer and its proof, the answer and its certificate, a direct data channel on this machine's own addresses, and
 * the engine protocol on it. The PC is native/rtc/tests/FakeRemotePc.cpp, which does what Mudlet/Mudlet#13425's does.
 * Run by native/tests/run_jvm_client_test.sh, which builds both with scripts/build-rtc.sh and passes their paths.
 */
class RemoteNativeJvmTest {
    private val rtcLib = System.getProperty("rtcLib").orEmpty()
    private val fakePc = System.getProperty("fakePc").orEmpty()
    private val rtcRequired = System.getProperty("rtcRequired").toBoolean()
    private val processes = ArrayList<Process>()
    private val pool = Executors.newCachedThreadPool()

    @Before
    fun setUp() {
        val given = rtcLib.isNotEmpty() && fakePc.isNotEmpty()
        val unset = "rtcLib or fakePc not set; run native/tests/run_jvm_client_test.sh"
        if (rtcRequired) assertTrue(unset, given) else assumeTrue(unset, given)
        assertTrue("no executable fake PC at $fakePc", File(fakePc).canExecute())
        NativeRtc.load(rtcLib)
    }

    @After
    fun tearDown() {
        processes.forEach { it.destroyForcibly().waitFor() }
        pool.shutdownNow()
    }

    private inner class Pc(vararg mode: String) {
        private val process = ProcessBuilder(fakePc, *mode).redirectError(ProcessBuilder.Redirect.INHERIT).start().also(processes::add)
        private val said = LinkedBlockingQueue<String>()
        private val commands = OutputStreamWriter(process.outputStream)
        val pairing: RemotePairing

        init {
            Thread {
                BufferedReader(InputStreamReader(process.inputStream)).forEachLine { said.put(it) }
            }.apply { isDaemon = true }.start()
            val line = said.poll(10, TimeUnit.SECONDS) ?: error("the fake PC said nothing")
            pairing = RemotePairing.fromJson(line.removePrefix("PAIRING ")) ?: error("unusable pairing: $line")
        }

        /** Stops it dead without closing anything, as a network that goes does; [tearDown] still ends it. */
        fun freeze() = check(ProcessBuilder("kill", "-STOP", "${process.pid()}").start().waitFor() == 0)

        fun command(text: String) {
            commands.write(text + "\n")
            commands.flush()
        }

        /** The next thing it says that starts with [prefix], skipping others. */
        fun awaitSaying(prefix: String, seconds: Long = 15): String = said.await(seconds) { it.startsWith(prefix) } ?: error("the fake PC never said $prefix")
    }

    // No STUN: the two ends find each other on this machine's own addresses, as Mudlet's own test has them
    private fun connector(pairing: RemotePairing, openMs: Long = 15_000, quietMs: Long = RemoteConnector.QUIET_MS) = RemoteConnector(pairing, NativeRtc, iceServers = emptyList(), openMs = openMs, quietMs = quietMs)

    private fun refusal(pairing: RemotePairing, openMs: Long = 15_000) = refusal(connector(pairing, openMs))

    private fun refusal(connector: RemoteConnector): RemoteRefusal = try {
        connector.connect().close()
        error("connected, where it should have been refused")
    } catch (e: RemoteException) {
        e.refusal
    }

    private class Recorder : EngineLink.Listener {
        val messages = LinkedBlockingQueue<EngineMessage>()
        val attaches = LinkedBlockingQueue<Boolean>()
        val lines = ArrayList<EngineMessage.Line>()

        override fun onAttached(hello: EngineMessage.Hello, sameInstance: Boolean) = attaches.put(sameInstance)
        override fun onMessage(message: EngineMessage) {
            if (message is EngineMessage.Line) synchronized(lines) { lines.add(message) }
            messages.put(message)
        }
        override fun onDetached(reason: String) {}

        fun await(test: (EngineMessage) -> Boolean): EngineMessage = messages.await(15, test) ?: error("no such message")

        fun awaitLine(text: String) = await { it is EngineMessage.Line && it.text == text }
    }

    @Test
    fun aPairedPhonePlaysOverADirectChannel() {
        val pc = Pc()
        val recorder = Recorder()
        val c = connector(pc.pairing)
        val link = EngineLink({ c.connect() }, recorder)
        link.start()
        try {
            assertEquals(false, recorder.attaches.poll(20, TimeUnit.SECONDS))
            recorder.awaitLine("Welcome to the fake game.")
            recorder.await { it is EngineMessage.Synced }
            assertTrue("found a path, on this machine a host one: '${c.path}'", c.path.startsWith("host "))

            // Text beyond Latin-1 both ways, as JNI's own UTF-8 would mangle it
            assertTrue(link.send(Requests.send("say 🐉 Grüße")))
            assertEquals("SEND say 🐉 Grüße", pc.awaitSaying("SEND"))
            recorder.awaitLine("You said: say 🐉 Grüße")

            assertTrue(link.send(JSONObject().put("t", "listProfiles").put("id", 9)))
            val error = recorder.await { it is EngineMessage.Error } as EngineMessage.Error
            assertEquals(9, (error.replyTo as Number).toInt())
        } finally {
            link.stop()
        }
    }

    @Test
    fun aDroppedConnectionComesBackWithOnlyWhatThePhoneMissed() {
        val pc = Pc()
        val recorder = Recorder()
        val c = connector(pc.pairing)
        val link = EngineLink({ c.connect() }, recorder, retryDelay = { 200 })
        link.start()
        try {
            assertEquals(false, recorder.attaches.poll(20, TimeUnit.SECONDS))
            pc.command("line before the drop")
            recorder.awaitLine("before the drop")

            pc.command("drop")
            pc.awaitSaying("DROPPED")
            // The game goes on while the phone is away
            pc.command("line while away")

            assertEquals("HELLO same lastSeq=2", pc.awaitSaying("HELLO", 40))
            assertEquals(true, recorder.attaches.poll(20, TimeUnit.SECONDS))
            recorder.awaitLine("while away")
            val seqs = synchronized(recorder.lines) { recorder.lines.map { it.seq } }
            assertEquals("each line once: $seqs", listOf(1L, 2L, 3L), seqs)
        } finally {
            link.stop()
        }
    }

    @Test
    fun aPathThatIsGoneIsNoticedWithinSeconds() {
        val pc = Pc()
        val transport = connector(pc.pairing).connect()
        FrameWriter(transport.output).write(Requests.hello(null, 0, profileSockets = false, opensUrls = false))
        val reader = FrameReader(transport.input)
        while (reader.read() !is EngineMessage.Synced) Unit
        pc.freeze()
        val t0 = System.nanoTime()
        try {
            while (true) reader.read()
        } catch (_: IOException) {
        }
        val seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - t0)
        transport.close()
        assertTrue("noticed after $seconds s", seconds <= (RemoteConnector.MISSED_PINGS + 1) * RemoteConnector.QUIET_MS / 1000 + 1)
    }

    @Test
    fun aLongPasteIsAllSent() {
        val pc = Pc()
        val transport = connector(pc.pairing).connect()
        val writer = FrameWriter(transport.output)
        writer.write(Requests.hello(null, 0, profileSockets = false, opensUrls = false))
        // More than the data channel's own buffers hold, which it queues
        repeat(100) { writer.write(Requests.send("$it " + "x".repeat(60_000))) }
        val last = generateSequence { pc.awaitSaying("SEND", 60) }.first { it.startsWith("SEND 99 ") }
        transport.close()
        assertTrue(last.length > 60_000)
    }

    @Test
    fun anAnswerNotFromThePairedCertificateIsRefused() {
        val pc = Pc()
        val other = RemotePairing(pc.pairing.server, pc.pairing.id, "00:".repeat(31) + "00", pc.pairing.secret)
        assertEquals(RemoteRefusal.WRONG_PC, refusal(other))
    }

    @Test
    fun theNewestPhoneTakesThePlaceOfTheOneBefore() {
        val pc = Pc()
        // Too long a watch to end the first channel itself, as it would for want of a hello
        val first = connector(pc.pairing, quietMs = 600_000).connect()
        pc.awaitSaying("OPEN")
        val second = connector(pc.pairing).connect()
        pc.awaitSaying("OPEN")
        assertEquals("the first phone's channel ends", -1, pool.submit<Int> { first.input.read() }.get(5, TimeUnit.SECONDS))
        FrameWriter(second.output).write(Requests.hello(null, 0, profileSockets = false, opensUrls = false))
        assertTrue(FrameReader(second.input).read() is EngineMessage.Hello)
        first.close()
        second.close()
    }

    @Test
    fun aHelloOfAnotherVersionIsAnsweredWithAnErrorAndTheEnd() {
        val pc = Pc()
        val transport = connector(pc.pairing).connect()
        FrameWriter(transport.output).write(Requests.hello(null, 0, profileSockets = false, opensUrls = false).put("v", 1))
        assertTrue(FrameReader(transport.input).read() is EngineMessage.Error)
        assertEquals(-1, pool.submit<Int> { transport.input.read() }.get(5, TimeUnit.SECONDS))
        transport.close()
        connector(pc.pairing).connect().close()
    }

    @Test
    fun aPcWhosePhonesWereForgottenIsOffline() {
        // Forgetting them gives Mudlet a new id, so the introducing server knows none by the old one
        val pairing = Pc().pairing
        assertEquals(RemoteRefusal.PC_OFFLINE, refusal(RemotePairing(pairing.server, "B".repeat(22), pairing.fingerprint, pairing.secret)))
    }

    @Test
    fun aPhoneWithoutTheSecretIsRefused() {
        val pc = Pc()
        val stranger = RemotePairing(pc.pairing.server, pc.pairing.id, pc.pairing.fingerprint, ByteArray(32) { 7 })
        assertEquals(RemoteRefusal.NOT_PAIRED, refusal(stranger))
        pc.awaitSaying("REFUSED not-paired")
    }

    @Test
    fun anIntroducerIsTrustedOnlyByTheAuthoritiesGiven() {
        val authority = File.createTempFile("introducer", ".pem")
        try {
            val pairing = Pc("--tls", authority.path).pairing
            assertTrue(pairing.server, pairing.server.startsWith("wss://"))
            RemoteConnector(pairing, NativeRtc, caFile = { authority.path }, iceServers = emptyList(), openMs = 15_000).connect().close()
            assertEquals("trusts none without them", RemoteRefusal.INTRODUCER_UNREACHABLE, refusal(pairing))
            Pc("--tls", authority.path)
            val another = RemoteConnector(pairing, NativeRtc, caFile = { authority.path }, iceServers = emptyList(), openMs = 15_000)
            assertEquals("nor by another's", RemoteRefusal.INTRODUCER_UNREACHABLE, refusal(another))
        } finally {
            authority.delete()
        }
    }

    @Test
    fun aPcThatIsNotOnTheIntroducerIsOffline() {
        assertEquals(RemoteRefusal.PC_OFFLINE, refusal(Pc("--offline").pairing))
    }

    @Test
    fun noDirectPathIsSaidAsSuch() {
        assertEquals(RemoteRefusal.NO_PATH, refusal(Pc("--no-path").pairing, openMs = 4000))
    }

    @Test
    fun anIntroducerThatIsNotThereIsUnreachable() {
        val pc = Pc()
        val gone = RemotePairing("ws://127.0.0.1:1/ws", pc.pairing.id, pc.pairing.fingerprint, pc.pairing.secret)
        assertEquals(RemoteRefusal.INTRODUCER_UNREACHABLE, refusal(gone))
    }

    @Test
    fun aClosedPeerTakesNoMoreCalls() {
        val pc = Pc()
        val transport = connector(pc.pairing).connect()
        pc.awaitSaying("OPEN")
        transport.close()
        transport.close()
        pc.awaitSaying("CLOSED")
        try {
            FrameWriter(transport.output).write(Requests.send("too late"))
            error("a write after close went out")
        } catch (_: IOException) {
        }
    }

    private companion object {
        /** The next one [test] takes, skipping others; null once [seconds] have passed without. */
        fun <T : Any> LinkedBlockingQueue<T>.await(seconds: Long, test: (T) -> Boolean): T? {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
            while (true) {
                val next = poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) ?: return null
                if (test(next)) return next
            }
        }
    }
}
