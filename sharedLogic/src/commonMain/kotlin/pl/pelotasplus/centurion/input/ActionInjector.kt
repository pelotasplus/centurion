package pl.pelotasplus.centurion.input

/** Applies [GameAction]s to the PC keyboard/mouse models as the original keys and buttons. */
class ActionInjector(private val keyboard: PcKeyboard, private val mouse: MouseDriver) {
    /** In [InputContext.Attract] a pointer press also skips (Q-BOOT-05 fixed). */
    var context: InputContext? = null

    fun apply(a: GameAction) {
        when (a) {
            is GameAction.Key ->
                if (a.pressed) keyboard.press(a.scan, a.ascii, a.biosFlags) else keyboard.release(a.scan, a.biosFlags)
            is GameAction.Char -> if (a.ascii in 0x20..0x7E) {
                val ch = a.ascii.toChar()
                ScanCodes.of(ch)?.let { tap(it, a.ascii, if (shifted(ch)) FLAG_LSHIFT else 0) }
            }
            GameAction.Confirm, GameAction.Skip -> tap(ScanCodes.ENTER, 0x0D)
            GameAction.Cancel -> tap(ScanCodes.ESC, 0x1B)
            GameAction.Backspace -> tap(ScanCodes.BACKSPACE, 0x08)
            GameAction.ToggleSound -> tap(ScanCodes.S, 0x13, PcKeyboard.FLAG_CTRL)
            is GameAction.Hotkey -> {
                val up = a.letter.uppercaseChar()
                if (up in 'A'..'Z') ScanCodes.of(up)?.let { tap(it, up.code) }
            }
            is GameAction.Direction -> keyboard.keypadScanFor(a.bits)?.let {
                if (a.pressed) keyboard.press(it, 0, 0) else keyboard.release(it, 0)
            }
            is GameAction.PointerMove -> mouse.hostMove(a.x, a.y)
            is GameAction.PointerDelta -> mouse.hostDelta(a.dx, a.dy)
            is GameAction.PointerButton -> if (a.button in 1..3) {
                mouse.hostButton(a.button - 1, a.pressed)
                if (a.pressed && context == InputContext.Attract) apply(GameAction.Skip)
            }
        }
    }

    private fun tap(scan: Int, ascii: Int, flags: Int = 0) {
        keyboard.press(scan, ascii, flags)
        keyboard.release(scan, 0)
    }

    private fun shifted(ch: kotlin.Char) = ch.isUpperCase() || ch in SHIFTED

    private companion object {
        const val FLAG_LSHIFT = 0x02
        const val SHIFTED = "!@#$%^&*()_+{}:\"~|<>?"
    }
}
