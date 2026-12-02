package org.mudlet.android.protocol

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The app's own Kotlin protocol code (EngineLink, FrameReader/Writer) against the
 * desktop build of the engine (libmudlet), over a Unix socket as on Android. Run by
 * native/tests/run_jvm_client_test.sh, which passes the engine binary and a fake game port.
 */
class EngineLinkJvmTest {
    private val engineBin = System.getProperty("engineBin").orEmpty()
    private val fakePort = System.getProperty("fakePort").orEmpty().toIntOrNull() ?: 0
    private val engineRequired = System.getProperty("engineRequired").toBoolean()
    private lateinit var socketPath: Path
    private lateinit var home: Path
    private var engine: Process? = null
    private val events = LinkedBlockingQueue<Any>()

    // JDK's close() waits for a blocked reader to leave read(); LocalSocket does not, so a
    // reader can wake after start() has already run. This makes that happen every time.
    @Volatile private var lateReaderWake = false

    @Before
    fun setUp() {
        val given = engineBin.isNotEmpty() && fakePort > 0
        val unset = "engineBin or fakePort not set; run native/tests/run_jvm_client_test.sh"
        if (engineRequired) assertTrue(unset, given) else assumeTrue(unset, given)
        assertTrue("no executable engine at $engineBin", File(engineBin).canExecute())
        val dir = Files.createTempDirectory("engine-jvm")
        socketPath = dir.resolve("engine.sock")
        home = dir.resolve("home")
        startEngine()
    }

    @After
    fun tearDown() {
        engine?.destroyForcibly()?.waitFor()
    }

    private fun startEngine() {
        // Mudlet's own files (its Lua, Mudlet.ini outside the config dir) stay in the test's directory too
        engine = ProcessBuilder(engineBin, "--socket", socketPath.toString(), "--heartbeat-ms", "1000")
            .apply {
                environment().putAll(
                    mapOf(
                        "QT_QPA_PLATFORM" to "offscreen",
                        "MUDLET_CONFIG_DIR" to home.resolve("mudlet").toString(),
                        "MUDLET_PROFILE" to "Jvm Test",
                        "HOME" to home.toString(),
                        "XDG_CONFIG_HOME" to home.resolve(".config").toString(),
                        "XDG_DATA_HOME" to home.resolve(".local/share").toString(),
                        "XDG_CACHE_HOME" to home.resolve(".cache").toString(),
                    ),
                )
            }
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
    }

    private fun connectUnix(path: Path = socketPath): Transport {
        val ch = SocketChannel.open(StandardProtocolFamily.UNIX)
        try {
            ch.connect(UnixDomainSocketAddress.of(path))
        } catch (e: IOException) {
            ch.close()
            throw e
        }
        // Own streams: Channels.newInputStream would serialise reads and writes on one lock
        return object : Transport {
            override val input = object : InputStream() {
                override fun read(): Int {
                    val b = ByteArray(1)
                    return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int = try {
                    ch.read(ByteBuffer.wrap(b, off, len))
                } catch (e: IOException) {
                    if (lateReaderWake) Thread.sleep(50)
                    throw e
                }
            }
            override val output = object : OutputStream() {
                override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                override fun write(b: ByteArray, off: Int, len: Int) {
                    val buf = ByteBuffer.wrap(b, off, len)
                    while (buf.hasRemaining()) ch.write(buf)
                }
            }
            override fun close() = ch.close()
        }
    }

    private fun newLink(
        path: Path = socketPath,
        profileSockets: Boolean = false,
        queue: LinkedBlockingQueue<Any> = events,
    ): EngineLink = EngineLink(
        { connectUnix(path) },
        object : EngineLink.Listener {
            override fun onAttached(hello: EngineMessage.Hello, sameInstance: Boolean) {
                queue.put(Attached(hello, sameInstance))
            }
            override fun onMessage(message: EngineMessage) {
                queue.put(message)
            }
            override fun onDetached(reason: String) {
                queue.put(Detached(reason))
            }
        },
        profileSockets = profileSockets,
    )

    private data class Attached(val hello: EngineMessage.Hello, val same: Boolean)
    private data class Detached(val reason: String)

    private inline fun <reified T> next(
        timeoutMs: Long = 5000,
        queue: LinkedBlockingQueue<Any> = events,
        pred: (T) -> Boolean = { true },
    ): T {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            val left = deadline - System.nanoTime()
            check(left > 0) { "timed out waiting for ${T::class.simpleName}" }
            val e = queue.poll(left, TimeUnit.NANOSECONDS) ?: continue
            if (e is T && pred(e)) return e
        }
    }

