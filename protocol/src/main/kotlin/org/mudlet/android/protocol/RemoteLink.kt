package org.mudlet.android.protocol

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * WebRTC data channels and WebSockets, as the phone uses them to reach Mudlet on a PC: libdatachannel through JNI
 * ([NativeRtc]) in the app, a stand-in in tests. Events come on the library's own threads.
 */
interface Rtc {
    /** A peer connection offering one ordered, reliable data channel named [label]; gathering starts at once. */
    fun offer(iceServers: List<String>, label: String, events: PeerEvents): RtcPeer

    /** A WebSocket to [url]; [caFile], a PEM file of the authorities to trust for `wss`, or null for the library's. */
    fun webSocket(url: String, caFile: String?, events: SocketEvents): RtcSocket
}

interface PeerEvents {
    /** The offer, once every candidate is in it. */
    fun onGathered(sdp: String)

    fun onOpen()

    fun onMessage(text: String)

    /** The channel or the connection ended. Once only. */
    fun onClosed()
}

interface RtcPeer {
    /** The offer as it stands, for when gathering takes too long; null before there is one. */
    fun localDescription(): String?

    fun answer(sdp: String)

    /** False when the channel is not open. */
    fun send(text: String): Boolean

    /** The two ends' candidate types, local first, such as "host host"; empty while there is no path. */
    fun path(): String

    fun close()
}

interface SocketEvents {
    fun onOpen()

    fun onMessage(text: String)

    fun onClosed()

    fun onError(error: String)
}

interface RtcSocket {
    fun send(text: String): Boolean

    fun close()
}

/** Why the phone could not reach the PC it is paired with. */
enum class RemoteRefusal {
    /** The introducing server in the pairing could not be reached. */
    INTRODUCER_UNREACHABLE,

    /**
     * The introducing server has no PC by the pairing's id: Mudlet is not running there, or not letting phones in, or
     * its paired phones were forgotten, which gives it a new id.
     */
    PC_OFFLINE,

    /** The PC refused the pairing's proof, so this phone does not hold the secret that goes with the PC's id. */
    NOT_PAIRED,

    /** The answer came from a certificate other than the pairing's, so it was not the paired PC that answered. */
    WRONG_PC,

    /** The PC answered, but no direct path between it and the phone was found. There is no relay. */
    NO_PATH,

    /** The PC's Mudlet speaks another version of the protocol. */
    OTHER_VERSION,

    /** The connection opened and soon ended: Mudlet was closed there, or another phone took this one's place. */
    ENDED,

    /** Anything else, such as a PC that could not set up the connection. */
    FAILED,
}

class RemoteException(val refusal: RemoteRefusal, detail: String) : IOException("$refusal: $detail")

/**
 * Connects to Mudlet on a paired PC (docs/protocol.md, "Playing through Mudlet on a PC"): offers a data channel,
 * passes the offer with its proof to the PC through the introducing server, takes only an answer from the paired
 * certificate, and once the channel is open hands [EngineLink] a [Transport] on it, which carries one frame's JSON in
 * each message. Each [connect] is a new peer connection, so [EngineLink]'s reconnect is a new connection, and its hello
 * picks up after the last line it has.
 */
