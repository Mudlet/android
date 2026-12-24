package org.mudlet.android.protocol

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStream
import java.util.Base64

/** The run encoding and message types of native/enginehost/SocketBridge.cpp, without an engine. */
class ProtocolTest {
    @Test
    fun runsOfEachLengthFlattenToTheSameStride() {
        val line = FrameReader.parse(
            JSONObject("""{"t":"line","seq":7,"text":"abcdef","prompt":false,"runs":[[0,1,9],[1,2,-1,4,5],[3,3,${RUN_RGB or 0x123456},-1,0,42]]}"""),
        ) as EngineMessage.Line
        assertArrayEquals(
            intArrayOf(0, 1, 9, -1, 0, 0, 1, 2, -1, 4, RUN_BOLD or RUN_UNDERLINE, 0, 3, 3, RUN_RGB or 0x123456, -1, 0, 42),
            line.runs,
        )
        assertEquals(3 * RUN_STRIDE, line.runs.size)
    }

    @Test
    fun theNewStylesHaveBitsOfTheirOwn() {
        val bits = listOf(RUN_BOLD, RUN_ITALIC, RUN_UNDERLINE, RUN_STRIKE, RUN_REVERSE, RUN_OVERLINE, RUN_BLINK, RUN_FAST_BLINK, RUN_CONCEALED)
        assertEquals(listOf(1, 2, 4, 8, 16, 32, 64, 128, 256), bits)
    }

    @Test
    fun tailAndClearParse() {
        val tail = FrameReader.parse(JSONObject("""{"t":"tail","text":"HP> ","runs":[[0,2,1,-1,1]],"prompt":true,"time":1700000000123}""")) as EngineMessage.Tail
        assertEquals("HP> ", tail.text)
        assertTrue(tail.prompt)
        assertEquals(1_700_000_000_123L, tail.time)
        assertArrayEquals(intArrayOf(0, 2, 1, -1, 1, 0), tail.runs)
        assertEquals(EngineMessage.Clear, FrameReader.parse(JSONObject("""{"t":"clear"}""")))
    }

    @Test
    fun lineUpdatedParses() {
        val edited = FrameReader.parse(JSONObject("""{"t":"lineUpdated","seq":7,"text":"You see a rat.","runs":[[0,3,1,-1,1]],"prompt":false}""")) as EngineMessage.LineUpdated
        assertEquals(7L, edited.seq)
        assertEquals("You see a rat.", edited.text)
        assertArrayEquals(intArrayOf(0, 3, 1, -1, 1, 0), edited.runs)
        assertFalse(edited.deleted)
        val deleted = FrameReader.parse(JSONObject("""{"t":"lineUpdated","seq":8,"deleted":true}""")) as EngineMessage.LineUpdated
        assertEquals(8L, deleted.seq)
        assertTrue(deleted.deleted)
        assertEquals("", deleted.text)
        assertEquals(0, deleted.runs.size)
    }

    @Test
    fun profilesParseInTheEnginesOrder() {
        val message = FrameReader.parse(
            JSONObject(
                """{"t":"profiles","re":"r1","profiles":[""" +
                    """{"name":"Beta","host":"b.example","port":4000,"tls":true,"login":"hero","autoReconnect":true},""" +
                    """{"name":"Alpha","host":"a.example","port":23,"tls":false,"login":"","autoReconnect":false}]}""",
            ),
        )
        assertEquals(
            EngineMessage.Profiles(
                listOf(Profile("Beta", "b.example", 4000, true, "hero", true), Profile("Alpha", "a.example", 23, false, "", false)),
                "r1",
            ),
            message,
        )
        assertEquals(EngineMessage.Error("openProfile: no", 5), FrameReader.parse(JSONObject("""{"t":"error","message":"openProfile: no","re":5}""")))
    }

    @Test
    fun theProfileRequestsCarryWhatTheEngineReads() {
        val saved = Requests.saveProfile(Profile("Alpha", "a.example", 4000, true, "hero", false), 1)
        val fields = mapOf("t" to "saveProfile", "name" to "Alpha", "host" to "a.example", "port" to 4000, "tls" to true, "login" to "hero")
        assertEquals(fields + mapOf("autoReconnect" to false, "id" to 1L), saved.toMap())
        assertEquals(
            mapOf("t" to "openProfile", "name" to "Alpha", "connect" to false, "id" to 2L),
            Requests.openProfile("Alpha", null, proxyPassword = null, connect = false, alongside = false, id = 2).toMap(),
        )
        assertEquals("pw", Requests.openProfile("Alpha", "pw", proxyPassword = null, connect = true, alongside = false, id = 3).getString("password"))
        assertEquals(true, Requests.openProfile("Alpha", null, proxyPassword = null, connect = true, alongside = true, id = 3).getBoolean("alongside"))
        val proxied = Requests.openProfile("Alpha", null, proxyPassword = "proxy-pw", connect = true, alongside = false, id = 3)
        assertEquals("proxy-pw", proxied.getString("proxyPassword"))
        assertEquals(false, proxied.has("password"))
        assertEquals(mapOf("t" to "deleteProfile", "name" to "Alpha", "id" to 4L), Requests.deleteProfile("Alpha", unused = false, id = 4).toMap())
        assertEquals(mapOf("t" to "deleteProfile", "name" to "Alpha", "unused" to true, "id" to 5L), Requests.deleteProfile("Alpha", unused = true, id = 5).toMap())
        assertEquals(mapOf("t" to "listProfiles", "id" to 5L), Requests.listProfiles(5).toMap())
    }

    @Test
    fun theOpenProfilesRequestsAndMessages() {
        assertEquals(false, Requests.hello(null, 0, profileSockets = false, opensUrls = false).has("profileSockets"))
        assertEquals(true, Requests.hello(null, 0, profileSockets = true, opensUrls = false).getBoolean("profileSockets"))
        assertEquals(false, Requests.hello(null, 0, profileSockets = true, opensUrls = false).has("opensUrls"))
        assertEquals(true, Requests.hello(null, 0, profileSockets = true, opensUrls = true).getBoolean("opensUrls"))
        assertEquals(mapOf("t" to "closeProfile", "name" to "Beta", "id" to 6L), Requests.closeProfile("Beta", 6).toMap())
        assertEquals(mapOf("t" to "setFront", "name" to "Beta"), Requests.setFront("Beta").toMap())
        assertEquals(mapOf("t" to "markSeen", "name" to "Beta", "seq" to 12L), Requests.markSeen("Beta", 12).toMap())
        assertEquals(
            EngineMessage.Hello(15, 7, "7-1-2", "Beta"),
            FrameReader.parse(JSONObject("""{"t":"hello","v":15,"pid":7,"instance":"7-1-2","profile":"Beta"}""")),
        )
        assertEquals(EngineMessage.Hello(15, 7, "7-1"), FrameReader.parse(JSONObject("""{"t":"hello","v":15,"pid":7,"instance":"7-1"}""")))
        val beta = OpenProfile("Beta", 2, "/s/engine-p2.sock", OpenProfileState.CLOSING, "connected", 40, 3, true, false)
        assertEquals(
            EngineMessage.OpenProfiles(listOf(beta), 6),
            FrameReader.parse(
                JSONObject(
                    """{"t":"openProfiles","re":6,"profiles":[{"name":"Beta","slot":2,"socket":"/s/engine-p2.sock",""" +
                        """"state":"closing","connection":"connected","lastSeq":40,"unread":3,"attention":true,"front":false}]}""",
                ),
            ),
        )
        // An engine that does not say is not given a password it may hold already
        assertEquals(true, beta.passwordGiven)
        val restored = FrameReader.parse(JSONObject("""{"t":"openProfiles","profiles":[{"name":"Beta","state":"restoring","passwordGiven":false}]}"""))
        assertEquals(listOf(false), (restored as EngineMessage.OpenProfiles).profiles.map { it.passwordGiven })
        assertEquals(OpenProfileState.LOADED, OpenProfileState.fromWire("someday"))
    }

    @Test
    fun theInputLineMessagesParse() {
        assertEquals(EngineMessage.HiddenInput(true), FrameReader.parse(JSONObject("""{"t":"hiddenInput","wanted":true}""")))
        assertEquals(EngineMessage.HiddenInput(false), FrameReader.parse(JSONObject("""{"t":"hiddenInput","wanted":false}""")))
        assertEquals(
            EngineMessage.History(listOf("north", "say hi")),
            FrameReader.parse(JSONObject("""{"t":"history","lines":["north","say hi"]}""")),
        )
        assertEquals(EngineMessage.History(emptyList()), FrameReader.parse(JSONObject("""{"t":"history","lines":[]}""")))
        assertEquals(EngineMessage.CommandLine("x"), FrameReader.parse(JSONObject("""{"t":"commandLine","text":"x"}""")))
        assertEquals(
            EngineMessage.Status("completion", "say hello", 6),
            FrameReader.parse(JSONObject("""{"t":"status","key":"completion","value":"say hello","re":6}""")),
        )
    }

