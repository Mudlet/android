package org.mudlet.android.protocol

import java.io.IOException

/**
 * [Rtc] through libdatachannel: native/rtc/MudletRtc.cpp, built as libmudletrtc.so by scripts/build-rtc.sh. Its events
 * call [PeerEvents] and [SocketEvents] by name from C++, which the app's R8 rules keep.
 */
object NativeRtc : Rtc {
    @Volatile private var loaded = false

    /** Loads the library: from [path] (the JVM tests'), else by name from the APK. */
    @Synchronized
    fun load(path: String? = null) {
        if (loaded) return
        if (path == null) System.loadLibrary("mudletrtc") else System.load(path)
        loaded = true
    }

    override fun offer(iceServers: List<String>, label: String, events: PeerEvents): RtcPeer {
        load()
        return Peer(peerOffer(iceServers.toTypedArray(), label, events))
    }

    override fun webSocket(url: String, caFile: String?, events: SocketEvents): RtcSocket {
        load()
        return Socket(socketOpen(url, caFile, events))
    }

    // Each call is under the object's lock with the handle checked, so none reaches a connection close() freed
    private class Peer(private var handle: Long) : RtcPeer {
        @Synchronized override fun localDescription(): String? = if (handle == 0L) null else peerLocalDescription(handle)

        @Synchronized override fun answer(sdp: String) {
            if (handle == 0L) throw IOException("closed")
            peerAnswer(handle, sdp)
        }

        @Synchronized override fun send(text: String): Boolean = handle != 0L && peerSend(handle, text)

        @Synchronized override fun path(): String = if (handle == 0L) "" else peerPath(handle)

        @Synchronized override fun close() {
            if (handle == 0L) return
            peerClose(handle)
            handle = 0L
        }
    }

    private class Socket(private var handle: Long) : RtcSocket {
        @Synchronized override fun send(text: String): Boolean = handle != 0L && socketSend(handle, text)

        @Synchronized override fun close() {
            if (handle == 0L) return
            socketClose(handle)
            handle = 0L
        }
    }

    @JvmStatic private external fun peerOffer(iceServers: Array<String>, label: String, events: PeerEvents): Long

    @JvmStatic private external fun peerLocalDescription(handle: Long): String?

    @JvmStatic private external fun peerAnswer(handle: Long, sdp: String)

    @JvmStatic private external fun peerSend(handle: Long, text: String): Boolean

    @JvmStatic private external fun peerPath(handle: Long): String

    @JvmStatic private external fun peerClose(handle: Long)

    @JvmStatic private external fun socketOpen(url: String, caFile: String?, events: SocketEvents): Long

    @JvmStatic private external fun socketSend(handle: Long, text: String): Boolean

    @JvmStatic private external fun socketClose(handle: Long)
}
