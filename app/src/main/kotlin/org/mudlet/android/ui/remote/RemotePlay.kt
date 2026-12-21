package org.mudlet.android.ui.remote

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONException
import org.json.JSONObject
import org.mudlet.android.data.PasswordStore
import org.mudlet.android.protocol.NativeRtc
import org.mudlet.android.protocol.RemoteConnector
import org.mudlet.android.protocol.RemoteException
import org.mudlet.android.protocol.RemotePairing
import org.mudlet.android.protocol.RemoteRefusal
import org.mudlet.android.protocol.Transport
import org.mudlet.android.ui.ProfileSession

/**
 * Playing through Mudlet on the player's PC or a server (docs/protocol.md, "Playing through Mudlet on a PC"): the
 * pairing with it, kept encrypted with the profiles' passwords ([PasswordStore]), and a [ProfileSession] whose link
 * goes over a WebRTC data channel to it rather than to this app's engine. That Mudlet serves the profile in front on
 * it, which it keeps, with the game's connection, its triggers and its scripts. State is Compose snapshot state,
 * written only on the main thread.
 */
// It holds only the application's Context (app), which leaks nothing
@SuppressLint("StaticFieldLeak")
object RemotePlay {
    // The name the pairing is stored under, with PasswordStore.Kind.REMOTE
    private const val STORED_AS = "pc"
    private const val TAG = "RemotePlay"

    /** The PC this phone is paired with; null for none. */
    val pairing: RemotePairing? get() = stored.value

    // Read when first asked for, not as the app starts: the KeyStore is slow to open
    private val stored by lazy { mutableStateOf(PasswordStore(app).get(STORED_AS, PasswordStore.Kind.REMOTE)?.let(::decode)) }

    /** A pairing link shared with the app, for the pairing screen to offer, until the player has answered it. */
    var offered by mutableStateOf<String?>(null)

    /** Why the last connect failed; null once one succeeds, and before any has been tried. */
    var refusal by mutableStateOf<RemoteRefusal?>(null)
        private set

    /** The kinds of address the open channel goes between, as [RemoteConnector.path] has them; empty until one opens. */
    var path by mutableStateOf("")
        private set

    /** Whether the game on the PC is what the player sees, from [start] to [stop]. */
    var shown by mutableStateOf(false)
        private set

    /** The game on the PC, from the first [start] after pairing until [forget]. */
    var session by mutableStateOf<ProfileSession?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context

    fun init(context: Context) {
        if (!::app.isInitialized) app = context.applicationContext
    }

    /** Pairs with the PC of the pairing link [text], in place of any before. False if it is no pairing link or could not be stored. */
    fun pair(text: String): Boolean {
        val paired = RemotePairing.parse(text) ?: return false
        if (!PasswordStore(app).set(STORED_AS, paired.toJson().toString(), PasswordStore.Kind.REMOTE)) return false
        endSession()
        stored.value = paired
        offered = null
        return true
    }

    /** Forgets the PC, so that a pairing link is needed to play through it again. False if it could not be, and nothing changed. */
    fun forget(): Boolean {
        if (!PasswordStore(app).forget(STORED_AS, PasswordStore.Kind.REMOTE)) return false
        endSession()
        stored.value = null
        return true
    }

    /** Connects to the PC, or picks up where the session left off, while the screen of the game on it is shown. */
    fun start() {
        val paired = pairing ?: return
        shown = true
        val game = session ?: ProfileSession("", null, app, connect = { connect(paired) }).also { session = it }
        game.start()
    }

    /** Closes the channel, as the screen goes; the PC keeps the game going, and [start] picks up after the last line here. */
    fun stop() {
        shown = false
        session?.stop()
    }

    /** Tries again at once, rather than when the link's wait after the last failure ends. */
    fun retry() {
        session?.wake()
    }

    private fun endSession() {
        session?.stop()
        session = null
        refusal = null
        path = ""
    }

    /**
     * Connects to the PC of a pairing, giving the channel and the kinds of address it goes between; the instrumented
     * tests (src/androidTest) put a fake engine here.
     */
    @VisibleForTesting
    internal var connector: (RemotePairing) -> Pair<Transport, String> = ::connectOverRtc

    private fun connectOverRtc(paired: RemotePairing): Pair<Transport, String> {
        try {
            NativeRtc.load()
        } catch (e: UnsatisfiedLinkError) {
            throw RemoteException(RemoteRefusal.FAILED, "libmudletrtc could not be loaded: ${e.message}")
        }
        val connector = RemoteConnector({ paired }, NativeRtc, caFile = { RemoteCertificates.file(app) })
        return connector.connect() to connector.path
    }

    // On the link's thread
    private fun connect(paired: RemotePairing): Transport = try {
        val (transport, opened) = connector(paired)
        report(paired, null, opened)
        transport
    } catch (e: RemoteException) {
        Log.w(TAG, "Mudlet on the PC was not reached: ${e.refusal}")
        report(paired, e.refusal, "")
        throw e
    }

    // Not once another PC has been paired with, whose session this is then no news of
    private fun report(paired: RemotePairing, why: RemoteRefusal?, opened: String) = main.post {
        if (pairing !== paired) return@post
        refusal = why
        path = opened
    }

    private fun decode(json: String): RemotePairing? = try {
        RemotePairing.fromJson(JSONObject(json))
    } catch (_: JSONException) {
        null
    }

    /** Whether a channel between the address kinds [path] is within one network, as Mudlet on the PC tells it: both ends' own addresses. */
    fun sameNetwork(path: String): Boolean = path == "host host"
}