    @Test
    fun theInputLineRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "sendHidden", "text" to "pw"), Requests.sendHidden("pw").toMap())
        assertEquals(mapOf("t" to "dismissHidden"), Requests.dismissHidden().toMap())
        assertEquals(mapOf("t" to "complete", "text" to "say he", "fromHistory" to false, "id" to 6L), Requests.complete("say he", false, 6).toMap())
        assertEquals(true, Requests.complete("say", true, 7).getBoolean("fromHistory"))
    }

    @Test
    fun announceParses() {
        assertEquals(EngineMessage.Announce("hi", true), FrameReader.parse(JSONObject("""{"t":"announce","text":"hi","assertive":true}""")))
        assertEquals(EngineMessage.Announce("hi", false), FrameReader.parse(JSONObject("""{"t":"announce","text":"hi","assertive":false}""")))
    }

    @Test
    fun aLinkParsesWithItsMenuAndOnlyTheLookItSets() {
        val link = FrameReader.parse(
            JSONObject(
                """{"t":"link","link":3,"tooltip":"the stew","menu":true,"menuTitle":"Stew","spoiler":false,"revealed":false,
                |"disabled":false,"concealed":false,"visited":true,"selected":false,"fg":${RUN_RGB or 0x00ffff},"styles":$RUN_BOLD,"re":7,
                |"items":[{"label":"Look","enabled":true,"separator":false},{"label":"","enabled":false,"separator":true}]}
                """.trimMargin(),
            ),
        )
        assertEquals(
            EngineMessage.Link(
                3, null, "the stew", true, "Stew", listOf(LinkItem("Look", true, false), LinkItem("", false, true)),
                spoiler = false, revealed = false, disabled = false, concealed = false, visited = true, selected = false,
                fg = RUN_RGB or 0x00ffff, bg = null, styles = RUN_BOLD, replyTo = 7,
            ),
            link,
        )
        assertEquals(EngineMessage.LinksChanged(listOf(3, 5)), FrameReader.parse(JSONObject("""{"t":"linksChanged","ids":[3,5]}""")))
    }

    @Test
    fun followLinkSendsAnItemOnlyWhenGiven() {
        assertEquals(mapOf("t" to "followLink", "link" to 3, "id" to 1L), Requests.followLink(3, null, null, 1).toMap())
        assertEquals(mapOf("t" to "followLink", "link" to 3, "item" to 0, "id" to 1L), Requests.followLink(3, 0, null, 1).toMap())
        assertEquals(mapOf("t" to "getLink", "link" to 3, "id" to 1L), Requests.getLink(3, null, 1).toMap())
    }

    @Test
    fun aScriptWindowsLinkIsAskedForAndFollowedByTheWindowsName() {
        assertEquals(mapOf("t" to "getLink", "link" to 2, "window" to "chat", "id" to 4L), Requests.getLink(2, "chat", 4).toMap())
        assertEquals(
            mapOf("t" to "followLink", "link" to 2, "item" to 1, "window" to "chat", "id" to 4L),
            Requests.followLink(2, 1, "chat", 4).toMap(),
        )
        val link = FrameReader.parse(
            JSONObject(
                """{"t":"link","link":2,"window":"chat","tooltip":"","menu":false,"menuTitle":"","spoiler":false,"revealed":false,
                |"disabled":false,"concealed":false,"visited":false,"selected":false,"items":[]}
                """.trimMargin(),
            ),
        ) as EngineMessage.Link
        assertEquals("chat", link.window)
    }

    @Test
    fun setScreenSizeCarriesColumnsAndRows() {
        assertEquals(mapOf("t" to "setScreenSize", "columns" to 100, "rows" to 30), Requests.setScreenSize(100, 30).toMap())
    }

    @Test
    fun setAppStateCarriesBothFlags() {
        assertEquals(mapOf("t" to "setAppState", "active" to false, "minimized" to true), Requests.setAppState(false, true).toMap())
    }

    @Test
    fun scriptSpeechRequestAndSpeakParse() {
        assertEquals(mapOf("t" to "setScriptSpeech", "screenReader" to true), Requests.setScriptSpeech(true).toMap())
        assertEquals(mapOf("t" to "setScriptSpeech", "screenReader" to false), Requests.setScriptSpeech(false).toMap())
        assertEquals(EngineMessage.Speak("You are hungry."), FrameReader.parse(JSONObject("""{"t":"speak","text":"You are hungry."}""")))
    }

    @Test
    fun attentionAndMoveTypedLineParse() {
        assertEquals(EngineMessage.Attention(3000), FrameReader.parse(JSONObject("""{"t":"attention","ms":3000}""")))
        assertEquals(EngineMessage.Attention(0), FrameReader.parse(JSONObject("""{"t":"attention","ms":0}""")))
        assertEquals(EngineMessage.MoveTypedLine, FrameReader.parse(JSONObject("""{"t":"moveTypedLine"}""")))
    }

    @Test
    fun scriptWindowsParseWithTheirOptionalParts() {
        val message = FrameReader.parse(
            JSONObject(
                """{"t":"windows","full":true,"windows":[""" +
                    """{"name":"side","kind":"userWindow","parent":"","x":0,"y":0,"w":300,"h":200,"visible":true,"shown":true,"stack":0,""" +
                    """"bg":${RUN_RGB or 0x102030},"fontFamily":"Mono","fontSize":10.5,"inDock":true,"autoDock":false,"dockArea":"left",""" +
                    """"dockFloating":true,"dockTitle":"Side","scrolledBackTo":12,"columns":40,"rows":10,"scrollBar":true,"timeStamps":false},""" +
                    """{"name":"side","kind":"commandLine","parent":"side","parentKind":"userWindow","x":0,"y":0,"w":0,"h":0,""" +
                    """"visible":true,"shown":false,"stack":1,"inDock":false,"styleSheet":"QPlainTextEdit { color: red }"},""" +
                    """{"name":"hp_text","kind":"label","parent":"","x":10,"y":600,"w":200,"h":20,"visible":true,"shown":true,"stack":3,""" +
                    """"bg":$RUN_RGB,"bgAlpha":0,"inDock":false},""" +
                    """{"name":"later","kind":"hologram","parent":"","x":0,"y":0,"w":1,"h":1,"visible":true,"shown":true,"stack":2,"inDock":false}],""" +
                    """"removed":[{"name":"chat","kind":"miniConsole"},{"name":"x","kind":"hologram"}]}""",
            ),
        ) as EngineMessage.Windows
        assertTrue(message.full)
        val side = ScriptWindow(
            "side", WindowKind.USER_WINDOW, "", null, 0, 0, 300, 200, true, true, 0, RUN_RGB or 0x102030, 255, "Mono", 10.5, true,
            ScriptWindow.Dock(false, "left", true, "Side"), ScriptWindow.Console(12, 40, 10, true, false),
        )
        val line = ScriptWindow(
            "side", WindowKind.COMMAND_LINE, "side", WindowKind.USER_WINDOW, 0, 0, 0, 0, true, false, 1, -1, 255, null, 0.0, false, null, null,
            styleSheet = "QPlainTextEdit { color: red }",
        )
        // A transparent background, as a gauge's text label has
        val text = ScriptWindow("hp_text", WindowKind.LABEL, "", null, 10, 600, 200, 20, true, true, 3, RUN_RGB, 0, null, 0.0, false, null, null)
        // A kind the app does not know is left out
        assertEquals(listOf(side, line, text), message.windows)
        assertEquals(WindowKey("side", WindowKind.COMMAND_LINE), line.key)
        assertEquals(listOf(WindowKey("chat", WindowKind.MINI_CONSOLE)), message.removed)
        val update = FrameReader.parse(JSONObject("""{"t":"windows","windows":[]}""")) as EngineMessage.Windows
        assertEquals(EngineMessage.Windows(false, emptyList(), emptyList()), update)
    }

    @Test
    fun windowTextMainAreaAndCommandLinesParse() {
        val text = FrameReader.parse(
            JSONObject(
                """{"t":"windowText","window":"chat","lineCount":3,"first":1,"re":"w1","lines":[""" +
                    """{"text":"hello","runs":[[0,5,${RUN_RGB or 0xff0000}]],"prompt":false,"wrapped":false},""" +
                    """{"text":"HP>","runs":[],"prompt":true,"wrapped":true}]}""",
            ),
        ) as EngineMessage.WindowText
        assertEquals("chat", text.window)
        assertEquals(3, text.lineCount)
        assertEquals(1, text.first)
        assertEquals("w1", text.replyTo)
        assertEquals(listOf("hello", "HP>"), text.lines.map { it.text })
        assertArrayEquals(intArrayOf(0, 5, RUN_RGB or 0xff0000, -1, 0, 0), text.lines[0].runs)
        assertTrue(text.lines[1].prompt && text.lines[1].wrapped)
        assertEquals(
            EngineMessage.MainArea(800, 600, 90, 30, 10, 0, 780, 600, RUN_RGB or 0x0a141e),
            FrameReader.parse(JSONObject("""{"t":"mainArea","w":800,"h":600,"columns":90,"rows":30,"textX":10,"textY":0,"textW":780,"textH":600,"borderColor":${RUN_RGB or 0x0a141e}}""")),
        )
        // From an engine before borderColor: none
        assertEquals(-1, (FrameReader.parse(JSONObject("""{"t":"mainArea","w":800,"h":600}""")) as EngineMessage.MainArea).borderColor)
        assertEquals(EngineMessage.WindowCommandLine("chat", "say hi"), FrameReader.parse(JSONObject("""{"t":"windowCommandLine","name":"chat","text":"say hi"}""")))
    }

    @Test
    fun theScriptWindowRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "setMainWindowSize", "w" to 800, "h" to 600), Requests.setMainWindowSize(800, 600).toMap())
        assertEquals(
            mapOf("t" to "getWindowText", "window" to "chat", "first" to -300, "count" to 300, "id" to 8L),
            Requests.getWindowText("chat", -300, 300, 8).toMap(),
        )
        assertEquals(
            mapOf("t" to "placeUserWindow", "name" to "side", "x" to 1, "y" to 2, "w" to 3, "h" to 4, "floating" to true),
            Requests.placeUserWindow("side", 1, 2, 3, 4, true).toMap(),
        )
        assertEquals(mapOf("t" to "closeUserWindow", "name" to "side"), Requests.closeUserWindow("side").toMap())
        assertEquals(mapOf("t" to "sendWindowCommandLine", "name" to "chat", "text" to "look"), Requests.sendWindowCommandLine("chat", "look").toMap())
        assertEquals(mapOf("t" to "setTextBoxText", "name" to "notes", "text" to "one\ntwo"), Requests.setTextBoxText("notes", "one\ntwo").toMap())
        assertEquals(mapOf("t" to "selectFrameTab", "name" to "chat"), Requests.selectFrameTab("chat").toMap())
        assertEquals(
            mapOf("t" to "followLabelLink", "label" to "nav", "href" to "send:north ", "id" to 7L),
            Requests.followLabelLink("nav", "send:north ", 7).toMap(),
        )
    }

    @Test
    fun anMxpFramesTabsParseWithThePageInFront() {
        fun frame(tabs: String) = (
            FrameReader.parse(
                JSONObject(
                    """{"t":"windows","windows":[{"name":"tabs","kind":"mxpFrame","parent":"","x":0,"y":0,"w":400,"h":300,""" +
                        """"visible":true,"shown":true,"stack":0,"inDock":false,"columns":40,"rows":10,"scrollBar":true,"timeStamps":false$tabs}]}""",
                ),
            ) as EngineMessage.Windows
            ).windows.single().frameTabs
        val tabs = frame(""","tabs":["tabs","chat","log"],"tabTitles":["Tabs","Chat",""],"tabCurrent":1""")
        // An empty title is the page's name, as Mudlet's tab shows a frame with none
        assertEquals(
            ScriptWindow.FrameTabs(
                listOf(ScriptWindow.FrameTabs.Page("tabs", "Tabs"), ScriptWindow.FrameTabs.Page("chat", "Chat"), ScriptWindow.FrameTabs.Page("log", "log")),
                1,
            ),
            tabs,
        )
        assertEquals("chat", tabs!!.front.name)
        // None for a frame without a header, and for tabs that cannot be read
        assertNull(frame(""))
        assertNull(frame(""","tabs":[],"tabTitles":[],"tabCurrent":0"""))
        assertNull(frame(""","tabs":["tabs"],"tabTitles":["Tabs"],"tabCurrent":1"""))
        assertNull(frame(""","tabs":["tabs"],"tabTitles":["Tabs"]"""))
        assertEquals(listOf("tabs", "chat"), frame(""","tabs":["tabs","chat"],"tabCurrent":0""")!!.pages.map { it.title })
    }

    @Test
    fun aTextBoxParsesWithWhatAScriptSet() {
        assertEquals(
            EngineMessage.TextBox(TextBoxContent("notes", "one\ntwo", true, "Your notes", "color: red;", true), typed = 3),
            FrameReader.parse(
                JSONObject(
                    """{"t":"textBox","name":"notes","text":"one\ntwo","readOnly":true,"placeholder":"Your notes",""" +
                        """"styleSheet":"color: red;","tabMovesFocus":true,"typed":3}""",
                ),
            ),
        )
        assertEquals(
            EngineMessage.TextBox(TextBoxContent("notes", "", false, "", "", false)),
            FrameReader.parse(JSONObject("""{"t":"textBox","name":"notes","text":"","readOnly":false,"placeholder":"","styleSheet":"","tabMovesFocus":false}""")),
        )
    }

    @Test
    fun whatThePlayerTypesIsKeptAsPlainTextAsTheEngineKeepsIt() {
        // As QTextDocument::setPlainText() then toPlainText() leave it
        assertEquals("a b\nc\nd\ne\nf\ng", TextBoxContent.plain("a\u00A0b\r\nc\rd\u2028e\u2029f\ng"))
        assertEquals("x\n\ny", TextBoxContent.plain("x\uFDD0\uFDD1y"))
        // A tab, a zero-width space and the others are kept
        assertEquals("\t\u000B\u000C\u0085\u200Bé", TextBoxContent.plain("\t\u000B\u000C\u0085\u200Bé"))
        assertEquals("\n\n", TextBoxContent.plain("\r\n\r\n"))
    }

    @Test
    fun labelsParseWithTheirOptionalParts() {
        val full = FrameReader.parse(
            JSONObject(
                """{"t":"label","name":"box","text":"<b>hi</b>","image":"/data/a.svg","svg":true,"svgTint":${RUN_RGB or 0xff0000},""" +
                    """"svgTintAlpha":128,"svgRotation":90.5,"svgShearX":0.25,"svgShearY":-0.5,"movie":"/data/b.gif","moviePaused":true,""" +
                    """"movieFrame":3,"movieSpeed":50,"movieW":64,"movieH":48,"toolTip":"tip","clickThrough":true,"accessibleName":"Box",""" +
                    """"accessibleButton":true,"liveRegion":"assertive","value":30.5,"valueMin":-10,"valueMax":200,"styleSheet":"QLabel { color: red; }"}""",
            ),
        )
        assertEquals(
            EngineMessage.Label(
                LabelContent(
                    "box", "<b>hi</b>", "/data/a.svg", true, RUN_RGB or 0xff0000, 128, 90.5, 0.25, -0.5, "/data/b.gif", true, 3, 50, 64, 48,
                    "tip", true, "Box", true, LiveRegion.ASSERTIVE, AccessibleValue(30.5, -10.0, 200.0), "QLabel { color: red; }",
                ),
            ),
            full,
        )
        // The engine leaves out the parts at their defaults
        val plain = FrameReader.parse(
            JSONObject(
                """{"t":"label","name":"box","text":"","image":"","svg":false,"movie":"","moviePaused":false,"movieFrame":-1,""" +
                    """"movieSpeed":100,"toolTip":"","clickThrough":false,"accessibleName":"","accessibleButton":false,"styleSheet":""}""",
            ),
        ) as EngineMessage.Label
        assertEquals(
            LabelContent("box", "", "", false, -1, 255, 0.0, 0.0, 0.0, "", false, -1, 100, null, null, "", false, "", false, LiveRegion.OFF, null, ""),
            plain.label,
        )
    }

    @Test
    fun aLabelsLiveRegionParsesAndOneThisClientDoesNotKnowIsOff() {
        fun liveRegion(wire: String) = (FrameReader.parse(JSONObject().put("t", "label").put("name", "box").put("liveRegion", wire)) as EngineMessage.Label).label.liveRegion
        assertEquals(LiveRegion.POLITE, liveRegion("polite"))
        assertEquals(LiveRegion.ASSERTIVE, liveRegion("assertive"))
        assertEquals(LiveRegion.OFF, liveRegion("off"))
        assertEquals(LiveRegion.OFF, liveRegion("loud"))
        assertEquals(LiveRegion.OFF, liveRegion("Polite"))
    }

    @Test
    fun aLabelsAccessibleValueParsesAndOneThatCannotBeReadIsNone() {
        fun accessibleValue(vararg fields: Pair<String, Any>): AccessibleValue? {
            val message = JSONObject().put("t", "label").put("name", "hp_back")
            for ((key, value) in fields) message.put(key, value)
            return (FrameReader.parse(message) as EngineMessage.Label).label.accessibleValue
        }
        assertEquals(AccessibleValue(30.0, 0.0, 60.0), accessibleValue("value" to 30, "valueMin" to 0, "valueMax" to 60))
        assertEquals("the range is 0 to 100 when not given", AccessibleValue(40.0, 0.0, 100.0), accessibleValue("value" to 40))
        assertEquals("a value past either end is that end", AccessibleValue(60.0, 0.0, 60.0), accessibleValue("value" to 75, "valueMax" to 60))
        assertEquals(AccessibleValue(-5.0, -5.0, 5.0), accessibleValue("value" to -9, "valueMin" to -5, "valueMax" to 5))
        assertNull("no value, no accessible value", accessibleValue("valueMin" to 0, "valueMax" to 60))
        assertNull("an empty range", accessibleValue("value" to 5, "valueMin" to 5, "valueMax" to 5))
        assertNull("a range the wrong way round", accessibleValue("value" to 5, "valueMin" to 10, "valueMax" to 0))
        assertNull("a value that is not a number", accessibleValue("value" to "lots"))
        assertNull("a value that is a string", accessibleValue("value" to "5"))
        assertNull("a maximum that is not finite", accessibleValue("value" to 5, "valueMax" to "Infinity"))
        assertNull("a minimum that is not a number", accessibleValue("value" to 5, "valueMin" to "low"))
        assertNull("a value that is null", accessibleValue("value" to JSONObject.NULL))
        assertNull("a range too wide for a double", accessibleValue("value" to 1e308, "valueMin" to -1e308, "valueMax" to 1e308))
    }

    @Test
    fun anAccessibleValuesPercentIsHowFarItIsAcrossItsRange() {
        assertEquals(15, AccessibleValue(30.0, 0.0, 200.0).percent)
        assertEquals(25, AccessibleValue(-5.0, -10.0, 10.0).percent)
        assertEquals(0, AccessibleValue(1.0, 1.0, 2.0).percent)
        assertEquals(100, AccessibleValue(2.0, 1.0, 2.0).percent)
        assertEquals(33, AccessibleValue(1.0, 0.0, 3.0).percent)
        // Only one that a screen reader can read is made, as the parser makes it
        assertThrows(IllegalArgumentException::class.java) { AccessibleValue(5.0, 5.0, 5.0) }
        assertThrows(IllegalArgumentException::class.java) { AccessibleValue(11.0, 0.0, 10.0) }
        assertThrows(IllegalArgumentException::class.java) { AccessibleValue(Double.NaN, 0.0, 10.0) }
        assertThrows(IllegalArgumentException::class.java) { AccessibleValue(1e308, -1e308, 1e308) }
    }

    @Test
    fun anImageDecodesItsPng() {
        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0, -1)
        val image = FrameReader.parse(
            JSONObject().put("t", "image").put("path", "/data/a.png").put("png", Base64.getEncoder().encodeToString(png)).put("w", 4).put("h", 3).put("re", 9),
        ) as EngineMessage.Image
        assertEquals("/data/a.png", image.path)
        assertArrayEquals(png, image.png)
        assertEquals(4 to 3, image.w to image.h)
        assertEquals(9, image.replyTo)
        // Not base64: empty, and the link goes on
        val broken = FrameReader.parse(JSONObject("""{"t":"image","path":"x","png":"not base64!","w":1,"h":1}""")) as EngineMessage.Image
        assertEquals(0, broken.png.size)
    }

    @Test
    fun thePointerAndImageRequestsCarryWhatTheEngineReads() {
        assertEquals(
            mapOf("t" to "pointer", "window" to "box", "type" to "press", "x" to 1.5, "y" to 2.0, "button" to POINTER_LEFT, "buttons" to POINTER_LEFT),
            Requests.pointer("box", PointerType.PRESS, 1.5, 2.0, POINTER_LEFT, POINTER_LEFT, 0, 0).toMap(),
        )
        assertEquals(
            mapOf("t" to "pointer", "window" to "main", "type" to "wheel", "x" to 0.0, "y" to 0.0, "modifiers" to (MODIFIER_SHIFT or MODIFIER_CONTROL), "wheelY" to -120),
            Requests.pointer("main", PointerType.WHEEL, 0.0, 0.0, 0, 0, MODIFIER_SHIFT or MODIFIER_CONTROL, -120).toMap(),
        )
        assertEquals("doubleClick", PointerType.DOUBLE_CLICK.wire)
        assertEquals(mapOf("t" to "getImage", "path" to "a.png", "id" to 3L), Requests.getImage("a.png", null, null, null, 3).toMap())
        assertEquals(
            mapOf("t" to "getImage", "path" to "a.gif", "w" to 16, "h" to 8, "frame" to 2, "id" to 4L),
            Requests.getImage("a.gif", 16, 8, 2, 4).toMap(),
        )
        assertThrows(IllegalArgumentException::class.java) { Requests.getImage("a.png", 16, null, null, 5) }
    }

    @Test
    fun buttonBarsParseWithTheirMenus() {
        val message = FrameReader.parse(
            JSONObject(
                """{"t":"buttonBars","bars":[""" +
                    """{"id":4,"name":"Tools","styleSheet":"QToolBar{}","place":"top","vertical":false,"columns":2,"fillerOffset":1,"buttons":[""" +
                    """{"id":5,"name":"push","icon":"/a.png","styleSheet":"b{}","pushDown":true,"checked":true,"menu":false,"children":[]},""" +
                    """{"id":6,"name":"more","icon":"","styleSheet":"","pushDown":false,"checked":false,"menu":true,"children":[""" +
                    """{"id":7,"name":"one","icon":"","styleSheet":"","pushDown":false,"checked":false,"menu":false,"children":[]}]}]},""" +
                    """{"id":8,"name":"Later","styleSheet":"","place":"bottom","vertical":false,"columns":1,"fillerOffset":0,"buttons":[]},""" +
                    """{"id":9,"name":"Side","styleSheet":"","place":"floating","vertical":true,"columns":1,"fillerOffset":0,"buttons":[]}]}""",
            ),
        ) as EngineMessage.ButtonBars
        val one = BarButton(7, "one", "", "", false, false, false, emptyList())
        assertEquals(
            listOf(
                ButtonBar(
                    4,
                    "Tools",
                    "QToolBar{}",
                    BarPlace.TOP,
                    false,
                    2,
                    1,
                    listOf(BarButton(5, "push", "/a.png", "b{}", true, true, false, emptyList()), BarButton(6, "more", "", "", false, false, true, listOf(one))),
                ),
                // The bar in a place this app does not know is left out
                ButtonBar(9, "Side", "", BarPlace.FLOATING, true, 1, 0, emptyList()),
            ),
            message.bars,
        )
        assertEquals(EngineMessage.ButtonBars(emptyList()), FrameReader.parse(JSONObject("""{"t":"buttonBars","bars":[]}""")))
    }

    @Test
    fun commandsParse() {
        val message = FrameReader.parse(
            JSONObject(
                """{"t":"commands","commands":[{"id":3,"package":"voices","name":"Speech","icon":"s.png","tooltip":"Read aloud",""" +
                    """"menuPath":"Tools/Voices","shortcut":"Ctrl+Shift+S","onMenu":true,"onToolbar":false,"enabled":false,""" +
                    """"checkable":true,"checked":true,"pinned":true,"pulse":true}]}""",
            ),
        ) as EngineMessage.Commands
        assertEquals(
            listOf(AddonCommand(3, "voices", "Speech", "s.png", "Read aloud", "Tools/Voices", "Ctrl+Shift+S", true, false, false, true, true, true, true)),
            message.commands,
        )
    }

    @Test
    fun theButtonAndCommandRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "pressButton", "button" to 5), Requests.pressButton(5).toMap())
        assertEquals(mapOf("t" to "activateCommand", "command" to 3), Requests.activateCommand(3).toMap())
    }

    @Test
    fun aMapFrameDecodesItsPng() {
        val png = byteArrayOf(-119, 80, 78, 71)
        val map = FrameReader.parse(
            JSONObject().put("t", "map").put("png", Base64.getEncoder().encodeToString(png)).put("w", 400).put("h", 300).put("viewOnly", false),
        ) as EngineMessage.Map
        assertArrayEquals(png, map.png)
        assertEquals(400 to 300, map.w to map.h)
        assertEquals(false, map.viewOnly)
        val broken = FrameReader.parse(JSONObject("""{"t":"map","png":"not base64!","w":1,"h":1}""")) as EngineMessage.Map
        assertEquals(0, broken.png.size)
        assertTrue("viewing is the default", broken.viewOnly)
    }

    @Test
    fun theMapRequestsCarryWhatTheEngineReads() {
        assertEquals(
            mapOf("t" to "mapPointer", "type" to "press", "x" to 1.5, "y" to 2.0, "button" to POINTER_LEFT),
            Requests.mapPointer(MapPointerType.PRESS, 1.5, 2.0, POINTER_LEFT, 0, 0).toMap(),
        )
        assertEquals(
            mapOf("t" to "mapPointer", "type" to "wheel", "x" to 0.0, "y" to 0.0, "modifiers" to MODIFIER_CONTROL, "wheelY" to 120),
            Requests.mapPointer(MapPointerType.WHEEL, 0.0, 0.0, 0, MODIFIER_CONTROL, 120).toMap(),
        )
        assertEquals("doubleClick", MapPointerType.DOUBLE_CLICK.wire)
        assertEquals(mapOf("t" to "setMapViewOnly", "viewOnly" to false), Requests.setMapViewOnly(false).toMap())
    }

    @Test
    fun theAppsMapAndTheRoomsDecode() {
        val png = byteArrayOf(-119, 80, 78, 71)
        val map = FrameReader.parse(
            JSONObject().put("t", "appMap").put("png", Base64.getEncoder().encodeToString(png)).put("w", 360).put("h", 640).put("viewOnly", false),
        ) as EngineMessage.AppMap
        assertArrayEquals(png, map.png)
        assertEquals(360 to 640, map.w to map.h)
        assertEquals(false, map.viewOnly)
        val nothing = FrameReader.parse(JSONObject("""{"t":"appMap","png":"","w":0,"h":0,"viewOnly":true}""")) as EngineMessage.AppMap
        assertEquals(0 to 0, nothing.w to nothing.h)
        assertEquals(0, nothing.png.size)
        val rooms = FrameReader.parse(
            JSONObject(
                """{"t":"rooms","text":"hall","rooms":[{"id":12,"name":"Great Hall","area":"Castle"},"junk",{"id":3,"name":"hall","area":""}],"more":true,"re":4}""",
            ),
        ) as EngineMessage.Rooms
        assertEquals("hall", rooms.text)
        assertEquals(listOf(RoomMatch(12, "Great Hall", "Castle"), RoomMatch(3, "hall", "")), rooms.rooms)
        assertTrue(rooms.more)
        assertEquals(4, rooms.replyTo)
        val none = FrameReader.parse(JSONObject("""{"t":"rooms","text":"x"}""")) as EngineMessage.Rooms
        assertEquals(emptyList<RoomMatch>(), none.rooms)
        assertEquals(false, none.more)
        val ranked = FrameReader.parse(
            JSONObject(
                """{"t":"rooms","text":"pond","rooms":[{"id":5,"name":"Pond","area":"Garden","areaId":2,"match":"exact","steps":2},""" +
                    """{"id":9,"name":"Pondside","area":"Garden","areaId":2,"match":"prefix","steps":-1},{"id":1,"name":"x","area":"","match":"soundex"}]}""",
            ),
        ) as EngineMessage.Rooms
        assertEquals(
            listOf(
                RoomMatch(5, "Pond", "Garden", 2, RoomMatchKind.EXACT, 2),
                RoomMatch(9, "Pondside", "Garden", 2, RoomMatchKind.PREFIX, -1),
                // A match this client does not know is a match within the name; no steps, no way there
                RoomMatch(1, "x", "", 0, RoomMatchKind.CONTAINS, -1),
            ),
            ranked.rooms,
        )
        assertEquals(RoomMatchKind.ID, RoomMatchKind.fromWire("id"))
    }

    @Test
    fun aRoomAndTheAreasDecode() {
        val room = FrameReader.parse(
            JSONObject(
                """{"t":"room","id":2,"name":"Great Hall","areaId":1,"area":"Keep","x":1,"y":-2,"z":0,"steps":1,""" +
                    """"exits":[{"direction":"n","to":3,"toName":"Hallway","locked":false},"junk",""" +
                    """{"direction":"climb rope","to":6,"toName":"","locked":true}],"re":8}""",
            ),
        ) as EngineMessage.Room
        assertEquals(
            RoomInfo(2, "Great Hall", 1, "Keep", 1, -2, 0, 1, listOf(RoomExit("n", 3, "Hallway", false), RoomExit("climb rope", 6, "", true))),
            room.room,
        )
        assertEquals(8, room.replyTo)
        val bare = FrameReader.parse(JSONObject("""{"t":"room","id":4}""")) as EngineMessage.Room
        assertEquals(-1, bare.room.steps)
        assertEquals(emptyList<RoomExit>(), bare.room.exits)
        val areas = FrameReader.parse(JSONObject("""{"t":"areas","areas":[{"id":2,"name":"Garden"},"junk",{"id":1,"name":"Keep"}],"re":9}""")) as EngineMessage.Areas
        assertEquals(listOf(MapArea(2, "Garden"), MapArea(1, "Keep")), areas.areas)
        assertEquals(9, areas.replyTo)
        assertEquals(emptyList<MapArea>(), (FrameReader.parse(JSONObject("""{"t":"areas"}""")) as EngineMessage.Areas).areas)
    }

    @Test
    fun whatTheMapsEditingSetsDecodes() {
        val room = FrameReader.parse(
            JSONObject("""{"t":"room","id":2,"symbol":"H","env":200,"color":"#0a141e","weight":3,"locked":true,"re":4}"""),
        ) as EngineMessage.Room
        assertEquals(listOf("H", 200, 0xFF0A141E.toInt(), 3, true), with(room.room) { listOf(symbol, env, color, weight, locked) })
        val bare = (FrameReader.parse(JSONObject("""{"t":"room","id":2,"color":"red"}""")) as EngineMessage.Room).room
        assertEquals(listOf("", -1, null, 1, false), listOf(bare.symbol, bare.env, bare.color, bare.weight, bare.locked))
        val envs = FrameReader.parse(
            JSONObject("""{"t":"envs","envs":[{"env":257,"color":"#ff0000"},"junk",{"env":3,"color":"#12345"},{"env":200,"color":"#0A141E"}],"re":5}"""),
        ) as EngineMessage.Envs
        assertEquals(listOf(MapEnv(257, 0xFFFF0000.toInt()), MapEnv(200, 0xFF0A141E.toInt())), envs.envs)
        assertEquals(5, envs.replyTo)
    }

    @Test
    fun theEditRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "editRoom", "room" to 2, "id" to 7L, "name" to "Hall", "locked" to false), Requests.editRoom(2, RoomEdit(name = "Hall", locked = false), 7).toMap())
        assertEquals(
            mapOf("t" to "editRoom", "room" to 2, "id" to 7L, "symbol" to "H", "env" to 200, "weight" to 3, "x" to 1, "y" to -2, "z" to 0),
            Requests.editRoom(2, RoomEdit(symbol = "H", env = 200, weight = 3, place = Triple(1, -2, 0)), 7).toMap(),
        )
        assertEquals(
            mapOf("t" to "setRoomExit", "room" to 2, "direction" to "ne", "to" to 0, "bothWays" to true, "id" to 8L),
            Requests.setRoomExit(2, "ne", 0, true, 8).toMap(),
        )
        assertEquals(mapOf("t" to "lockRoomExit", "room" to 2, "direction" to "up", "locked" to true, "id" to 9L), Requests.lockRoomExit(2, "up", true, 9).toMap())
        assertEquals(mapOf("t" to "addRoom", "room" to 2, "direction" to "s", "id" to 10L), Requests.addRoom(2, "s", 10).toMap())
        assertEquals(mapOf("t" to "deleteRoom", "room" to 2), Requests.deleteRoom(2).toMap())
        assertEquals(mapOf("t" to "setPlayerRoom", "room" to 2), Requests.setPlayerRoom(2).toMap())
        assertEquals(mapOf("t" to "renameArea", "area" to 1, "name" to "Castle"), Requests.renameArea(1, "Castle").toMap())
        assertEquals(mapOf("t" to "mapEnvs", "id" to 11L), Requests.mapEnvs(11).toMap())
    }

    @Test
    fun aLuaCheckDecodes() {
        fun check(json: String) = FrameReader.parse(JSONObject(json)) as EngineMessage.LuaCheck
        assertEquals(EngineMessage.LuaCheck(null, 7), check("""{"t":"luaCheck","ok":true,"re":7}"""))
        assertEquals(
            EngineMessage.LuaCheck(LuaProblem(6, "')' expected (to close '(' at line 5) near 'end'"), 8),
            check("""{"t":"luaCheck","ok":false,"line":6,"message":"')' expected (to close '(' at line 5) near 'end'","re":8}"""),
        )
        assertEquals("no line named", LuaProblem(0, "not enough memory"), check("""{"t":"luaCheck","ok":false,"message":"not enough memory"}""").problem)
    }

    @Test
    fun theErrorConsoleDecodes() {
        val message = FrameReader.parse(
            JSONObject(
                """{"t":"errorConsole","full":true,"entries":[""" +
                    """{"n":1,"at":1700000000000,"debug":false,"object":"Bad trigger","function":"Trigger3","event":"",""" +
                    """"message":"[string \"Trigger: Bad trigger\"]:2: attempt to index local 'mob' (a nil value)","kind":"trigger","item":3,"line":2},""" +
                    """{"n":2,"at":1700000000001,"debug":true,"object":"","function":"","event":"","message":"just saying","kind":"","item":0,"line":0},""" +
                    """{"n":3,"at":1700000000002,"debug":false,"object":"x","function":"Gizmo4","event":"","message":"m","kind":"gizmo","item":4,"line":1},""" +
                    """{"n":4,"at":1700000000003,"debug":false,"object":"","function":"","event":"","message":"m","kind":"trigger","item":0,"line":0}]}""",
            ),
        ) as EngineMessage.ErrorConsole
        assertTrue(message.full)
        assertEquals(
            ErrorConsoleEntry(
                1, 1700000000000, false, "Bad trigger", "Trigger3", "",
                "[string \"Trigger: Bad trigger\"]:2: attempt to index local 'mob' (a nil value)", ScriptItemKind.TRIGGER, 3, 2,
            ),
            message.entries[0],
        )
        assertEquals(ErrorConsoleEntry(2, 1700000000001, true, "", "", "", "just saying", null, 0, 0), message.entries[1])
        assertEquals("an item of a kind this client does not know is none", Pair(null, 0), message.entries[2].let { it.kind to it.item })
        assertEquals("and so is item 0, whatever the kind", Pair(null, 0), message.entries[3].let { it.kind to it.item })
        val added = FrameReader.parse(JSONObject("""{"t":"errorConsole","full":false,"entries":[]}""")) as EngineMessage.ErrorConsole
        assertEquals(EngineMessage.ErrorConsole(emptyList(), false), added)
        assertEquals("clearErrorConsole", Requests.clearErrorConsole().getString("t"))
    }

    @Test
    fun theKeyBindingsAndAKeyPressDecode() {
        assertEquals(
            EngineMessage.KeyBindings(listOf(KeyBinding(0x38, KeyModifier.KEYPAD.bit), KeyBinding(0x01000030, 0))),
            FrameReader.parse(JSONObject("""{"t":"keyBindings","keys":[{"key":56,"modifiers":536870912},{"key":16777264,"modifiers":0}]}""")),
        )
        assertEquals("none with no profile", EngineMessage.KeyBindings(emptyList()), FrameReader.parse(JSONObject("""{"t":"keyBindings","keys":[]}""")))
        fun pressed(json: String) = FrameReader.parse(JSONObject(json)) as EngineMessage.KeyPressed
        assertEquals(EngineMessage.KeyPressed(KeyPressResult.BINDING_RAN, 4), pressed("""{"t":"keyPressed","result":"bindingRan","re":4}"""))
        assertEquals(KeyPressResult.COMMAND_RAN, pressed("""{"t":"keyPressed","result":"commandRan"}""").result)
        assertEquals(KeyPressResult.KEY_KEPT, pressed("""{"t":"keyPressed","result":"keyKept"}""").result)
        assertEquals("one this client does not know", KeyPressResult.NO_BINDING, pressed("""{"t":"keyPressed","result":"later"}""").result)
    }

    @Test
    fun aKeyPressCarriesItsTextOnlyWhereKnown() {
        assertEquals(
            mapOf("t" to "pressKey", "key" to 0x38, "modifiers" to KeyModifier.KEYPAD.bit, "text" to "8", "id" to 5L),
            Requests.pressKey(0x38, KeyModifier.KEYPAD.bit, "8", 5).toMap(),
        )
        assertEquals(mapOf("t" to "pressKey", "key" to 0x01000030, "modifiers" to 0, "id" to 6L), Requests.pressKey(0x01000030, 0, null, 6).toMap())
    }

    @Test
    fun aLuaCheckCarriesTheCodeAsItIs() {
        val request = Requests.checkLua("if x then\n  send(\"hi\")\nend", 9)
        assertEquals("checkLua", request.getString("t"))
        assertEquals("if x then\n  send(\"hi\")\nend", request.getString("code"))
        assertEquals(9L, request.getLong("id"))
    }

    @Test
    fun aScriptSearchDecodes() {
        val message = FrameReader.parse(
            JSONObject(
                """{"t":"scriptSearch","text":"hp","caseSensitive":false,"wholeWord":true,"more":true,"re":12,"matches":[""" +
                    """{"kind":"trigger","item":3,"name":"Low hp","field":"name","index":0,"text":"Low hp","start":4},""" +
                    """{"kind":"button","item":9,"name":"Heal","field":"commandUp","index":0,"text":"stop hp","start":5},""" +
                    """{"kind":"script","item":2,"name":"Vitals","field":"lua","index":11,"text":"\u2026 hp = gmcp.Char.Vitals.hp","start":2},""" +
                    """{"kind":"gizmo","item":4,"name":"x","field":"name","index":0,"text":"hp","start":0},""" +
                    """{"kind":"alias","item":5,"name":"x","field":"comment","index":0,"text":"hp","start":0}]}""",
            ),
        ) as EngineMessage.ScriptSearch
        assertEquals("hp", message.text)
        assertFalse(message.caseSensitive)
        assertTrue(message.wholeWord)
        assertTrue(message.more)
        assertEquals(12, message.replyTo)
        assertEquals(
            listOf(
                ScriptSearchMatch(ScriptItemKind.TRIGGER, 3, "Low hp", ScriptSearchField.NAME, 0, "Low hp", 4),
                ScriptSearchMatch(ScriptItemKind.BUTTON, 9, "Heal", ScriptSearchField.COMMAND_UP, 0, "stop hp", 5),
                ScriptSearchMatch(ScriptItemKind.SCRIPT, 2, "Vitals", ScriptSearchField.LUA, 11, "\u2026 hp = gmcp.Char.Vitals.hp", 2),
            ),
            message.matches,
        )
        assertEquals(
            mapOf("t" to "searchScriptItems", "text" to "Hp ", "caseSensitive" to true, "wholeWord" to false, "id" to 13L),
            Requests.searchScriptItems("Hp ", caseSensitive = true, wholeWord = false, id = 13).toMap(),
        )
    }

    @Test
    fun variablesDecode() {
        val message = FrameReader.parse(
            JSONObject(
                """{"t":"variables","path":[{"name":"gmcp","key":"string"},{"name":"1","key":"number"}],"showHidden":true,""" +
                    """"from":500,"total":502,"hiddenLeftOut":3,"re":7,"entries":[""" +
                    """{"name":"hp","key":"string","type":"number","value":"12.5","hidden":false},""" +
                    """{"name":"1","key":"number","type":"table","hidden":true,"members":2,"indexed":true},""" +
                    """{"name":"note","key":"string","type":"string","value":"long","cut":true},""" +
                    """{"name":"x","key":"gizmo","type":"coroutine"},"junk"]}""",
            ),
        ) as EngineMessage.Variables
        assertEquals(listOf(VariableKey("gmcp", VariableType.STRING), VariableKey("1", VariableType.NUMBER)), message.path)
        assertTrue(message.showHidden)
        assertEquals(500, message.from)
        assertEquals(502, message.total)
        assertEquals(3, message.hiddenLeftOut)
        assertEquals(7, message.replyTo)
        assertEquals(
            listOf(
                LuaVariable(VariableKey("hp", VariableType.STRING), VariableType.NUMBER, "12.5"),
                LuaVariable(VariableKey("1", VariableType.NUMBER), VariableType.TABLE, hidden = true, members = 2, indexed = true),
                LuaVariable(VariableKey("note", VariableType.STRING), VariableType.STRING, "long", cut = true),
                // Kept, so that the next page starts where the engine thinks it does
                LuaVariable(VariableKey("x", VariableType.OTHER), VariableType.OTHER),
            ),
            message.entries,
        )
        assertEquals(
            mapOf(
                "t" to "variables",
                "path" to listOf(mapOf("name" to "a.b", "key" to "string"), mapOf("name" to "2", "key" to "number")),
                "showHidden" to false,
                "from" to 0,
                "id" to 8L,
            ),
            Requests.variables(listOf(VariableKey("a.b", VariableType.STRING), VariableKey("2", VariableType.NUMBER)), showHidden = false, from = 0, id = 8).toMap(),
        )
    }

    @Test
    fun packagesDecode() {
        val list = FrameReader.parse(
            JSONObject(
                """{"t":"packages","re":3,"packages":[""" +
                    """{"name":"Pack","title":"A pack","author":"Mudlet","version":"1.2","description":"Kept at /p","icon":"/p/.mudlet/Icon/i.png"},"junk",""" +
                    """{"name":"Plain"}]}""",
            ),
        ) as EngineMessage.Packages
        assertEquals(
            listOf(
                InstalledPackage("Pack", "A pack", "Mudlet", "1.2", "Kept at /p", "/p/.mudlet/Icon/i.png"),
                InstalledPackage("Plain", "", "", "", "", ""),
            ),
            list.packages,
        )
        assertEquals(3, list.replyTo)
        assertEquals(EngineMessage.PackagesChanged, FrameReader.parse(JSONObject("""{"t":"packagesChanged"}""")))
    }

    @Test
    fun whichPackagesMadeAWindowOrALookAndWhetherTheyFitAPhoneDecode() {
        val windows = FrameReader.parse(
            JSONObject(
                """{"t":"windows","windows":[""" +
                    """{"name":"hp","kind":"label","parent":"","x":0,"y":0,"w":9,"h":9,"visible":true,"shown":true,"stack":0,"inDock":false,""" +
                    """"packages":["GUI","Lib"],"mobile":false},""" +
                    """{"name":"own","kind":"label","parent":"","x":0,"y":0,"w":9,"h":9,"visible":true,"shown":true,"stack":1,"inDock":false}]}""",
            ),
        ) as EngineMessage.Windows
        assertEquals(listOf("GUI", "Lib"), windows.windows[0].packages)
        assertFalse(windows.windows[0].mobile)
        // The profile's own, and any window from an engine before version 52, is drawn
        assertEquals(emptyList<String>(), windows.windows[1].packages)
        assertTrue(windows.windows[1].mobile)

        val area = FrameReader.parse(
            JSONObject(
                """{"t":"mainArea","w":800,"h":600,"columns":90,"rows":30,"textX":0,"textY":40,"textW":800,"textH":560,"looks":[""" +
                    """{"look":"borderTop","packages":["GUI"],"mobile":false},{"look":"hologram","packages":["GUI"],"mobile":false},""" +
                    """{"look":"profileStyleSheet","packages":["Theme"],"mobile":true}]}""",
            ),
        ) as EngineMessage.MainArea
        // A look this app does not know is left out
        assertEquals(
            listOf(LookSetters(ProfileLook.BORDER_TOP, listOf("GUI"), false), LookSetters(ProfileLook.PROFILE_STYLE_SHEET, listOf("Theme"), true)),
            area.looks,
        )
        assertEquals(emptyList<LookSetters>(), (FrameReader.parse(JSONObject("""{"t":"mainArea","w":800,"h":600}""")) as EngineMessage.MainArea).looks)

        val packages = FrameReader.parse(
            JSONObject("""{"t":"packages","packages":[{"name":"GUI","mobile":true},{"name":"Old"}]}"""),
        ) as EngineMessage.Packages
        assertEquals(listOf(true, false), packages.packages.map { it.mobile })
    }

    @Test
    fun anInstallAnswerDecodesEachResult() {
        fun result(wire: String) = (FrameReader.parse(JSONObject("""{"t":"packageInstalled","path":"/c/p.zip","result":"$wire","error":"why"}""")) as EngineMessage.PackageInstalled)
        assertEquals(EngineMessage.PackageInstalled("/c/p.zip", PackageInstallResult.INSTALLED_WITH_ERRORS, "why"), result("installedWithErrors"))
        assertEquals(PackageInstallResult.INSTALLED, result("installed").result)
        assertEquals(PackageInstallResult.ALREADY_INSTALLED, result("alreadyInstalled").result)
        assertEquals(PackageInstallResult.FAILED, result("failed").result)
        assertEquals("an answer from a newer engine is not taken for success", PackageInstallResult.FAILED, result("deferred").result)
    }

    @Test
    fun thePackageRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "packages", "id" to 4L), Requests.packages(4).toMap())
        assertEquals(mapOf("t" to "installPackage", "path" to "/c/p.mpackage"), Requests.installPackage("/c/p.mpackage").toMap())
        assertEquals(mapOf("t" to "uninstallPackage", "name" to "Pack", "id" to 5L), Requests.uninstallPackage("Pack", 5).toMap())
    }

    @Test
    fun scriptItemsDecode() {
        val list = FrameReader.parse(
            JSONObject(
                """{"t":"scriptItems","kind":"trigger","re":4,"items":[""" +
                    """{"id":1,"parent":0,"name":"Combat","folder":true,"enabled":true,"active":true,"package":"shared_combat","error":"","pinned":true},"junk",""" +
                    """{"id":3,"parent":1,"name":"Hit","folder":false,"enabled":false,"active":false,"package":"","error":"bad pattern",""" +
                    """"summary":"^You hit\nYou miss"}]}""",
            ),
        ) as EngineMessage.ScriptItems
        assertEquals(
            listOf(
                ScriptItemNode(1, 0, "Combat", folder = true, enabled = true, active = true, packageName = "shared_combat", error = "", summary = "", pinned = true),
                ScriptItemNode(3, 1, "Hit", folder = false, enabled = false, active = false, packageName = "", error = "bad pattern", summary = "^You hit\nYou miss"),
            ),
            list.items,
        )
        assertEquals(4, list.replyTo)
    }

    @Test
    fun anItemOfEachKindDecodes() {
        fun item(json: String) = (FrameReader.parse(JSONObject(json)) as EngineMessage.ScriptItemFields).item
        val node = """"id":3,"parent":1,"name":"Hit","folder":false,"enabled":true,"active":true,"package":"","error":"","summary":"hit","script":"send('kick')""""
        assertEquals(
            ScriptItem(
                ScriptItemNode(3, 1, "Hit", folder = false, enabled = true, active = true, packageName = "", error = "", summary = "hit"),
                "send('kick')",
                ScriptItemDetails.Trigger(
                    patterns = listOf(TriggerPattern("^You hit (\\w+)$", TriggerPatternType.REGEX), TriggerPattern("1", TriggerPatternType.SPACER), TriggerPattern("x", TriggerPatternType.SUBSTRING)),
                    command = "",
                    lineDelta = 2,
                    matchAll = true,
                    filter = false,
                    fireLength = 0,
                    sound = false,
                    soundFile = "",
                    highlight = true,
                    highlightFg = 0xFFFF0000.toInt(),
                    highlightBg = null,
                ),
            ),
            item(
                """{"t":"scriptItem","kind":"trigger","fields":{$node,"patterns":[{"text":"^You hit (\\w+)$","type":"regex"},{"text":"1","type":"spacer"},""" +
                    """{"text":"x","type":"later"}],"command":"","lineDelta":2,"matchAll":true,"filter":false,"fireLength":0,"sound":false,"soundFile":"",""" +
                    """"highlight":true,"highlightFg":"#ff0000","highlightBg":""}}""",
            ),
        )
        assertEquals(
            ScriptItemDetails.Alias("^k (\\w+)$", "kick %1"),
            item("""{"t":"scriptItem","kind":"alias","fields":{$node,"pattern":"^k (\\w+)$","command":"kick %1"}}""")?.details,
        )
        assertEquals(
            ScriptItemDetails.Script(listOf("sysLoadEvent", "gmcp.Char")),
            item("""{"t":"scriptItem","kind":"script","fields":{$node,"eventHandlers":["sysLoadEvent","gmcp.Char"]}}""")?.details,
        )
        assertEquals(
            ScriptItemDetails.Timer("look", 90_500, offset = true),
            item("""{"t":"scriptItem","kind":"timer","fields":{$node,"command":"look","time":90500,"offset":true}}""")?.details,
        )
        assertEquals(
            ScriptItemDetails.Key("north", 0x38, KeyModifier.KEYPAD.bit or KeyModifier.CONTROL.bit, "control + keypad + 8"),
            item("""{"t":"scriptItem","kind":"key","fields":{$node,"command":"north","key":56,"modifiers":603979776,"keyName":"control + keypad + 8"}}""")?.details,
        )
        assertEquals(
            ScriptItemDetails.Button("wield sword", "remove sword", pushDown = true, location = BarPlace.RIGHT, vertical = true, columns = 2, css = "QToolButton{}"),
            item(
                """{"t":"scriptItem","kind":"button","fields":{$node,"commandDown":"wield sword","commandUp":"remove sword","pushDown":true,""" +
                    """"location":"right","orientation":"vertical","columns":2,"css":"QToolButton{}"}}""",
            )?.details,
        )
        // A place or a direction this client does not know reads as the desktop's first: a bar across the top
        assertEquals(
            ScriptItemDetails.Button("", "", pushDown = false, location = BarPlace.TOP, vertical = false, columns = 1, css = ""),
            item("""{"t":"scriptItem","kind":"button","fields":{$node,"location":"bottom","orientation":"diagonal"}}""")?.details,
        )
        assertNull(item("""{"t":"scriptItem","kind":"gauge","fields":{$node}}"""))
    }

    @Test
    fun theScriptItemRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "scriptItems", "kind" to "alias", "id" to 1L), Requests.scriptItems(ScriptItemKind.ALIAS, 1).toMap())
        assertEquals(mapOf("t" to "scriptItem", "kind" to "script", "item" to 4, "id" to 2L), Requests.scriptItem(ScriptItemKind.SCRIPT, 4, 2).toMap())
        assertEquals(
            mapOf("t" to "addScriptItem", "kind" to "trigger", "parent" to 0, "position" to 2, "folder" to true, "name" to "Combat", "id" to 3L),
            Requests.addScriptItem(ScriptItemKind.TRIGGER, 0, 2, true, "Combat", 3).toMap(),
        )
        assertEquals(
            mapOf("t" to "enableScriptItem", "kind" to "trigger", "item" to 4, "enabled" to false, "id" to 5L),
            Requests.enableScriptItem(ScriptItemKind.TRIGGER, 4, false, 5).toMap(),
        )
        assertEquals(
            mapOf("t" to "moveScriptItem", "kind" to "alias", "item" to 4, "parent" to 1, "position" to 0),
            Requests.moveScriptItem(ScriptItemKind.ALIAS, 4, 1, 0).toMap(),
        )
        assertEquals(mapOf("t" to "deleteScriptItem", "kind" to "script", "item" to 4), Requests.deleteScriptItem(ScriptItemKind.SCRIPT, 4).toMap())
    }

    @Test
    fun anEditCarriesEveryFieldOfItsKind() {
        val node = ScriptItemNode(4, 1, "Hit", folder = false, enabled = true, active = false, packageName = "", error = "", summary = "")
        val trigger = ScriptItemDetails.Trigger(
            patterns = listOf(TriggerPattern("You hit", TriggerPatternType.START_OF_LINE)),
            command = "cheer",
            lineDelta = -1,
            matchAll = false,
            filter = true,
            fireLength = 3,
            sound = true,
            soundFile = "hit.wav",
            highlight = true,
            highlightFg = 0xFF00FF7F.toInt(),
            highlightBg = null,
        )
        assertEquals(
            mapOf(
                "t" to "editScriptItem",
                "kind" to "trigger",
                "item" to 4,
                "id" to 6L,
                "fields" to mapOf(
                    "name" to "Hit", "script" to "", "patterns" to listOf(mapOf("text" to "You hit", "type" to "startOfLine")), "command" to "cheer",
                    "lineDelta" to -1, "matchAll" to false, "filter" to true, "fireLength" to 3, "sound" to true, "soundFile" to "hit.wav",
                    "highlight" to true, "highlightFg" to "#00ff7f", "highlightBg" to "",
                ),
            ),
            Requests.editScriptItem(ScriptItem(node, "", trigger), 6).toMap(),
        )
        assertEquals(
            mapOf("name" to "Hit", "script" to "echo(1)", "pattern" to "^k$", "command" to "kick"),
            (Requests.editScriptItem(ScriptItem(node, "echo(1)", ScriptItemDetails.Alias("^k$", "kick")), 7).toMap()["fields"]),
        )
        assertEquals(
            mapOf("name" to "Hit", "script" to "", "eventHandlers" to listOf("sysLoadEvent")),
            (Requests.editScriptItem(ScriptItem(node, "", ScriptItemDetails.Script(listOf("sysLoadEvent"))), 8).toMap()["fields"]),
        )
        // What the engine alone sets, a timer's offset and a key's name, is not sent back: the engine refuses them
        assertEquals(
            mapOf("t" to "editScriptItem", "kind" to "timer", "item" to 4, "id" to 9L, "fields" to mapOf("name" to "Hit", "script" to "", "command" to "look", "time" to 1500)),
            Requests.editScriptItem(ScriptItem(node, "", ScriptItemDetails.Timer("look", 1500, offset = true)), 9).toMap(),
        )
        assertEquals(
            mapOf("name" to "Hit", "script" to "", "command" to "n", "key" to 0x01000030, "modifiers" to KeyModifier.SHIFT.bit),
            Requests.editScriptItem(ScriptItem(node, "", ScriptItemDetails.Key("n", 0x01000030, KeyModifier.SHIFT.bit, "shift + F1")), 10).toMap()["fields"],
        )
        assertEquals(
            mapOf(
                "name" to "Hit", "script" to "", "commandDown" to "sit", "commandUp" to "stand", "pushDown" to true, "location" to "left",
                "orientation" to "vertical", "columns" to 3, "css" to "",
            ),
            Requests.editScriptItem(
                ScriptItem(node, "", ScriptItemDetails.Button("sit", "stand", pushDown = true, location = BarPlace.LEFT, vertical = true, columns = 3, css = "")),
                11,
            ).toMap()["fields"],
        )
        assertEquals(
            "horizontal",
            (
                Requests.editScriptItem(ScriptItem(node, "", ScriptItemDetails.Button("", "", false, BarPlace.FLOATING, vertical = false, columns = 1, css = "")), 12)
                    .toMap()["fields"] as Map<*, *>
                )["orientation"],
        )
    }

    @Test
    fun theRoomRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "showMapLevel", "map" to "app", "level" to -1), Requests.showMapLevel(MapTarget.APP, -1).toMap())
        assertEquals(mapOf("t" to "showMapArea", "map" to "mapper", "area" to 2), Requests.showMapArea(MapTarget.MAPPER, 2).toMap())
        assertEquals(mapOf("t" to "roomInfo", "room" to 12, "id" to 7L), Requests.roomInfo(12, 7).toMap())
        assertEquals(mapOf("t" to "walkToRoom", "room" to 12), Requests.walkToRoom(12).toMap())
        assertEquals(mapOf("t" to "mapAreas", "id" to 3L), Requests.mapAreas(3).toMap())
    }

    @Test
    fun aMapsViewDecodes() {
        val map = FrameReader.parse(
            JSONObject(
                """{"t":"map","png":"","w":400,"h":300,"viewOnly":true,"view":{"area":2,"areaName":"Castle","level":-1,"zoom":12.5,""" +
                    """"minZoom":3,"maxZoom":30,"following":false,"player":7,"roomSize":24,"moved":5,""" +
                    """"rooms":[{"id":7,"x":200.5,"y":150,"name":"Great Hall"},"junk",{"id":8,"x":-3,"y":12}],"levels":[-1,0,2]}}""",
            ),
        ) as EngineMessage.Map
        assertEquals(
            MapViewInfo(
                2, "Castle", -1, 12.5, 3.0, 30.0, false, 7, 24.0, 5,
                listOf(MapRoomPlace(7, 200.5, 150.0, "Great Hall"), MapRoomPlace(8, -3.0, 12.0, "")),
                listOf(-1, 0, 2),
            ),
            map.view,
        )
        val bare = FrameReader.parse(JSONObject("""{"t":"appMap","png":"","w":0,"h":0,"viewOnly":true}""")) as EngineMessage.AppMap
        assertEquals(null, bare.view)
    }

    @Test
    fun aMapsInfoDecodes() {
        val frame = """"png":"","w":400,"h":300,"viewOnly":true"""
        val info = """{"lines":[{"text":"Great Hall / 7 (Castle)\n","bold":false,"italic":false,"color":"#ffffff"},"junk",""" +
            """{"text":"HP 12","bold":true,"italic":true,"color":"#ff8000"},{"text":"plain"}],"bg":"#969696","bgAlpha":120}"""
        val expected = MapInfo(
            listOf(
                MapInfoLine("Great Hall / 7 (Castle)\n", false, false, 0xFFFFFFFF.toInt()),
                MapInfoLine("HP 12", true, true, 0xFFFF8000.toInt()),
                MapInfoLine("plain", false, false, null),
            ),
            0x78969696,
        )
        assertEquals(expected, (FrameReader.parse(JSONObject("""{"t":"map",$frame,"info":$info}""")) as EngineMessage.Map).info)
        assertEquals(expected, (FrameReader.parse(JSONObject("""{"t":"appMap",$frame,"info":$info}""")) as EngineMessage.AppMap).info)
        // With no box drawn: none sent, none of its lines, and one whose colour is not a colour
        assertEquals(null, (FrameReader.parse(JSONObject("""{"t":"appMap",$frame}""")) as EngineMessage.AppMap).info)
        assertEquals(null, (FrameReader.parse(JSONObject("""{"t":"appMap",$frame,"info":{"lines":[],"bg":"#969696","bgAlpha":120}}""")) as EngineMessage.AppMap).info)
        val unpainted = FrameReader.parse(JSONObject("""{"t":"map",$frame,"info":{"lines":[{"text":"x"}],"bg":"grey","bgAlpha":999}}""")) as EngineMessage.Map
        assertEquals(MapInfo(listOf(MapInfoLine("x", false, false, null)), 0), unpainted.info)
        val opaque = FrameReader.parse(JSONObject("""{"t":"map",$frame,"info":{"lines":[{"text":"x"}],"bg":"#102030","bgAlpha":999}}""")) as EngineMessage.Map
        assertEquals(0xFF102030.toInt(), opaque.info?.background)
    }

    @Test
    fun theMapMovesCarryWhatTheEngineReads() {
        assertEquals(
            mapOf("t" to "moveMap", "map" to "app", "dx" to 1.5, "dy" to -2.0, "zoom" to 1.25, "x" to 10.0, "y" to 20.0, "seq" to 3),
            Requests.moveMap(MapTarget.APP, 1.5, -2.0, 1.25, 10.0, 20.0, 3).toMap(),
        )
        assertEquals(mapOf("t" to "followPlayer", "map" to "mapper"), Requests.followPlayer(MapTarget.MAPPER).toMap())
    }

    @Test
    fun aProfilesSettingsAreRequestedAndReadAsTheEngineHasThem() {
        val keys = listOf("blankLinesBehaviour", "announceIncomingText")
        assertEquals(mapOf("t" to "getSettings", "keys" to keys, "id" to 3L), Requests.getSettings(keys, 3).toMap())
        val values = mapOf("blankLinesBehaviour" to "hide", "announceIncomingText" to false, "mapRoomSize" to 5)
        assertEquals(mapOf("t" to "setSettings", "values" to values, "id" to 4L), Requests.setSettings(values, 4).toMap())
        assertThrows(IllegalArgumentException::class.java) { Requests.getSettings(emptyList(), 5) }
        assertThrows(IllegalArgumentException::class.java) { Requests.setSettings(emptyMap(), 5) }
        assertThrows(IllegalArgumentException::class.java) { Requests.setSettings(mapOf("colours" to listOf(1, 2)), 5) }

        val answer = FrameReader.parse(
            JSONObject(
                """{"t":"settings","values":{"blankLinesBehaviour":"hide","announceIncomingText":false,"mapRoomSize":5,"odd":[1]},
                |"refused":{"noSuchSetting":"'noSuchSetting' isn't a valid configuration option"},"re":4}
                """.trimMargin(),
            ),
        ) as EngineMessage.SettingValues
        // A whole number reads as the Double a fraction would; a value no setting has is left out
        assertEquals(mapOf("blankLinesBehaviour" to "hide", "announceIncomingText" to false, "mapRoomSize" to 5.0), answer.values)
        assertEquals(mapOf("noSuchSetting" to "'noSuchSetting' isn't a valid configuration option"), answer.refused)
        assertEquals(4, answer.replyTo)
        val bare = FrameReader.parse(JSONObject("""{"t":"settings"}""")) as EngineMessage.SettingValues
        assertEquals(EngineMessage.SettingValues(emptyMap(), emptyMap(), null), bare)
    }

    @Test
    fun aProfilesProxyIsRequestedAndReadAsTheEngineHasIt() {
        assertEquals(mapOf("t" to "getProxy", "id" to 3L), Requests.getProxy(3).toMap())
        assertEquals(
            mapOf("t" to "setProxy", "use" to true, "host" to "proxy.example", "port" to 1080, "user" to "hero", "id" to 4L),
            Requests.setProxy(ProxySettings(true, "proxy.example", 1080, "hero"), 4).toMap(),
        )
        val answer = FrameReader.parse(JSONObject("""{"t":"proxy","use":true,"host":"proxy.example","port":1080,"user":"hero","re":4}"""))
        assertEquals(EngineMessage.Proxy(ProxySettings(true, "proxy.example", 1080, "hero"), 4), answer)
        val bare = FrameReader.parse(JSONObject("""{"t":"proxy"}"""))
        assertEquals(EngineMessage.Proxy(ProxySettings(false, "", 0, ""), null), bare)
    }

    @Test
    fun aProxyTypedIntoAFormIsOneTheEngineTakes() {
        assertEquals(ProxySettings(true, "proxy.example", 1080, "hero"), ProxySettings.of(true, " proxy.example ", " 1080 ", " hero "))
        // Kept while not used, as desktop Mudlet's preferences keep it, and none of it needed then
        assertEquals(ProxySettings(false, "proxy.example", 1080, ""), ProxySettings.of(false, "proxy.example", "1080", ""))
        assertEquals(ProxySettings(false, "", 0, ""), ProxySettings.of(false, "", "", ""))
        assertEquals(null, ProxySettings.of(true, "", "1080", ""))
        assertEquals(null, ProxySettings.of(true, "proxy.example", "", ""))
        for (port in listOf("0", "65536", "-1", "10 80", "1080x")) {
            assertEquals("port $port", null, ProxySettings.of(false, "proxy.example", port, ""))
        }
        assertEquals(65535, ProxySettings.portOf("65535"))
        assertEquals(0, ProxySettings.portOf(" "))
    }

    @Test
    fun theMapScaleRequestCarriesWhatTheEngineReads() {
        assertEquals(mapOf("t" to "setMapScale", "scale" to 2.75, "density" to 2.625), Requests.setMapScale(2.75, 2.625).toMap())
    }

    @Test
    fun theAppMapRequestsCarryWhatTheEngineReads() {
        assertEquals(mapOf("t" to "setAppMapSize", "w" to 360, "h" to 640, "scale" to 2.75), Requests.setAppMapSize(360, 640, 2.75).toMap())
        assertEquals(mapOf("t" to "setAppMapSize", "w" to 0, "h" to 0, "scale" to 1.0), Requests.setAppMapSize(0, 0, 1.0).toMap())
        assertEquals(
            mapOf("t" to "appMapPointer", "type" to "doubleClick", "x" to 1.5, "y" to 2.0, "button" to POINTER_LEFT),
            Requests.appMapPointer(MapPointerType.DOUBLE_CLICK, 1.5, 2.0, POINTER_LEFT, 0, 0).toMap(),
        )
        assertEquals(
            mapOf("t" to "appMapPointer", "type" to "wheel", "x" to 0.0, "y" to 0.0, "wheelY" to -120),
            Requests.appMapPointer(MapPointerType.WHEEL, 0.0, 0.0, 0, 0, -120).toMap(),
        )
        assertEquals(mapOf("t" to "findRooms", "text" to "hall", "id" to 7L), Requests.findRooms("hall", 7).toMap())
        assertEquals(mapOf("t" to "showRoom", "map" to "app", "room" to 12), Requests.showRoom(MapTarget.APP, 12).toMap())
        assertEquals(mapOf("t" to "showRoom", "map" to "mapper", "room" to 12), Requests.showRoom(MapTarget.MAPPER, 12).toMap())
    }

    @Test
    fun theMapDownloadDecodesAndAnUnknownStateIsNone() {
        val going = FrameReader.parse(
            JSONObject(
                """{"t":"mapDownload","offered":true,"host":"example.org","state":"downloading","label":"Downloading map file for use in game...","value":5,"maximum":10,"cancelable":true,"error":""}""",
            ),
        ) as EngineMessage.MapDownload
        assertEquals(
            EngineMessage.MapDownload(true, "example.org", MapDownloadState.DOWNLOADING, "Downloading map file for use in game...", 5, 10, true, ""),
            going,
        )
        val failed = FrameReader.parse(
            JSONObject("""{"t":"mapDownload","offered":true,"host":"example.org","state":"failed","error":"Host not found"}"""),
        ) as EngineMessage.MapDownload
        assertEquals(MapDownloadState.FAILED to "Host not found", failed.state to failed.error)
        assertEquals(0 to false, failed.maximum to failed.cancelable)
        val later = FrameReader.parse(JSONObject("""{"t":"mapDownload","offered":false,"state":"verifying"}""")) as EngineMessage.MapDownload
        assertEquals(MapDownloadState.NONE, later.state)
        assertEquals("" to false, later.host to later.offered)
        assertEquals(listOf("none", "downloading", "loaded", "failed", "cancelled"), MapDownloadState.entries.map { it.wire })
    }

    @Test
    fun soundsDecodeAndAMissingFieldIsFalse() {
        val muted = FrameReader.parse(JSONObject("""{"t":"sounds","played":true,"scriptsMuted":false,"gameMuted":true}""")) as EngineMessage.Sounds
        assertEquals(EngineMessage.Sounds(played = true, scriptsMuted = false, gameMuted = true), muted)
        assertEquals(EngineMessage.Sounds(false, false, false), FrameReader.parse(JSONObject("""{"t":"sounds"}""")))
    }

    @Test
    fun theMapDownloadRequestsCarryNothingElse() {
        assertEquals(mapOf("t" to "downloadMap"), Requests.downloadMap().toMap())
        assertEquals(mapOf("t" to "cancelMapDownload"), Requests.cancelMapDownload().toMap())
    }

    @Test
    fun theSecureOfferAndItsAnswer() {
        assertEquals(EngineMessage.SecureOffer(true), FrameReader.parse(JSONObject("""{"t":"secureOffer","offered":true}""")))
        assertEquals(EngineMessage.SecureOffer(false), FrameReader.parse(JSONObject("""{"t":"secureOffer"}""")))
        assertEquals(mapOf("t" to "answerSecureOffer", "accept" to true), Requests.answerSecureOffer(true).toMap())
        assertEquals(mapOf("t" to "answerSecureOffer", "accept" to false), Requests.answerSecureOffer(false).toMap())
    }

    @Test
    fun eachLinesTimeAndTheTimestampButton() {
        val line = FrameReader.parse(JSONObject("""{"t":"line","seq":3,"text":"x","runs":[],"prompt":false,"time":1700000000456,"replay":true}""")) as EngineMessage.Line
        assertEquals(1_700_000_000_456L, line.time)
        assertTrue(line.replay)
        assertEquals(mapOf("t" to "setTimeStamps", "shown" to true), Requests.setTimeStamps(true).toMap())
        assertEquals(mapOf("t" to "setTimeStamps", "shown" to false), Requests.setTimeStamps(false).toMap())
    }

    @Test
    fun theClipboardsReadItsAnswerAndAWrite() {
        assertEquals(EngineMessage.ClipboardRead(7), FrameReader.parse(JSONObject("""{"t":"clipboardRead","id":7}""")))
        assertEquals(mapOf("t" to "answerClipboardRead", "id" to 7L, "text" to "copied"), Requests.answerClipboardRead(7, "copied").toMap())
        assertEquals(EngineMessage.ClipboardWrite("from a script"), FrameReader.parse(JSONObject("""{"t":"clipboardWrite","text":"from a script"}""")))
        assertEquals(EngineMessage.ClipboardWrite(""), FrameReader.parse(JSONObject("""{"t":"clipboardWrite"}""")))
    }

    @Test
    fun aScriptsWebPageAndItsAnswer() {
        assertEquals(
            EngineMessage.OpenUrl(3, "https://example.org/a%20b"),
            FrameReader.parse(JSONObject("""{"t":"openUrl","id":3,"url":"https://example.org/a%20b"}""")),
        )
        assertEquals(mapOf("t" to "answerOpenUrl", "id" to 3L, "opened" to true), Requests.answerOpenUrl(3, true).toMap())
        assertEquals(mapOf("t" to "answerOpenUrl", "id" to 4L, "opened" to false), Requests.answerOpenUrl(4, false).toMap())
    }

    @Test
    fun aScriptsFilePickAndItsAnswer() {
        assertEquals(
            EngineMessage.PickFile(2, "Choose a map", "/data/profiles/Game"),
            FrameReader.parse(JSONObject("""{"t":"pickFile","id":2,"title":"Choose a map","into":"/data/profiles/Game"}""")),
        )
        assertEquals(mapOf("t" to "answerPickFile", "id" to 2L, "path" to "/data/profiles/Game/a.dat"), Requests.answerPickFile(2, "/data/profiles/Game/a.dat").toMap())
        assertEquals(mapOf("t" to "answerPickFile", "id" to 3L, "path" to ""), Requests.answerPickFile(3, "").toMap())
    }

    @Test
    fun theEmergencyStopAndItsState() {
        assertEquals(EngineMessage.ScriptsStopped(true), FrameReader.parse(JSONObject("""{"t":"scriptsStopped","stopped":true}""")))
        assertEquals(EngineMessage.ScriptsStopped(false), FrameReader.parse(JSONObject("""{"t":"scriptsStopped"}""")))
        assertEquals(mapOf("t" to "setScriptsStopped", "stopped" to true), Requests.setScriptsStopped(true).toMap())
        assertEquals(mapOf("t" to "setScriptsStopped", "stopped" to false), Requests.setScriptsStopped(false).toMap())
    }

    @Test
    fun recordingAReplay() {
        assertEquals(EngineMessage.ReplayRecording(true, ""), FrameReader.parse(JSONObject("""{"t":"replayRecording","recording":true,"file":""}""")))
        assertEquals(
            EngineMessage.ReplayRecording(false, "2026-11-18#04-05-06.dat"),
            FrameReader.parse(JSONObject("""{"t":"replayRecording","recording":false,"file":"2026-11-18#04-05-06.dat"}""")),
        )
        assertEquals(EngineMessage.ReplayRecording(false, ""), FrameReader.parse(JSONObject("""{"t":"replayRecording"}""")))
        assertEquals(mapOf("t" to "setReplayRecording", "record" to true), Requests.setReplayRecording(true).toMap())
        assertEquals(mapOf("t" to "setReplayRecording", "record" to false), Requests.setReplayRecording(false).toMap())
    }

    @Test
    fun playingAReplay() {
        assertEquals(EngineMessage.Replay(true, false, 1), FrameReader.parse(JSONObject("""{"t":"replay","playing":true,"paused":false,"speed":1}""")))
        assertEquals(EngineMessage.Replay(true, true, 1024), FrameReader.parse(JSONObject("""{"t":"replay","playing":true,"paused":true,"speed":1024}""")))
        assertEquals(EngineMessage.Replay(false, false, 0), FrameReader.parse(JSONObject("""{"t":"replay"}""")))
        assertEquals(mapOf("t" to "playReplay", "path" to "/data/r.dat"), Requests.playReplay("/data/r.dat").toMap())
        assertEquals(mapOf("t" to "setReplayPaused", "paused" to true), Requests.setReplayPaused(true).toMap())
        assertEquals(mapOf("t" to "stopReplay"), Requests.stopReplay().toMap())
        assertEquals(mapOf("t" to "changeReplaySpeed", "faster" to false), Requests.changeReplaySpeed(false).toMap())
    }

    @Test
    fun aDropOnTheMainConsole() {
        val files = Requests.drop(listOf("/c/dropped/0/pkg.mpackage", "/c/dropped/1/map.dat"), "", 12, 30)
        assertEquals(listOf("/c/dropped/0/pkg.mpackage", "/c/dropped/1/map.dat"), files.getJSONArray("paths").let { a -> List(a.length()) { a.getString(it) } })
        assertEquals(setOf("t", "paths", "x", "y"), files.keySet())
        assertEquals(mapOf("t" to "drop", "text" to "https://mudlet.org", "x" to 0, "y" to 7), Requests.drop(emptyList(), "https://mudlet.org", 0, 7).toMap())
    }

    @Test
    fun aRefusedCertificate() {
        val refused = JSONObject(
            """{"t":"certificateRefused","refused":true,"issuedTo":"localhost","issuer":"Test CA","expires":"2020-01-02T00:00:00Z",
            "serial":"01","expired":true,"selfSigned":false,"others":false,"errors":["The certificate has expired"]}""",
        )
        assertEquals(
            EngineMessage.CertificateRefused(RefusedCertificate("localhost", "Test CA", "2020-01-02T00:00:00Z", "01", true, false, false, listOf("The certificate has expired"))),
            FrameReader.parse(refused),
        )
        assertEquals(EngineMessage.CertificateRefused(null), FrameReader.parse(JSONObject("""{"t":"certificateRefused","refused":false}""")))
    }

    @Test
    fun aMapFileDecodesAndAnUnknownStateEndsIt() {
        val going = FrameReader.parse(
            JSONObject("""{"t":"mapFile","op":"save","state":"running","label":"Exporting JSON map file from Test","value":3,"maximum":7,"cancelable":true,"error":""}"""),
        ) as EngineMessage.MapFile
        assertEquals(
            EngineMessage.MapFile(MapFileOperation.SAVE, MapFileState.RUNNING, "Exporting JSON map file from Test", 3, 7, true, ""),
            going,
        )
        val failed = FrameReader.parse(
            JSONObject("""{"t":"mapFile","op":"load","state":"failed","error":"Could not load map from map.dat."}"""),
        ) as EngineMessage.MapFile
        assertEquals(EngineMessage.MapFile(MapFileOperation.LOAD, MapFileState.FAILED, "", 0, 0, false, "Could not load map from map.dat."), failed)
        val later = FrameReader.parse(JSONObject("""{"t":"mapFile","op":"merge","state":"verifying"}""")) as EngineMessage.MapFile
        assertEquals(MapFileOperation.LOAD to MapFileState.FAILED, later.operation to later.state)
        assertEquals(listOf("running", "done", "failed", "cancelled"), MapFileState.entries.map { it.wire })
        assertEquals(listOf("load", "save"), MapFileOperation.entries.map { it.wire })
    }

    @Test
    fun theMapFileRequestsCarryThePathAlone() {
        assertEquals(mapOf("t" to "loadMapFile", "path" to "/data/map.json"), Requests.loadMapFile("/data/map.json").toMap())
        assertEquals(mapOf("t" to "saveMapFile", "path" to "/data/map.dat"), Requests.saveMapFile("/data/map.dat").toMap())
        assertEquals(mapOf("t" to "cancelMapFile"), Requests.cancelMapFile().toMap())
        assertEquals(mapOf("t" to "deleteMap"), Requests.deleteMap().toMap())
    }

    @Test
    fun aFrameIsOneWriteAndNeverFlushed() {
        val writes = ArrayList<ByteArray>()
        val out = object : OutputStream() {
            override fun write(b: Int) = throw AssertionError("a frame written byte by byte")
            override fun write(b: ByteArray, off: Int, len: Int) {
                writes.add(b.copyOfRange(off, off + len))
            }

            override fun flush() = throw AssertionError("flushed: a LocalSocket's flush() waits for the engine to read")
        }
        val message = Requests.ping(7)
        FrameWriter(out).write(message)
        val payload = message.toString().toByteArray(Charsets.UTF_8)
        assertArrayEquals(byteArrayOf(0, 0, 0, payload.size.toByte()) + payload, writes.single())
    }
}
