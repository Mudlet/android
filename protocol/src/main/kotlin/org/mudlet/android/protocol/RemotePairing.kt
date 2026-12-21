package org.mudlet.android.protocol

import org.json.JSONException
import org.json.JSONObject
import java.net.URI
import java.net.URISyntaxException
import java.util.Base64
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * A PC paired with this phone, as Mudlet's pairing code carries it (docs/protocol.md, "Playing through Mudlet on a
 * PC"): the introducing server's WebSocket [server], the [id] it knows the PC by, the SHA-256 [fingerprint] of the PC's
 * DTLS certificate, as an SDP `a=fingerprint` line writes it, and the [secret] the phone proves its pairing with.
 */
class RemotePairing(val server: String, val id: String, val fingerprint: String, secret: ByteArray) {
    private val key = secret.copyOf()
    val secret: ByteArray get() = key.copyOf()

    /**
     * The `mac` of an offer: the hex HMAC-SHA256, keyed with [secret], of the phone's own fingerprint in its offer,
     * which the PC checks before it answers (Mudlet's TRemoteIdentity::macFor).
     */
    fun proof(phoneFingerprint: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(phoneFingerprint.uppercase(Locale.ROOT).toByteArray(Charsets.ISO_8859_1)).joinToString("") { "%02x".format(it) }
    }

    /** The JSON the pairing link's fragment carries, which [fromJson] reads back. */
    fun toJson(): String = JSONObject()
        .put("s", server)
        .put("id", id)
        .put("fp", fingerprint)
        .put("k", Base64.getUrlEncoder().withoutPadding().encodeToString(key))
        .toString()

    override fun equals(other: Any?): Boolean = other is RemotePairing && other.server == server && other.id == id &&
        other.fingerprint == fingerprint && other.key.contentEquals(key)

    override fun hashCode(): Int = id.hashCode()

    // The secret stays out of logs and crash reports
    override fun toString(): String = "RemotePairing($server, $id)"

    companion object {
        private val ID = Regex("[A-Za-z0-9_-]{16,64}")
        private val LOOPBACK = Regex("127(\\.\\d{1,3}){3}")
        private val FINGERPRINT = Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")

        // Several times a pairing link's length. Any app can share a text with this one, and in a long one without a
        // space LINK tries every letter as the start of a link
        private const val MAX_TEXT = 4096

        // The first link in a shared text, which may be the link alone or the link in a sentence
        private val LINK = Regex("[A-Za-z][A-Za-z0-9+.-]*://\\S+#[A-Za-z0-9_-]+")

        /** The pairing in [text], the link the QR code holds or text with that link in it; null if there is none. */
        fun parse(text: String): RemotePairing? {
            if (text.length > MAX_TEXT) return null
            val link = LINK.find(text)?.value ?: return null
            val json = try {
                String(Base64.getUrlDecoder().decode(link.substringAfter('#')), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return fromJson(json)
        }

        /** A pairing from what [toJson] wrote, or a pairing link carries; null when any part of it is not usable. */
        fun fromJson(text: String): RemotePairing? {
            val json = try {
                JSONObject(text)
            } catch (_: JSONException) {
                return null
            }
            val url = json.optString("s")
            val scheme = url.substringBefore("://")
            // libdatachannel knows a scheme in lower case only
            val server = scheme.lowercase(Locale.ROOT) + url.removePrefix(scheme)
            val id = json.optString("id")
            val fingerprint = json.optString("fp").uppercase(Locale.ROOT)
            val secret = try {
                Base64.getUrlDecoder().decode(json.optString("k"))
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (!webSocketAllowed(server) || !ID.matches(id) || !FINGERPRINT.matches(fingerprint) || secret.size < 16) return null
            return RemotePairing(server, id, fingerprint, secret)
        }

        /**
         * Whether the phone may reach an introducing server at [url]: over TLS, or plain only on this device, as
         * Mudlet makes its pairing links (TRemoteAccess::webSocketUrl). The fingerprint check keeps another PC out either
         * way, but over plain WebSocket whoever is on the network path sees the PC's id and both ends' addresses.
         */
        fun webSocketAllowed(url: String): Boolean {
            val uri = try {
                URI(url)
            } catch (_: URISyntaxException) {
                return false
            }
            val host = uri.host ?: return false
            return when (uri.scheme?.lowercase(Locale.ROOT)) {
                "wss" -> true
                "ws" -> host.equals("localhost", ignoreCase = true) || LOOPBACK.matches(host) || host == "[::1]"
                else -> false
            }
        }
    }
}

/** What WebRTC's session descriptions say that the phone checks. */
object RemoteSdp {
    private val LINE = Regex("^a=fingerprint:(\\S+) (\\S+)\\s*$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

    /**
     * The SHA-256 fingerprint [sdp] holds its sender to, upper case; null unless there is exactly one fingerprint
     * line, a SHA-256 one. With more, which one DTLS is checked against depends on where each sits (Mudlet's
     * TRemotePeer::offerFingerprint refuses those too).
     */
    fun fingerprint(sdp: String): String? {
        val lines = LINE.findAll(sdp).toList()
        if (lines.size != 1) return null
        val (algorithm, value) = lines[0].destructured
        if (!algorithm.equals("sha-256", ignoreCase = true)) return null
        return value.uppercase(Locale.ROOT)
    }
}