    private fun percentile(sorted: List<Long>, p: Int) = sorted[(sorted.size * p / 100).coerceAtMost(sorted.size - 1)]

    /** The console's text as it ends a line, or as its open tail, which the next line ends. */
    private fun shown(
        timeoutMs: Long = 5000,
        queue: LinkedBlockingQueue<Any> = events,
        pred: (String) -> Boolean,
    ): EngineMessage = next<EngineMessage>(timeoutMs, queue) {
        (it is EngineMessage.Line && pred(it.text)) || (it is EngineMessage.Tail && pred(it.text))
    }

    private fun text(message: EngineMessage) = (message as? EngineMessage.Line)?.text ?: (message as EngineMessage.Tail).text

    @Test
    fun aRefusalCarriesItsRequestsId() {
        val link = newLink()
        link.start()
        next<Attached>(ENGINE_START_MS)
        next<EngineMessage.Synced>()
        link.send(Requests.getWindowText("chat", -300, 300, 5))
        val refused = next<EngineMessage.Error>()
        assertEquals("getWindowText: there is no console named \"chat\"", refused.message)
        assertEquals(5, (refused.replyTo as Number).toInt())
        link.stop()
    }

    @Test
    fun theEncodingsTheAppOffersAreMudletsOwnInItsOrder() {
        val link = newLink()
        link.start()
        next<Attached>(ENGINE_START_MS)
        next<EngineMessage.Synced>()
        link.send(Requests.connect("127.0.0.1", fakePort, false))
        next<EngineMessage.Tail>(PROFILE_LOAD_MS) { it.prompt }
        link.send(Requests.runLua("echo(\"encodings \" .. table.concat(getServerEncodingsList(), \"|\") .. \"\\n\")", 1))
        val listed = text(shown { it.startsWith("encodings ") }).removePrefix("encodings ").split("|")
        assertEquals("the encodings Mudlet lists, in its order", ServerEncodings.names, listed)
        link.send(Requests.getSettings(listOf("serverEncoding"), 2))
        assertEquals(mapOf("serverEncoding" to ServerEncodings.DEFAULT), next<EngineMessage.SettingValues>().values)
        link.stop()
    }

    @Test
    fun severalProfilesEachOnTheirOwnSocket() {
        val control = newLink(profileSockets = true)
        control.start()
        assertEquals(null, next<Attached>(ENGINE_START_MS).hello.profile)
        for (name in listOf("North", "South")) {
            control.send(Requests.saveProfile(Profile(name, "127.0.0.1", fakePort, false, "", false), 1))
            next<EngineMessage.Profiles>()
        }
        control.send(Requests.openProfile("North", null, proxyPassword = null, connect = true, alongside = true, id = 2))
        next<EngineMessage.OpenProfiles> { (it.replyTo as? Number)?.toInt() == 2 }
        control.send(Requests.openProfile("South", null, proxyPassword = null, connect = true, alongside = true, id = 3))
        val asked = next<EngineMessage.OpenProfiles> { (it.replyTo as? Number)?.toInt() == 3 }.profiles
        assertEquals(listOf("North", "South"), asked.map { it.name })
        // libmudlet loads a profile after the answer, one at a time
        val open = next<EngineMessage.OpenProfiles>(PROFILE_LOAD_MS) { list ->
            list.profiles.size == 2 && list.profiles.all { it.state == OpenProfileState.LOADED }
        }.profiles
        assertEquals(listOf("North" to false, "South" to true), open.map { it.name to it.front })
        assertEquals(listOf(1, 2), open.map { it.slot })

        val queues = open.associate { it.name to LinkedBlockingQueue<Any>() }
        val links = open.associate { it.name to newLink(Path.of(it.socket), queue = queues.getValue(it.name)) }
        links.values.forEach(EngineLink::start)
        for ((name, queue) in queues) {
            assertEquals(name, next<Attached>(queue = queue).hello.profile)
            next<EngineMessage.Status>(PROFILE_LOAD_MS, queue) { it.key == "connection" && it.value == "connected" }
        }
        // The next line ends the first, which libmudlet holds as the open tail until then
        links.getValue("North").send(Requests.send("echo north only"))
        links.getValue("North").send(Requests.send("echo north next"))
        val said = next<EngineMessage.Line>(queue = queues.getValue("North")) { it.text.contains("north only") }
        next<EngineMessage.OpenProfiles> { list -> list.profiles.any { it.name == "North" && it.lastSeq >= said.seq } }
        val south = queues.getValue("South")
        while (true) {
            val e = south.poll(300, TimeUnit.MILLISECONDS) ?: break
            val leaked = (e is EngineMessage.Line || e is EngineMessage.Tail) && text(e).contains("north only")
            assertTrue("North's line reached South's socket: $e", !leaked)
        }

        control.send(Requests.closeProfile("South", 4))
        next<EngineMessage.OpenProfiles> { (it.replyTo as? Number)?.toInt() == 4 }
        val left = next<EngineMessage.OpenProfiles>(PROFILE_LOAD_MS) { list -> list.profiles.none { it.name == "South" } }.profiles
        assertEquals(listOf("North" to true), left.map { it.name to it.front })
        next<Detached>(PROFILE_LOAD_MS, south)
        links.values.forEach(EngineLink::stop)
        control.stop()
    }