class RemoteConnector(
    private val pairing: RemotePairing,
    private val rtc: Rtc,
    private val caFile: () -> String? = { null },
    private val iceServers: List<String> = STUN,
    private val gatherMs: Long = GATHER_MS,
    private val openMs: Long = OPEN_MS,
    private val quietMs: Long = QUIET_MS,
) {
    /** How the last connection reached the PC, as [RtcPeer.path] gives it. */
    @Volatile var path = ""
        private set

    private sealed interface Event {
        data class Gathered(val sdp: String) : Event
        data object SocketOpen : Event
        data class SocketMessage(val text: String) : Event
        data class SocketEnded(val why: String) : Event
        data object ChannelOpen : Event
        data object ChannelClosed : Event
    }

    /** Blocks until the channel is open; [RemoteException] says why it could not be. */
    fun connect(): Transport {
        val events = LinkedBlockingQueue<Event>()
        val transport = ChannelTransport()
        val peer = rtc.offer(
            iceServers,
            LABEL,
            object : PeerEvents {
                override fun onGathered(sdp: String) = events.put(Event.Gathered(sdp))
                override fun onOpen() = events.put(Event.ChannelOpen)
                override fun onMessage(text: String) = transport.deliver(text)
                override fun onClosed() {
                    transport.end()
                    events.put(Event.ChannelClosed)
                }
            },
        )
        transport.peer = peer
        var socket: RtcSocket? = null
        try {
            val offer = (events.poll(gatherMs, TimeUnit.MILLISECONDS) as? Event.Gathered)?.sdp
                ?: peer.localDescription()
                ?: throw RemoteException(RemoteRefusal.FAILED, "no offer within $gatherMs ms")
            val own = RemoteSdp.fingerprint(offer) ?: throw RemoteException(RemoteRefusal.FAILED, "the offer has no single SHA-256 fingerprint")
            socket = rtc.webSocket(
                pairing.server,
                caFile(),
                object : SocketEvents {
                    override fun onOpen() = events.put(Event.SocketOpen)
                    override fun onMessage(text: String) = events.put(Event.SocketMessage(text))
                    override fun onClosed() = events.put(Event.SocketEnded("closed"))
                    override fun onError(error: String) = events.put(Event.SocketEnded(error))
                },
            )
            val offerMessage = JSONObject().put("t", "offer").put("id", pairing.id).put("sdp", offer).put("mac", pairing.proof(own)).toString()
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(openMs)
            var reached = false
            var answered = false
            while (true) {
                val left = deadline - System.nanoTime()
                val event = (if (left > 0) events.poll(left, TimeUnit.NANOSECONDS) else null) ?: throw when {
                    answered -> RemoteException(RemoteRefusal.NO_PATH, "no direct path within $openMs ms")
                    reached -> RemoteException(RemoteRefusal.PC_OFFLINE, "no answer within $openMs ms")
                    else -> RemoteException(RemoteRefusal.INTRODUCER_UNREACHABLE, "${pairing.server} did not open within $openMs ms")
                }
                when (event) {
                    is Event.Gathered -> {}

                    Event.SocketOpen -> {
                        reached = true
                        if (!socket.send(offerMessage)) throw RemoteException(RemoteRefusal.INTRODUCER_UNREACHABLE, "the offer could not be sent")
                    }

                    is Event.SocketMessage -> {
                        val message = try {
                            JSONObject(event.text)
                        } catch (_: JSONException) {
                            continue
                        }
                        when (message.optString("t")) {
                            "error" -> throw refusalFor(message.optString("reason"))

                            "answer" -> if (!answered) {
                                val sdp = message.optString("sdp")
                                if (RemoteSdp.fingerprint(sdp) != pairing.fingerprint) {
                                    throw RemoteException(RemoteRefusal.WRONG_PC, "the answer's certificate is not the paired PC's")
                                }
                                peer.answer(sdp)
                                answered = true
                            }
                        }
                    }

                    // Once answered, the server's part is over: the channel opens or not without it
                    is Event.SocketEnded -> if (!answered) {
                        throw RemoteException(RemoteRefusal.INTRODUCER_UNREACHABLE, "${pairing.server}: ${event.why}")
                    }

                    Event.ChannelOpen -> break

                    Event.ChannelClosed -> throw RemoteException(
                        if (answered) RemoteRefusal.NO_PATH else RemoteRefusal.FAILED,
                        "the connection closed before its channel opened",
                    )
                }
            }
            socket.close()
            path = peer.path()
            transport.endWhenQuiet(quietMs)
            return transport
        } catch (e: Exception) {
            socket?.close()
            transport.close()
            // stop() interrupts the link's thread to end a wait here; the flag stays for the link to see
            if (e is InterruptedException) Thread.currentThread().interrupt()
            throw if (e is IOException) e else IOException(e)
        }
    }

    companion object {
        const val LABEL = "mudlet"

        // As Mudlet's TRemoteAccess::defaultIceServers: they only tell the phone the address the internet sees it at
        val STUN = listOf("stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302")
        const val GATHER_MS = 5000L

        // Mudlet gives the phone's channel 30 s from its offer to open (TRemotePeer::csmOpenTimeoutMs)
        const val OPEN_MS = 30_000L

        // libdatachannel tells of a path that is gone, as when the phone leaves its Wi-Fi, only after 18 to 30 s, and
        // takes what is sent until then. So the app pings this often, and after MISSED_PINGS without a word the path is
        // taken for gone. Mudlet answers between its other work, which a script or a map's load can hold up for seconds
        const val QUIET_MS = 3000L
        const val MISSED_PINGS = 3

        // More than MAX_RETRY_MS: of two phones that take the one place at the PC from each other, each then waits
        // longer every time, up to that
        const val SETTLED_MS = 60_000L

        // Each try is a round trip through the introducing server and a search for a path, not a socket's connect
        const val FIRST_RETRY_MS = 1000L
        const val MAX_RETRY_MS = 30_000L

        fun retryDelayMs(attempt: Int): Long = (FIRST_RETRY_MS shl (attempt - 1).coerceIn(0, 5)).coerceAtMost(MAX_RETRY_MS)

        internal fun refusalFor(reason: String) = when (reason) {
            "pc-offline" -> RemoteException(RemoteRefusal.PC_OFFLINE, reason)
            "not-paired" -> RemoteException(RemoteRefusal.NOT_PAIRED, reason)
            else -> RemoteException(RemoteRefusal.FAILED, "the PC refused: $reason")
        }

        internal val timers: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "remote-timer").apply { isDaemon = true }
        }
    }
}

