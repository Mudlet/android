package org.mudlet.android.protocol

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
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

    /** The connection lost its path (true), which may come back by itself, or has it again (false). */
    fun onDisconnected(disconnected: Boolean)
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

    /** The introducing server has no PC by the pairing's id: Mudlet is not running there, or not letting phones in. */
    PC_OFFLINE,

    /** The PC refused the pairing's proof: it was paired again, or forgot its phones. */
    NOT_PAIRED,

    /** The answer came from a certificate other than the pairing's, so it was not the paired PC that answered. */
    WRONG_PC,

    /** The PC answered, but no direct path between it and the phone was found. There is no relay. */
    NO_PATH,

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
    /** Read at each connect, so that pairing again takes effect at the next. */
    private val pairing: () -> RemotePairing?,
    private val rtc: Rtc,
    private val caFile: () -> String? = { null },
    private val iceServers: List<String> = STUN,
    private val gatherMs: Long = GATHER_MS,
    private val openMs: Long = OPEN_MS,
    private val disconnectedMs: Long = DISCONNECTED_MS,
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
        val paired = pairing() ?: throw RemoteException(RemoteRefusal.NOT_PAIRED, "this phone holds no pairing")
        val events = LinkedBlockingQueue<Event>()
        val transport = ChannelTransport()
        val lostTimer = DisconnectTimer(disconnectedMs, transport)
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
                override fun onDisconnected(disconnected: Boolean) = lostTimer.disconnected(disconnected)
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
                paired.server,
                caFile(),
                object : SocketEvents {
                    override fun onOpen() = events.put(Event.SocketOpen)
                    override fun onMessage(text: String) = events.put(Event.SocketMessage(text))
                    override fun onClosed() = events.put(Event.SocketEnded("closed"))
                    override fun onError(error: String) = events.put(Event.SocketEnded(error))
                },
            )
            val offerMessage = JSONObject().put("t", "offer").put("id", paired.id).put("sdp", offer).put("mac", paired.proof(own)).toString()
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(openMs)
            var reached = false
            var answered = false
            while (true) {
                val left = deadline - System.nanoTime()
                val event = (if (left > 0) events.poll(left, TimeUnit.NANOSECONDS) else null) ?: throw when {
                    answered -> RemoteException(RemoteRefusal.NO_PATH, "no direct path within $openMs ms")
                    reached -> RemoteException(RemoteRefusal.PC_OFFLINE, "no answer within $openMs ms")
                    else -> RemoteException(RemoteRefusal.INTRODUCER_UNREACHABLE, "${paired.server} did not open within $openMs ms")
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
                                if (RemoteSdp.fingerprint(sdp) != paired.fingerprint) {
                                    throw RemoteException(RemoteRefusal.WRONG_PC, "the answer's certificate is not the paired PC's")
                                }
                                peer.answer(sdp)
                                answered = true
                            }
                        }
                    }

                    // Once answered, the server's part is over: the channel opens or not without it
                    is Event.SocketEnded -> if (!answered) {
                        throw RemoteException(RemoteRefusal.INTRODUCER_UNREACHABLE, "${paired.server}: ${event.why}")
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
            return transport
        } catch (e: Exception) {
            socket?.close()
            lostTimer.cancel()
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

        // A Wi-Fi blip comes back within this; WebRTC itself calls the connection failed only after about 30 s
        const val DISCONNECTED_MS = 4000L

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

    // Ends the transport once the connection has been without a path for [ms]
    private class DisconnectTimer(private val ms: Long, private val transport: ChannelTransport) {
        private var pending: java.util.concurrent.ScheduledFuture<*>? = null

        @Synchronized fun disconnected(disconnected: Boolean) {
            pending?.cancel(false)
            pending = if (disconnected) timers.schedule({ transport.end() }, ms, TimeUnit.MILLISECONDS) else null
        }

        @Synchronized fun cancel() = disconnected(false)
    }
}

/**
 * A data channel as [EngineLink] reads and writes a socket: each message in is one frame's JSON, which [input] gives
 * with the length the socket's frames have; each frame [FrameWriter] writes to [output] goes out as one message.
 */
internal class ChannelTransport : Transport {
    @Volatile var peer: RtcPeer? = null
    private val frames = LinkedBlockingQueue<ByteArray>()

    fun deliver(text: String) {
        val json = text.toByteArray(Charsets.UTF_8)
        val frame = ByteArray(4 + json.size)
        val n = json.size
        frame[0] = (n ushr 24).toByte()
        frame[1] = (n ushr 16).toByte()
        frame[2] = (n ushr 8).toByte()
        frame[3] = n.toByte()
        json.copyInto(frame, 4)
        frames.put(frame)
    }

    /** What has come stays readable; then the input ends. */
    fun end() {
        frames.put(END)
    }

    override val input: InputStream = object : InputStream() {
        private var current = ByteArray(0)
        private var at = 0

        private fun next(): Boolean {
            while (at >= current.size) {
                val frame = frames.take()
                if (frame === END) {
                    // Left for every later read, which must end too
                    frames.put(END)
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
        private val pending = ByteArrayOutputStream()

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        @Synchronized override fun write(b: ByteArray, off: Int, len: Int) {
            pending.write(b, off, len)
            val bytes = pending.toByteArray()
            var at = 0
            while (bytes.size - at >= 4) {
                val n = ((bytes[at].toInt() and 0xff) shl 24) or ((bytes[at + 1].toInt() and 0xff) shl 16) or
                    ((bytes[at + 2].toInt() and 0xff) shl 8) or (bytes[at + 3].toInt() and 0xff)
                if (bytes.size - at - 4 < n) break
                val json = String(bytes, at + 4, n, Charsets.UTF_8)
                at += 4 + n
                if (peer?.send(json) != true) throw IOException("the data channel is closed")
            }
            pending.reset()
            pending.write(bytes, at, bytes.size - at)
        }
    }

    override fun close() {
        end()
        peer?.close()
    }

    private companion object {
        val END = ByteArray(0)
    }
}