    @Test
    fun clearingStoredMediaEmptiesTheGamesMediaAndSaysSoAsDesktopsButtonDoes() {
        val link = newLink()
        link.start()
        next<Attached>(ENGINE_START_MS)
        next<EngineMessage.Synced>()
        link.send(Requests.connect("127.0.0.1", fakePort, false))
        next<EngineMessage.Tail>(PROFILE_LOAD_MS) { it.prompt }
        link.send(Requests.runLua("echo(\"MEDIA=\" .. getMudletHomeDir() .. \"/media\\n\")", 1))
        val media = File(text(shown { it.contains("MEDIA=") }).substringAfter("MEDIA="))
        File(media, "sounds").mkdirs()
        File(media, "sounds/bell.wav").writeText("RIFF")
        val clear = MediaCache.clearLua("[  OK  ]  - Cleared.") { "[ WARN ]  - Not cleared: $it." }

        link.send(Requests.runLua(clear, 2))
        shown { it.endsWith("[  OK  ]  - Cleared.") }
        assertEquals("Cleared.", next<EngineMessage.Announce>().text)
        assertTrue("the media folder is gone", !media.exists())

        // Mudlet cannot make the folder where a file has its name
        media.writeText("not a folder")
        link.send(Requests.runLua(clear, 3))
        val failed = text(shown { "[ WARN ]  - Not cleared: " in it })
        assertTrue(failed, failed.endsWith("could not access the media directory \"${media.path}\"."))
        assertEquals(failed.substringAfter("]  - "), next<EngineMessage.Announce>().text)
        link.stop()
    }

