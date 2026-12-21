package org.mudlet.android.ui.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mudlet.android.protocol.NativeRtc
import org.mudlet.android.protocol.PeerEvents
import org.mudlet.android.protocol.RemoteSdp
import org.mudlet.android.protocol.SocketEvents
import java.io.File
import java.security.cert.CertificateFactory
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * What playing through Mudlet on a PC needs of the APK and of Android, which the JVM tests cannot show: libmudletrtc
 * loads with the APK's own OpenSSL and calls back, and Android's certificate authorities are in a file it can read.
 */
@RunWith(AndroidJUnit4::class)
class RemoteNativeTest {
    @Test
    fun theLibraryMakesAnOffer() {
        val offers = LinkedBlockingQueue<String>()
        val peer = NativeRtc.offer(
            emptyList(),
            "mudlet",
            object : PeerEvents {
                override fun onGathered(sdp: String) = offers.put(sdp)
                override fun onOpen() = Unit
                override fun onMessage(text: String) = Unit
                override fun onClosed() = Unit
            },
        )
        try {
            val offer = offers.poll(WAIT_S, TimeUnit.SECONDS)
            assertNotNull("no offer came", offer)
            assertNotNull("no single SHA-256 fingerprint in $offer", RemoteSdp.fingerprint(offer!!))
        } finally {
            peer.close()
        }
    }

    @Test
    fun aServerThatIsNotThereIsToldOf() {
        val ended = LinkedBlockingQueue<String>()
        val authorities = RemoteCertificates.file(InstrumentationRegistry.getInstrumentation().targetContext)
        val socket = NativeRtc.webSocket(
            "wss://127.0.0.1:1/ws",
            authorities,
            object : SocketEvents {
                override fun onOpen() = ended.put("opened")
                override fun onMessage(text: String) = Unit
                override fun onClosed() = ended.put("closed")
                override fun onError(error: String) = ended.put(error)
            },
        )
        try {
            val why = ended.poll(WAIT_S, TimeUnit.SECONDS)
            assertTrue("$why", why != null && why != "opened")
        } finally {
            socket.close()
        }
    }

    @Test
    fun theSystemsAuthoritiesAreInTheFile() {
        val file = File(RemoteCertificates.file(InstrumentationRegistry.getInstrumentation().targetContext) ?: throw AssertionError("no file"))
        val authorities = file.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificates(it) }
        assertTrue("only ${authorities.size} authorities", authorities.size > 20)
    }

    private companion object {
        const val WAIT_S = 20L
    }
}
