package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.FOOTER
import pl.pelotasplus.centurion.strategic.GROUND_COLOUR
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.PROMPT_ERASE
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.timing.GameScheduler

sealed interface BootOutcome {
    data object EnterStrategicMap : BootOutcome
    data class Exit(val code: Int) : BootOutcome
    /** MAIN's map loop left (`09AE`). */
    data class GameOver(val reason: MapOutcome) : BootOutcome
}

/**
 * `ov1:B18A` (OVL0 file 0xAA..0x275), VGA path, plus MAIN's check of its result (`017f:07C5`: 0 -> exit(1)).
 * Archives are always present (validated data); heap handles are not modelled. The last step before
 * ov1:B397(3..5), ov1:B336, caches MAP.CBM (slot 0) when the machine has strategic assets.
 * Needs MainStartup's DS:9AB6..9AC7 -> DS:C0D0 copy (017f:7DAA); 017f:680F is `display.target = screen`.
 */
suspend fun GameScheduler.bootInit(
    m: GameMachine,
    attract: suspend GameScheduler.(GameMachine) -> Unit = GameScheduler::attract,
): BootOutcome {
    val ds = m.ds
    ds.bytes.copyInto(ds.bytes, 0x9B56, 0xA05C, 0xA05C + 10)
    m.display.target = m.display.screen
    if (!question(m)) return BootOutcome.Exit(2)
    ds.w16(FILL_COLOUR, 0)
    m.gfx.fill(0, 0, 319, 199)
    if (ds.u16(0xBA) != 0) {
        if (m.mouse.detect() == 0) ds.w16(0xBA, 0) else ds.w16(FOOTER, 0x3E2E)
    }
    // ov1:B356: back-buffer descriptor from the screen's; segment DS:C1DE is a heap allocation.
    ds.bytes.copyInto(ds.bytes, 0xC1DA, 0x9AB6, 0x9AB6 + 18)
    ds.w16(0xC1DC, 0)
    m.display.dac.loadCmap(m.assets.cmap)
    ds.w16(GROUND_COLOUR, 0x74)
    ds.w16(PANEL_COLOUR, 0x1A)
    ds.w16(PROMPT_ERASE, 0x10C)
    ds.w8(0x636C, 'm'.code)
    // 017f:5E86 (ov1:B255) and the AdLib detection before it (ov1:B0FB), also where the music cannot play (Q-AUDIO-06).
    ds.w8(GameMachine.SOUND_ON_DS, 0xFF)
    ds.w8(0x3EEA, 0x12) // driver: AdLib
    ds.w16(0x3EEC, 0xFFFF) // driver loaded
    attract(m)
    // 1C7F: pointer save-under 24x16; segment DS:A694 is a heap allocation.
    ds.w16(0xA698, 0x10)
    ds.w16(0xA696, 0x18)
    ds.w16(0xA692, 0)
    m.mouse.setPosition(160, 100)
    m.cursor.setSprite(m.assets.init[0], ds.u16(0xC0E2))
    // Picture cache buffer DS:C0C6 is a heap allocation; archive 5 (MAP): 017f:13A8(0, &arc) (ov1:B336).
    if (m.strategic !== StrategicAssets.Missing) m.pictures.ensure(0)
    NewGameInit.foreignFleets(ds)
    return BootOutcome.EnterStrategicMap
}