/**
 * A data channel as [EngineLink] reads and writes a socket: each message in is one frame's JSON, which [input] gives
 * with the length the socket's frames have; each frame [FrameWriter] writes to [output] goes out as one message.
 */
internal class ChannelTransport : Transport {
    @Volatile var peer: RtcPeer? = null
    private val frames = LinkedBlockingQueue<ByteArray>()

    // Set false by the timer and true by what comes
    @Volatile private var heard = false

    // Whether anything has come yet, and how many times in a row the timer has found nothing new; the timer's thread
    private var greeted = false
    private var silent = 0

    @Volatile private var watch: ScheduledFuture<*>? = null

    /** Asks the PC for a sign of life every [ms], and ends the input once none has come [RemoteConnector.MISSED_PINGS] times. */
    fun endWhenQuiet(ms: Long) {
        watch = RemoteConnector.timers.scheduleWithFixedDelay({
            if (heard) {
                heard = false
                greeted = true
                silent = 0
            } else {
                silent++
            }
            when {
                silent >= RemoteConnector.MISSED_PINGS -> end()

                // Not before the PC's hello, until when it refuses a ping
                greeted -> peer?.send(Requests.ping(0).toString())
            }
        }, ms, ms, TimeUnit.MILLISECONDS)
    }

    fun deliver(text: String) {
        heard = true
        frames.add(frame(text.toByteArray(Charsets.UTF_8)))
    }

    /** What has come stays readable; then the input ends. */
    fun end() {
        // Not put(), which throws on the link's thread when stop() has interrupted it
        frames.add(END)
    }

    override val input: InputStream = object : InputStream() {
        private var current = ByteArray(0)
        private var at = 0

        private fun next(): Boolean {
            while (at >= current.size) {
                val frame = frames.take()
                if (frame === END) {
                    // Left for every later read, which must end too
                    frames.add(END)
                    return false
                }
                current = frame
                at = 0
            }
            return true
        }

        override fun read(): Int = if (next()) current[at++].toInt() and 0xff else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!next()) return -1
            val n = minOf(len, current.size - at)
            current.copyInto(b, off, at, at + n)
            at += n
            return n
        }
    }

    override val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) = throw IOException("only whole frames")

        // One whole frame, as FrameWriter writes each with one write()
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (peer?.send(String(b, off + 4, len - 4, Charsets.UTF_8)) != true) throw IOException("the data channel is closed")
        }
    }

    override fun close() {
        watch?.cancel(false)
        end()
        peer?.close()
    }

    private companion object {
        val END = ByteArray(0)
    }
}
