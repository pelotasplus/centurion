package pl.pelotasplus.centurion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** [Shell] itself, so what it hands to [ShellChrome]: its buttons over an idle game without data. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class ShellWiringTest {
    internal class Host(
        val w: Int, val h: Int, fontScale: Float, music: MusicPlayer, maker: MusicMaker?, settings: SettingsStore,
        window: Boolean, about: AboutInfo?, session: GameSession? = null,
    ) {
        /** How often the window was asked to change. */
        var toggled = 0
        var live = false
        val s = session ?: TestSessions.session(TestSessions::keypadDs, music).also {
            it.machine.context = InputContext.ChariotRace
            it.liveProvider = { live }
        }
        private val noData = object : DataSource {
            override fun list() = emptyList<String>()
            override fun read(name: String): ByteArray? = null
        }
        val state = ShellState(
            noData, "test-data", LoadResult.Ready(emptyMap()), settings, music = music,
            maker = maker, scope = CoroutineScope(Dispatchers.Unconfined),
        )
        val scene = ImageComposeScene(w, h, Density(1f, fontScale)) {
            MaterialTheme {
                Shell(
                    state, s, PointerIcon.Default, onRestart = {}, onClose = null,
                    onToggleFullScreen = { toggled++; Unit }.takeIf { window }, about = about,
                )
            }
        }
        private var now = 0L
        val held get() = s.machine.ds.u8(0xA2)

        /** The shell's own frame loop runs the game. */
        fun frames(n: Int = 4) = repeat(n) { now += 14; scene.render(now * 1_000_000) }

        fun picture(): ByteArray =
            assertNotNull(scene.render(now * 1_000_000).encodeToData(EncodedImageFormat.PNG)).bytes

        fun nodes(): List<SemanticsNode> {
            fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
            return scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        }

        fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }

        fun buttons(): Map<String, Offset> =
            nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }.associate { text(it) to it.boundsInRoot.center }

        /** What the panels say: the texts that are no button. */
        fun texts(): List<String> =
            nodes().filter { it.config.getOrNull(SemanticsProperties.Role) != Role.Button }.map(::text).filter { it.isNotEmpty() }

        /** The text field has the focus; null without a field. */
        fun fieldFocused(): Boolean? =
            nodes().firstOrNull { SemanticsProperties.EditableText in it.config }?.config?.getOrNull(SemanticsProperties.Focused)

        fun touchButtons() = buttons().keys - setOf("Help", "Debug", "Settings")

        private val fingers = LinkedHashMap<Long, Offset>()

        fun press(id: Long, label: String) = press(id, buttons().getValue(label))

        fun press(id: Long, at: Offset) {
            fingers[id] = at
            send(PointerEventType.Press, lifted = null)
        }

        fun move(id: Long, to: Offset) {
            fingers[id] = to
            send(PointerEventType.Move, lifted = null)
        }

        fun mouse(type: PointerEventType, at: Offset) {
            val down = type == PointerEventType.Press || type == PointerEventType.Move // only drags move here
            scene.sendPointerEvent(
                type, at, timeMillis = now, type = PointerType.Mouse,
                buttons = PointerButtons(isPrimaryPressed = down),
                button = PointerButton.Primary.takeIf { type == PointerEventType.Press || type == PointerEventType.Release },
            )
            frames()
        }

        fun key(key: Key, ctrl: Boolean = false) {
            for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) {
                scene.sendKeyEvent(KeyEvent(key, type, isCtrlPressed = ctrl))
                frames()
            }
        }

        /** One event of a key, as held keys and chords need it. */
        fun keyEvent(key: Key, down: Boolean, codePoint: Int = 0, ctrl: Boolean = false, meta: Boolean = false) {
            val type = if (down) KeyEventType.KeyDown else KeyEventType.KeyUp
            scene.sendKeyEvent(KeyEvent(key, type, codePoint, isCtrlPressed = ctrl, isMetaPressed = meta))
            frames()
        }

        /** The volume slider; null when there is none. */
        fun slider(): SemanticsNode? = nodes().singleOrNull { SemanticsProperties.ProgressBarRangeInfo in it.config }

        /** On the slider's track, where it stands for [volume]. */
        fun sliderAt(volume: Int): Offset = slider()!!.boundsInRoot.let {
            Offset(it.left + SLIDER_END + (it.width - 2 * SLIDER_END) * volume / 100, it.center.y)
        }

        /** Tabs to [node], as a player without a mouse would. */
        fun tabTo(node: () -> SemanticsNode?) {
            repeat(30) {
                if (node()!!.config.getOrNull(SemanticsProperties.Focused) == true) return
                key(Key.Tab)
            }
            fail("not in the focus order")
        }

        fun tap(label: String) { press(9, label); lift(9) }

        /** [eachFrame]: after every frame that follows. */
        fun lift(id: Long, eachFrame: () -> Unit = {}) {
            send(PointerEventType.Release, lifted = id, eachFrame)
            fingers -= id
        }

        private fun send(type: PointerEventType, lifted: Long?, eachFrame: () -> Unit = {}) {
            scene.sendPointerEvent(
                type, fingers.map { (i, p) -> ComposeScenePointer(PointerId(i), p, i != lifted, PointerType.Touch) }, timeMillis = now,
            )
            repeat(4) { frames(1); eachFrame() }
        }
    }

    private fun host(
        w: Int, h: Int, fontScale: Float = 1f, music: MusicPlayer = MusicPlayer.silent(), maker: MusicMaker? = null,
        touchControls: Boolean = true,
        settings: SettingsStore = MemorySettingsStore(Settings(volume = music.volume, touchControls = touchControls)),
        window: Boolean = false, about: AboutInfo? = null, test: Host.() -> Unit,
    ) {
        val host = Host(w, h, fontScale, music, maker, settings, window, about)
        try {
            host.frames()
            assertFalse(host.s.paused, "the scene has the focus")
            host.test()
        } finally {
            host.scene.close()
        }
    }

    private val sizes = listOf(360 to 640, 640 to 360)
    private val all = overlayActions(InputContext.ChariotRace, touch = true, actionStarted = true).toSet()

    @Test
    fun buttonsReachTheGame() {
        for ((w, h) in sizes) host(w, h) {
            live = true
            frames()
            press(1, TURN_LEFT)
            assertEquals(2, held, "${w}x$h: down")
            frames(10)
            assertEquals(2, held, "${w}x$h: held")
            lift(1)
            assertEquals(0, held, "${w}x$h: up")
            s.machine.keyboard.flush()
            press(1, CANCEL)
            lift(1)
            assertEquals(0x1B, s.machine.keyboard.read(), "${w}x$h: Cancel")
        }
    }

    @Test
    fun helpPausesAndLetsGo() {
        for ((w, h) in sizes) host(w, h) {
            live = true
            frames()
            press(1, WHIP)
            assertEquals(8, held)
            press(2, "Help")
            lift(2)
            assertTrue(state.helpOpen)
            assertEquals(setOf(GameSession.Pause.HelpOpen), s.pauses)
            val ticks = s.machine.ticks
            frames(10)
            assertEquals(ticks, s.machine.ticks, "paused")
            press(2, "Help")
            lift(2)
            assertFalse(s.paused)
            frames()
            assertEquals(0, held, "${w}x$h: let go with the finger still down")
            lift(1)
            assertEquals(0, held)
            press(1, WHIP)
            assertEquals(8, held, "${w}x$h: pressed anew")
        }
    }

    @Test
    fun raceButtonsShowFromTheTrackOn() {
        for ((w, h) in sizes) host(w, h) {
            assertEquals(setOf(CANCEL), touchButtons(), "preparation")
            live = true
            frames()
            assertEquals(all, touchButtons(), "track")
            val places = buttons()
            assertEquals(w > h, places.getValue(TURN_LEFT).x == places.getValue(TURN_RIGHT).x, "${w}x$h: columns")
            live = false
            frames()
            assertEquals(places, buttons(), "after the track")
            s.machine.context = InputContext.StrategicMap
            frames()
            assertEquals(setOf(RIGHT_CLICK, MENU), touchButtons(), "the map")
            s.machine.context = InputContext.ChariotRace
            frames()
            assertEquals(setOf(CANCEL), touchButtons(), "the next preparation")
        }
    }

    /** Each of the three opens its own panel, with its own content, and closes it again. */
    @Test
    fun shellButtonsOpenTheirPanels() {
        for ((w, h) in sizes) host(w, h) {
            s.machine.context = InputContext.StrategicMap
            frames()
            fun open() = listOf(state.helpOpen, state.debugOpen, state.settingsOpen)
            assertEquals(emptyList(), texts(), "no panel")
            for ((i, panel) in listOf(
                "Help" to listOf("Keys: Strategic map") + helpBindings(InputContext.StrategicMap).flatMap { listOf(it.keys, it.action) },
                "Debug" to listOf("Debug", NO_DEBUG_POINT, "tick N\ncontext StrategicMap"),
                "Settings" to listOf("Settings", "Game data: test-data", "Touch controls", NO_MUSIC),
            ).withIndex()) {
                val (button, content) = panel
                tap(button)
                assertEquals(List(3) { it == i }, open(), "${w}x$h: $button")
                assertEquals(content, texts().map { it.replace(Regex("^tick \\d+"), "tick N") }, "${w}x$h: $button")
                tap(button)
                assertEquals(List(3) { false }, open(), "${w}x$h: $button again")
                assertEquals(emptyList(), texts(), "${w}x$h: $button closed")
            }
        }
    }

    /** In the race and the arena: in and out by touch, before the action and in it, in every layout. */
    @Test
    fun debugOpensThroughSettings() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) for ((w, h) in sizes + (640 to 300)) for (on in listOf(false, true)) host(w, h) {
            val label = "$context ${w}x$h live $on"
            s.machine.context = context
            live = on
            frames()
            assertFalse("Debug" in buttons(), "$label: no Debug in the row")
            if (on) {
                press(1, touchButtons().first { it != CANCEL })
                assertNotEquals(0, held, label)
            }
            tap("Settings")
            assertEquals(listOf("Settings", "Game data: test-data", "Touch controls", NO_MUSIC), texts(), label)
            assertEquals(setOf(GameSession.Pause.SettingsOpen), s.pauses, label)
            tap("Debug")
            assertEquals(listOf("Debug", NO_DEBUG_POINT, "tick N\ncontext $context"), texts().map { it.replace(Regex("^tick \\d+"), "tick N") }, label)
            assertEquals(setOf(GameSession.Pause.DebugOpen), s.pauses, label)
            tap("Settings")
            tap("Close debug")
            assertEquals(emptyList(), texts(), "$label: closed")
            assertFalse(s.paused, label)
            assertEquals(0, held, "$label: let go with the finger still down")
        }
    }

    /** Beside the touch switch, Debug takes no height of its own. */
    @Test
    fun theVolumeShowsWholeInTheRaceAndTheArena() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) for (on in listOf(true, false)) for (touch in listOf(true, false)) {
            host(640, 360, music = music(), touchControls = touch) {
                val label = "$context live $on touch $touch"
                live = on
                openSettings(context)
                fun whole(node: SemanticsNode, name: String) = assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, "$label: $name")
                whole(slider()!!, "slider")
                whole(nodes().single { text(it) == "Debug" }, "Debug")
                val switch = nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
                assertEquals(switch.boundsInRoot.center.y, buttons().getValue("Debug").y, 1f, "$label: side by side")
                tap("Debug")
                assertTrue(state.debugOpen, label)
            }
        }
    }

    /** Settings is the only way to Debug by touch there: the long help must not push it out of sight. */
    @Test
    fun settingsStandAboveAnOpenHelp() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) for ((w, h) in sizes) host(w, h) {
            s.machine.context = context
            frames()
            tap("Help")
            tap("Settings")
            tap("Debug")
            assertTrue(state.debugOpen, "$context ${w}x$h")
        }
    }

    @Test
    fun f12OpensDebugInTheRaceAndTheArena() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) host(640, 360) {
            s.machine.context = context
            frames()
            for (open in listOf(true, false)) {
                for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(Key.F12, type))
                frames()
                assertEquals(open, state.debugOpen, "$context")
            }
        }
    }

    /** Elsewhere the Settings panel is as it was. */
    @Test
    fun settingsOfferNoDebugElsewhere() = host(640, 360) {
        s.machine.context = InputContext.StrategicMap
        frames()
        val before = buttons().keys
        tap("Settings")
        assertEquals(before, buttons().keys)
    }

    @Test
    fun aPauseByThePlayerShowsItsPanel() {
        for ((w, h) in sizes) host(w, h) {
            s.togglePaused(GameSession.Pause.UserPaused)
            frames()
            assertEquals(listOf("Paused", "Press Pause to continue."), texts(), "${w}x$h")
            s.togglePaused(GameSession.Pause.UserPaused)
            frames()
            assertEquals(emptyList(), texts(), "${w}x$h: on again")
        }
    }

    @Test
    fun touchButtonsFollowTheSetting() {
        for ((w, h) in sizes) host(w, h) {
            live = true
            frames()
            assertEquals(all, touchButtons())
            state.toggleTouchControls()
            frames()
            assertEquals(emptySet(), touchButtons(), "${w}x$h: off")
            state.toggleTouchControls()
            frames()
            assertEquals(all, touchButtons(), "${w}x$h: on again")
        }
    }

    /** "Right click" arms the canvas's own next tap, and only that one. */
    @Test
    fun rightClickArmsTheNextTapOnTheCanvas() {
        for ((w, h) in sizes) host(w, h) {
            s.machine.context = InputContext.StrategicMap
            frames()
            fun clicks(): List<Int> {
                press(1, Offset(w / 2f, h / 2f))
                val seen = mutableListOf<Int>()
                lift(1) { seen += s.machine.mouse.buttons }
                return seen.filter { it != 0 }.distinct()
            }
            assertEquals(listOf(1), clicks(), "${w}x$h: a tap")
            tap(RIGHT_CLICK)
            assertEquals(listOf(2), clicks(), "${w}x$h: armed")
            assertEquals(listOf(1), clicks(), "${w}x$h: once")
        }
    }

    @Test
    fun typeButtonsFocusTheTextField() {
        for ((w, h) in sizes) for ((context, button) in listOf(InputContext.CopyProtection to TYPE_ANSWER, InputContext.SaveDescription to TYPE_DESCRIPTION)) host(w, h) {
            assertEquals(null, fieldFocused(), "${w}x$h: no field in the race")
            s.machine.context = context
            frames()
            assertEquals(false, fieldFocused(), "${w}x$h $context: the field shows")
            tap(button)
            assertEquals(true, fieldFocused(), "${w}x$h $context: $button")
        }
    }

    private fun music(status: MusicStatus = MusicStatus.Ready) = MusicPlayer(status, null, null)

    private fun Host.openSettings(context: InputContext = InputContext.StrategicMap, soundOn: Boolean = true) {
        s.machine.context = context
        s.machine.ds.w8(GameMachine.SOUND_ON_DS, if (soundOn) 0xFF else 0)
        frames()
        key(Key.F2)
        assertEquals(setOf(GameSession.Pause.SettingsOpen), s.pauses)
    }

    /** All that a player can press in the game's place: nothing of it may arrive there. */
    private fun Host.assertGameUntouched(label: String, test: () -> Unit) {
        val before = List(0x10000) { s.machine.ds.u8(it) }
        val ticks = s.machine.ticks
        test()
        assertEquals(ticks, s.machine.ticks, "$label: paused")
        assertEquals(before, List(0x10000) { s.machine.ds.u8(it) }, "$label: DS")
        assertEquals(0, s.machine.keyboard.pending(), "$label: no key waits")
    }

    @Test
    fun settingsShowTheVolume() {
        for (touch in listOf(true, false)) for ((w, h) in sizes) {
            val player = music()
            player.volume = 70
            host(w, h, music = player, touchControls = touch) {
                openSettings()
                val label = "${w}x$h touch $touch"
                assertEquals(listOf("Settings", "Game data: test-data", "Touch controls", "Music volume: 70%"), texts(), label)
                val node = assertNotNull(slider(), label)
                assertEquals(listOf("Music volume"), node.config[SemanticsProperties.ContentDescription])
                assertEquals("70%", node.config[SemanticsProperties.StateDescription])
                assertGameUntouched(label) {
                    press(1, sliderAt(30)); lift(1)
                    assertEquals(30, player.volume, "$label: a tap")
                    for ((volume, y) in listOf(80 to -23.5f, 30 to 23.5f)) {
                        press(1, sliderAt(volume) + Offset(0f, y)); lift(1)
                        assertEquals(volume, player.volume, "$label: 48 dp high, a tap at $y")
                    }
                    press(1, sliderAt(30)); move(1, sliderAt(45)); move(1, sliderAt(72)); lift(1)
                    // The first few dp only start the drag.
                    assertTrue(player.volume in listOf(60, 70), "$label: a drag, in steps of 10: ${player.volume}")
                    mouse(PointerEventType.Press, sliderAt(20)); mouse(PointerEventType.Release, sliderAt(20))
                    mouse(PointerEventType.Exit, Offset(-1f, -1f)) // as a computer reports it before a finger comes
                    assertEquals(20, player.volume, "$label: a click")
                    press(1, sliderAt(0)); lift(1)
                    assertEquals(0, player.volume, "$label: off")
                    assertTrue("Music: off" in texts(), label)
                    assertEquals("0%", slider()!!.config[SemanticsProperties.StateDescription])
                    press(1, sliderAt(100)); lift(1)
                    assertTrue("Music volume: 100%" in texts(), "$label: back from 0")
                }
            }
        }
    }

    @Test
    fun theKeyboardReachesTheVolumeAndTheGameGetsItsKeysBack() {
        for (touch in listOf(true, false)) {
            val player = music()
            host(640, 360, music = player, touchControls = touch) {
                openSettings()
                assertGameUntouched("touch $touch") {
                    tabTo(::slider)
                    key(Key.DirectionLeft); key(Key.DirectionLeft)
                    assertEquals(80, player.volume)
                    key(Key.DirectionRight)
                    assertEquals(90, player.volume)
                    key(Key.MoveHome)
                    assertEquals(0, player.volume)
                }
                key(Key.F2)
                assertFalse(s.paused)
                key(Key.Q)
                assertEquals('q'.code, s.machine.keyboard.read(), "touch $touch: the game's again")
                assertEquals(0, player.volume)
            }
        }
    }

    @Test
    fun volumeAndTouchComeBack() {
        val settings = MemorySettingsStore()
        host(640, 360, music = music(), settings = settings) {
            openSettings()
            press(1, sliderAt(30)); lift(1)
            val switch = nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
            press(1, switch.boundsInRoot.center); lift(1)
            assertTrue(state.touchControls)
        }
        assertEquals(Settings(volume = 30, touchControls = true), settings.current)
        val player = music()
        host(640, 360, music = player, settings = settings) {
            assertEquals(30, player.volume)
            assertTrue(state.touchControls)
            openSettings()
            assertEquals("Music volume: 30%", texts().last())
        }
    }

    @Test
    fun settingsSayWhenTheyCannotBeSaved() {
        val settings = object : SettingsStore {
            override var current = Settings()
            override var problem by mutableStateOf<String?>(null)
            override fun update(change: (Settings) -> Settings) {
                current = change(current)
                problem = "Settings cannot be saved in /x"
            }
        }
        host(640, 360, music = music(), settings = settings) {
            openSettings()
            assertFalse("Settings cannot be saved in /x" in texts())
            press(1, sliderAt(30)); lift(1)
            assertTrue("Settings cannot be saved in /x" in texts(), "${texts()}")
        }
        host(640, 360, settings = settings) {
            openSettings()
            assertTrue("Settings cannot be saved in /x" in texts(), "from the start")
        }
    }

    /** The buttons are laid out anew then, and the panel with them: the shell's keys must live on. */
    @Test
    fun theTouchSwitchByKeyboardKeepsTheKeys() = host(640, 360, music = music()) {
        openSettings()
        tabTo { nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch } }
        key(Key.Spacebar)
        assertFalse(state.touchControls)
        key(Key.F2)
        assertFalse(state.settingsOpen)
    }

    @Test
    fun ctrlSShowsInSettings() {
        for (context in listOf(InputContext.StrategicMap, InputContext.ChariotRace, InputContext.Arena)) {
            ctrlSShowsInSettings(context)
        }
    }

    private fun ctrlSShowsInSettings(context: InputContext) {
        val player = music()
        player.volume = 70
        host(640, 360, music = player) {
            s.machine.context = context
            s.machine.ds.w8(GameMachine.SOUND_ON_DS, 0xFF)
            frames()
            for (line in listOf("Music: off (Ctrl+S turns it on)", "Music volume: 70%")) {
                key(Key.S, ctrl = true)
                key(Key.F2)
                assertEquals(line, texts().last(), "$context")
                assertEquals("70%", slider()!!.config[SemanticsProperties.StateDescription])
                key(Key.S, ctrl = true)
                assertEquals(line, texts().last(), "the paused game does not take it, so the text stays true")
                key(Key.F2)
            }
        }
    }

    /** The volume for later: it changes nothing about the switch. */
    @Test
    fun theVolumeCanChangeWhileCtrlSIsOff() {
        val player = music()
        host(640, 360, music = player) {
            openSettings(soundOn = false)
            assertGameUntouched("muted") { press(1, sliderAt(50)); lift(1) }
            assertEquals(50, player.volume)
            assertTrue(player.muted)
            assertEquals("Music: off (Ctrl+S turns it on)", texts().last())
        }
    }

    /** The game switches the sound on only after the question: until then nobody pressed Ctrl+S. */
    @Test
    fun theQuestionDoesNotBlameCtrlS() {
        for ((context, text) in listOf(
            InputContext.CopyProtection to "Music volume: 100%",
            InputContext.Attract to "Music: off (Ctrl+S turns it on)",
        )) host(640, 360, music = music(), touchControls = false) {
            openSettings(context, soundOn = false)
            assertEquals(text, texts().last(), "$context")
        }
    }

    @Test
    fun settingsOfferToMakeTheMusic() {
        for ((status, text, button) in listOf(
            Triple(MusicStatus.Missing, "No music yet. It is made from your game files and takes 55 MB.", "Make the music"),
            Triple(MusicStatus.Unusable, "The music files cannot be used.", "Make the music again"),
        )) for ((w, h) in sizes) for (y in listOf(-23.5f, 0f, 23.5f)) {
            val maker = FakeMusicMaker()
            host(w, h, music = music(status), maker = maker) {
                openSettings()
                val label = "$status ${w}x$h"
                assertTrue(text in texts(), "$label: ${texts()}")
                assertNull(slider(), label)
                assertGameUntouched(label) {
                    press(1, buttons().getValue(button) + Offset(0f, y)); lift(1)
                    assertEquals(1, maker.runs, "$label: 48 dp high, a tap at $y")
                    assertTrue("Making the music: 0 of 17" in texts(), label)
                    assertFalse(button in buttons(), label)
                    maker.progress(5, 17)
                    frames()
                    assertTrue("Making the music: 5 of 17" in texts(), label)
                    maker.finish(MadeMusic.Failed("The disk is full."))
                    frames()
                    assertTrue("The disk is full." in texts(), label)
                    tap(button)
                    assertEquals(2, maker.runs, label)
                    maker.finish(RecordingOutput())
                    frames()
                    assertEquals("Music volume: 100%", texts().last(), label)
                    assertNotNull(slider(), label)
                    assertFalse(button in buttons(), label)
                }
            }
        }
    }

    @Test
    fun withoutAMakerSettingsOnlySayThatThereIsNoMusic() {
        for ((status, text) in listOf(
            MusicStatus.Missing to "Music is not prepared.",
            MusicStatus.Unusable to "The prepared music is incomplete or from another version.",
            MusicStatus.Unsupported to NO_MUSIC,
        )) host(640, 360, music = music(status)) {
            openSettings()
            assertEquals(text, texts().last())
            assertFalse(buttons().keys.any { "music" in it }, "$status")
        }
    }

    /** The button leaves with the focus on it, and the shell's keys must live on. */
    @Test
    fun theButtonByKeyboardKeepsTheKeys() {
        val maker = FakeMusicMaker()
        host(640, 360, music = music(MusicStatus.Missing), maker = maker, touchControls = false) {
            openSettings()
            tabTo { nodes().single { text(it) == MAKE && it.config.getOrNull(SemanticsProperties.Role) == Role.Button } }
            key(Key.Spacebar)
            assertEquals(1, maker.runs)
            key(Key.F2)
            assertFalse(state.settingsOpen)
            key(Key.Q)
            assertEquals('q'.code, s.machine.keyboard.read(), "the game's again")
        }
    }

    @Test
    fun theWorkGoesOnWhileSettingsAreClosed() {
        val maker = FakeMusicMaker()
        host(640, 360, music = music(MusicStatus.Missing), maker = maker) {
            openSettings()
            tap(MAKE)
            key(Key.F2)
            assertFalse(s.paused)
            maker.progress(9, 17)
            key(Key.F2)
            assertTrue("Making the music: 9 of 17" in texts(), "${texts()}")
            key(Key.F2)
            maker.finish(RecordingOutput())
            key(Key.F2)
            assertEquals("Music volume: 100%", texts().last())
            assertEquals(1, maker.runs)
        }
    }

    /** The player types an answer when the music arrives: the field keeps the focus. */
    @Test
    fun theMusicArrivesWithoutTakingTheFocus() {
        val maker = FakeMusicMaker()
        host(640, 360, music = music(MusicStatus.Missing), maker = maker) {
            openSettings()
            tap(MAKE)
            key(Key.F2)
            s.machine.context = InputContext.CopyProtection
            frames()
            tap(TYPE_ANSWER)
            assertEquals(true, fieldFocused())
            maker.finish(RecordingOutput())
            frames()
            assertEquals(MusicStatus.Ready, state.musicStatus)
            assertEquals(true, fieldFocused())
        }
    }

    /** Every control and the end of the text can be brought into view, by finger and by wheel; the shell's buttons stay. */
    @Test
    fun settingsStillFitOnAPhoneInLandscape() {
        for (status in listOf(MusicStatus.Ready, MusicStatus.Missing, MusicStatus.Unusable)) for (fontScale in listOf(1f, 2f)) for (touch in listOf(true, false)) {
            for (context in listOf(InputContext.StrategicMap, InputContext.ChariotRace)) for (help in listOf(false, true)) {
                host(640, 320, fontScale, music(status), FakeMusicMaker(), touch) {
                    val label = "$status font $fontScale touch $touch $context help $help"
                    openSettings(context)
                    if (help) key(Key.F1)
                    val shell = listOf("Help", "Settings").map { assertNotNull(buttons()[it], "$label: $it") }
                    assertTrue(shell.all { it.y in 0f..320f }, "$label: $shell")
                    val controls = buildList<Pair<String, () -> SemanticsNode?>> {
                        add("title" to { nodes().firstOrNull { text(it) == "Settings" && it.config.getOrNull(SemanticsProperties.Role) != Role.Button } })
                        add("switch" to { nodes().singleOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch } })
                        if (context == InputContext.ChariotRace) add("debug" to { nodes().singleOrNull { text(it) == "Debug" } })
                        if (status == MusicStatus.Ready) add("slider" to ::slider) else add("make" to { nodes().singleOrNull { MAKE in text(it) } })
                    }
                    for ((name, node) in controls) assertTrue(scrollTo(node), "$label: $name")
                    assertEquals(shell, listOf("Help", "Settings").map { buttons()[it] }, "$label: the shell's buttons stay")
                }
            }
        }
    }

    /** Scrolls the panels until all of [node], or its end if it is too tall, is in view. */
    private fun Host.scrollTo(node: () -> SemanticsNode?): Boolean {
        fun shown(): Boolean {
            val n = node() ?: return false
            val view = n.boundsInRoot
            return view.height > 0 && view.bottom <= h && view.bottom >= n.positionInRoot.y + n.size.height - 0.5f &&
                (view.height >= n.size.height - 0.5f || view.height > h / 3f)
        }
        val at = Offset(w - 100f, 60f)
        for (step in listOf(-8f, 8f)) repeat(60) {
            if (shown()) return true
            scene.sendPointerEvent(PointerEventType.Scroll, at, Offset(0f, step), type = PointerType.Mouse)
            frames(12)
        }
        return shown()
    }

    /** A finger that scrolls across the slider leaves the volume alone. */
    @Test
    fun scrollingOverTheSliderKeepsTheVolume() {
        val player = music()
        player.volume = 70
        host(640, 320, fontScale = 2f, music = player) {
            openSettings()
            // By finger: after a wheel without a mouse Exit, Compose often ignores the next drag.
            val bottom = Offset(w - 100f, 200f)
            repeat(12) {
                press(1, bottom)
                for (n in 1..4) move(1, bottom - Offset(0f, 20f * n))
                lift(1)
                frames(60)
            }
            assertEquals(slider()!!.size.height.toFloat(), slider()!!.boundsInRoot.height, "the slider is in view")
            val from = sliderAt(20)
            press(1, from)
            for (n in 1..6) move(1, from + Offset(0f, 20f * n))
            lift(1)
            frames(60)
            assertEquals(70, player.volume)
            assertNotEquals(from.y, sliderAt(20).y, "it scrolled")
        }
    }

    @Test
    fun settingsOffersFullScreenOnlyWhereThereIsAWindow() {
        for ((w, h) in sizes) for (y in listOf(-23.5f, 0f, 23.5f)) host(w, h, window = true) {
            openSettings()
            press(1, buttons().getValue(FULL_SCREEN) + Offset(0f, y)); lift(1)
            assertEquals(1, toggled, "${w}x$h: 48 dp high, a tap at $y")
            assertTrue(state.settingsOpen)
        }
        host(640, 360) {
            openSettings()
            assertFalse(FULL_SCREEN in buttons())
            key(Key.F2)
            key(Key.F1)
            assertFalse(texts().any { "F11" in it }, "no key for it either")
        }
    }

    @Test
    fun theFullScreenButtonWorksByKeyboard() = host(640, 360, touchControls = false, window = true) {
        openSettings()
        tabTo { nodes().singleOrNull { text(it) == FULL_SCREEN } }
        key(Key.Spacebar)
        assertEquals(1, toggled)
        key(Key.F2)
        assertFalse(state.settingsOpen)
    }

    @Test
    fun helpNamesTheShellKeys() = host(960, 720, touchControls = false, window = true) {
        key(Key.F1)
        val texts = texts()
        for (name in listOf("F1", "F2", "F11", "Ctrl+Cmd+F", "F12", "Pause")) {
            assertTrue(texts.any { it.split(", ").contains(name) }, "$name: $texts")
        }
    }

    /** In the game, over each panel and in the text field; held, it counts once, and nothing of it reaches the game. */
    @Test
    fun theFullScreenKeysWorkEverywhereOnce() {
        for (place in listOf("game", "help", "settings", "about", "debug", "field")) host(640, 360, window = true, about = about) {
            s.machine.context = if (place == "field") InputContext.CopyProtection else InputContext.StrategicMap
            frames()
            when (place) {
                "help" -> key(Key.F1)
                "settings" -> key(Key.F2)
                "about" -> { key(Key.F2); state.openAbout(); frames() }
                "debug" -> key(Key.F12)
                "field" -> { tap(TYPE_ANSWER); assertEquals(true, fieldFocused()) }
            }
            repeat(3) { keyEvent(Key.F11, down = true) }
            keyEvent(Key.F11, down = false)
            assertEquals(1, toggled, "$place: F11")

            val line = s.machine.lineInput
            repeat(2) { round ->
                keyEvent(Key.CtrlLeft, down = true, ctrl = true)
                keyEvent(Key.MetaLeft, down = true, ctrl = true, meta = true)
                repeat(3) { keyEvent(Key.F, down = true, codePoint = 6, ctrl = true, meta = true) }
                // Cmd and Ctrl are up first, and F still repeats.
                keyEvent(Key.MetaLeft, down = false, ctrl = true)
                keyEvent(Key.F, down = true, codePoint = 6, ctrl = true)
                keyEvent(Key.CtrlLeft, down = false)
                keyEvent(Key.F, down = true, codePoint = 'f'.code)
                keyEvent(Key.F, down = false, codePoint = 'f'.code)
                assertEquals(2 + round, toggled, "$place: Ctrl+Cmd+F")
            }
            assertEquals(0, s.machine.keyboard.pending(), "$place: no key waits")
            assertEquals(line, s.machine.lineInput, place)
            if (place != "game" && place != "field") return@host
            assertFalse(s.paused, place)
            if (place == "field") return@host
            keyEvent(Key.F, down = true, codePoint = 'f'.code)
            assertEquals('f'.code, s.machine.keyboard.read(), "the next F is the game's")
        }
    }

    /** The change of the window may swallow the release of F. */
    @Test
    fun aLostReleaseDoesNotSpoilTheNextChord() = host(640, 360, window = true) {
        repeat(2) {
            keyEvent(Key.MetaLeft, down = true, meta = true)
            keyEvent(Key.F, down = true, codePoint = 6, ctrl = true, meta = true)
            keyEvent(Key.MetaLeft, down = false)
        }
        assertEquals(2, toggled)
    }

    /** What the player holds stays held while the window changes, and comes up when it is let go. */
    @Test
    fun heldKeysOutliveTheFullScreenKey() = host(640, 360, touchControls = false, window = true) {
        live = true
        frames()
        keyEvent(Key.DirectionLeft, down = true)
        val left = held
        assertNotEquals(0, left)
        keyEvent(Key.F11, down = true)
        scene.constraints = Constraints.fixed(1280, 720)
        frames()
        keyEvent(Key.F11, down = false)
        assertEquals(left, held)
        keyEvent(Key.DirectionLeft, down = false)
        assertEquals(0, held)
    }

    @Test
    fun aboutOpensFromSettingsAndEscapeLeadsBack() {
        for (touch in listOf(true, false)) for ((w, h) in sizes) {
            val player = music()
            host(w, h, music = player, touchControls = touch, about = about) {
                val label = "${w}x$h touch $touch"
                openSettings()
                assertGameUntouched(label) {
                    tap(ABOUT)
                    assertTrue(texts().any { it.startsWith("Centurion 1.2.3.") }, "$label: ${texts()}")
                    assertEquals(setOf(GameSession.Pause.SettingsOpen), s.pauses, "$label: paused as by Settings, with its music")
                    key(Key.Escape)
                    assertFalse(state.aboutOpen, label)
                    assertTrue(state.settingsOpen, label)
                    assertTrue("Settings" in texts(), label)
                    tap(ABOUT)
                    tap("Close")
                    assertFalse(state.aboutOpen, label)
                    assertTrue(state.settingsOpen, label)
                    tap(ABOUT)
                }
                key(Key.F2)
                assertFalse(s.paused, "$label: F2 closes both")
                assertFalse(texts().any { it.startsWith("Centurion") }, label)
                key(Key.Q)
                assertEquals('q'.code, s.machine.keyboard.read(), "$label: the game's again")
                key(Key.F2)
                assertFalse(state.aboutOpen, "$label: Settings open as Settings")
            }
        }
        host(640, 360) {
            openSettings()
            assertFalse(ABOUT in buttons(), "nothing to show")
        }
    }

    /** About covers them: they would open out of sight, and stay when it closes. */
    @Test
    fun aboutLeavesHelpAndDebugClosed() = host(960, 720, touchControls = false, about = about) {
        openSettings()
        tap(ABOUT)
        for (key in listOf(Key.F1, Key.F12)) {
            key(key)
            assertEquals(setOf(GameSession.Pause.SettingsOpen), s.pauses)
        }
        for (name in listOf("Help", "Debug")) {
            tap(name)
            assertEquals(setOf(GameSession.Pause.SettingsOpen), s.pauses, name)
        }
        assertEquals(0, s.machine.keyboard.pending())
        key(Key.Escape)
        key(Key.F1)
        assertTrue(state.helpOpen, "after About as before")
    }

    /** The new buttons come after the volume: it keeps its place on a phone. */
    @Test
    fun theNewButtonsLeaveTheVolumeInView() {
        for (context in listOf(InputContext.ChariotRace, InputContext.Arena)) host(640, 360, music = music(), window = true, about = about) {
            live = true
            openSettings(context)
            assertEquals(slider()!!.size.height.toFloat(), slider()!!.boundsInRoot.height, "$context")
            for (name in listOf(FULL_SCREEN, ABOUT)) assertTrue(scrollTo { nodes().singleOrNull { text(it) == name } }, "$context: $name")
        }
    }

    @Test
    fun settingsSayThatFullScreenIsNotKept() {
        val notAFolder = File.createTempFile("centurion-settings-test", null)
        try {
            val settings = FileSettingsStore(File(notAFolder, "settings.txt"), say = {})
            host(640, 360, settings = settings) {
                openSettings()
                assertFalse("Settings cannot be saved in $notAFolder" in texts())
                settings.update { it.copy(fullScreen = true) } // by the window, while the panel is open
                frames()
                assertTrue("Settings cannot be saved in $notAFolder" in texts(), "${texts()}")
            }
        } finally {
            notAFolder.delete()
        }
    }

    private companion object {
        const val FULL_SCREEN = "Full screen"
        const val ABOUT = "About"
        val about = AboutInfo("1.2.3", listOf("A library" to "Its licence."))
        const val NO_MUSIC = "No music on this platform yet."
        const val MAKE = "Make the music"

        /** From the end of the slider's semantic bounds, 10 dp wider than the slider, to the middle of its thumb. */
        const val SLIDER_END = 12f
    }
}
