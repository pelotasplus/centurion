package pl.pelotasplus.centurion.input

/** What the host layer does with input in a context. */
data class InputRules(
    /** When W/A/S/D and the holdable buttons are directions. */
    val steering: Steering = Steering.Never,
    /** A finger on the picture presses at once, instead of a tap on release and a right click when held. */
    val touchDrags: Boolean = false,
    /**
     * A release leaves the `DS:00A2` bits held by touch buttons, and a button's release also those held by keys. If only
     * some of its bits are held on, it clears them all for one tick and then presses those again: Short let go over Low
     * gives 6, 0, 4 (Q-ARENA-06, Q-ARENA-07). Between two keys the original's handler clears them, held or not.
     *
     * Without it a key's release clears the shared bits, and a button's clears them for a tick and presses the others again.
     */
    val keepsSharedBits: Boolean = false,
    /** In landscape the touch buttons stand beside the picture. */
    val sideColumns: Boolean = false,
)

/** [WhileLive]: only while `GameMachine.live`; the menus before and after need the letters. */
enum class Steering { Never, Always, WhileLive }

private val PLAIN = InputRules()
private val LAND_BATTLE = InputRules(touchDrags = true)
private val SEA_DUEL = InputRules(steering = Steering.Always)
private val GAMES = InputRules(steering = Steering.WhileLive, keepsSharedBits = true, sideColumns = true)

val InputContext.rules: InputRules
    get() = when (this) {
        InputContext.CopyProtection, InputContext.Attract, InputContext.StrategicMap, InputContext.SaveDescription -> PLAIN
        InputContext.LandBattle -> LAND_BATTLE
        InputContext.SeaDuel -> SEA_DUEL
        InputContext.ChariotRace, InputContext.Arena -> GAMES
    }