    @Test
    fun protocolLatencyThroughputAndEngineDeath() {
        val link = newLink()
        link.start()
        val first = next<Attached>(ENGINE_START_MS).hello
        assertEquals(PROTOCOL_VERSION, first.version)
        next<EngineMessage.Synced>()

        // What is sent says which connection it went out on, as a text box's typing is counted by it
        assertEquals("the first connection", 1, link.sendOn(Requests.setScreenSize(100, 30)))
        // As the game screen gives it. Without it the main window is the console's 100 columns, and the dock the starter
        // UI builds for the banner's tell takes up to a quarter of them from what the game is told, as on the desktop
        link.send(Requests.setMainWindowSize(1000, 800))

        // libmudlet makes the profile when it is given a game, and shows a GA prompt as the open tail
        link.send(Requests.connect("127.0.0.1", fakePort, false))
        val banner = next<EngineMessage.Tail>(PROFILE_LOAD_MS) { it.prompt }
        assertEquals("HP:100> ", banner.text)

        link.send(Requests.runLua("tempTrigger(\"tells you\", function() showNotification(\"Tell\", line) end) echo(\"answer \" .. 6 * 7 .. \"\\n\")", 99))
        // The echo's line is sent while the Lua runs, before luaResult, and next() drops what it skips
        shown { it.endsWith("answer 42") }
        val lua = next<EngineMessage.Status> { it.key == "luaResult" }
        assertEquals("ran", lua.value)
        assertEquals(99, (lua.replyTo as Number).toInt())
        link.send(Requests.send("tell"))
        assertEquals("showNotification() reached the JVM client", "Tell", next<EngineMessage.Notify>().title)

        // Mudlet tells the game a new size once it has held for 0.3 s, and no more columns than the main console wraps
        // at, which the starter UI fits to what its dock leaves of the main window (Mudlet/Mudlet#13124)
        link.send(Requests.send("naws"))
        shown { it == "NAWS asked" }
        val deadline = System.nanoTime() + 5_000_000_000
        var size: String
        var expected: String
        do {
            link.send(Requests.runLua("echo(\"WRAP: \" .. getWindowWrap(\"main\") .. \"\\n\")", 100))
            val wrap = text(shown { it.startsWith("WRAP: ") }).removePrefix("WRAP: ").toInt()
            expected = "SIZE: ${minOf(100, wrap)}x30"
            link.send(Requests.send("size"))
            size = text(shown { it.startsWith("SIZE:") })
        } while (size != expected && System.nanoTime() < deadline)
        assertEquals("the game was told the console's size up to the main console's wrap, not the main window's grid", expected, size)

        // Ping round trips through the app's EngineLink
        val rtts = (0 until 3000).map { link.ping()!! / 1000 }.drop(300).sorted()
        println("JVM: ping n=${rtts.size} median=${rtts[rtts.size / 2]}us p99=${percentile(rtts, 99)}us max=${rtts.last()}us")

        // Paced floods, decoded by FrameReader the way the UI does
        for (rate in listOf(25_000, 50_000, 100_000, 200_000)) {
            link.send(Requests.send("echo before $rate"))
            shown { it == "You said: before $rate" }
            events.clear()
            link.send(Requests.send("pace $rate $rate"))
            var lines = 0
            var skipped = 0L
            while (true) {
                when (val e = events.poll(30, TimeUnit.SECONDS) ?: error("flood timed out")) {
                    is EngineMessage.Line -> {
                        if (e.text.startsWith("Line ")) lines++
                        if (e.text == "FLOOD DONE") break
                    }

                    is EngineMessage.Tail -> if (e.text == "FLOOD DONE") break

                    is EngineMessage.Gap -> skipped += e.skipped

                    else -> {}
                }
            }
            println("JVM: paced $rate lines/s for 1 s: delivered $lines, skipped $skipped")
            // A gap can also take the echo line before the flood, which the open tail ended
            assertTrue("every flood line delivered or counted in a gap: $lines + $skipped", lines + skipped in rate.toLong()..rate + 1L)
        }

        // Detach and reattach to the same engine: only the lines that arrived meanwhile come back
        link.stop()
        val seqBefore = link.lastSeq
        Thread.sleep(200)
        events.clear()
        val link2 = EngineLink(
            ::connectUnix,
            object : EngineLink.Listener {
                override fun onAttached(hello: EngineMessage.Hello, sameInstance: Boolean) = events.put(Attached(hello, sameInstance))
                override fun onMessage(message: EngineMessage) = events.put(message)
                override fun onDetached(reason: String) = events.put(Detached(reason))
            },
        )
        link2.start()
        next<Attached>()
        next<EngineMessage.Synced>()
        link2.stop()
        println("JVM: a new link (no instance) re-synced; seq before detach was $seqBefore")

        // Engine death and restart, with the original link reconnecting on its own
        events.clear()
        link.start()
        assertTrue(next<Attached>().same)
        assertEquals("each attach is a new connection", 2, link.connection)
        val synced = next<EngineMessage.Synced>()
        assertTrue("reattach to the same engine replays nothing", synced.seq == seqBefore)

        // Rotation: stop() and start() back to back must leave exactly one reader attached
        events.clear()
        lateReaderWake = true
        link.stop()
        link.start()
        assertTrue(next<Attached>().same)
        next<EngineMessage.Synced>()
        Thread.sleep(1000)
        lateReaderWake = false
        assertTrue("no second attach or detach after a quick restart", events.none { it is Attached || it is Detached })
        println("JVM: stop()+start() back to back reattached once, with no reconnect fight")
        val killedAt = System.nanoTime()
        ProcessHandle.of(first.pid.toLong()).ifPresent { it.destroyForcibly() }
        next<Detached>()
        val detectUs = (System.nanoTime() - killedAt) / 1000
        startEngine()
        val restarted = next<Attached>(ENGINE_START_MS)
        val reconnectMs = (System.nanoTime() - killedAt) / 1_000_000
        assertTrue("new engine instance", !restarted.same && restarted.hello.instance != first.instance)
        println("JVM: engine killed -> EOF seen in ${detectUs}us; link reattached to the restarted engine ${reconnectMs}ms after the kill")
        link.stop()
    }

    private companion object {
        const val ENGINE_START_MS = 30_000L
        const val PROFILE_LOAD_MS = 30_000L
    }
}
