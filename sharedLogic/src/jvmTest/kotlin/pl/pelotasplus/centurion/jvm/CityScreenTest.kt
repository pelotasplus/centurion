package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.levelText
import pl.pelotasplus.centurion.strategic.stateText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** `6F0C` text (listing `6F51..7004`, `702A..7071`) on the OVL DS. */
class CityScreenTest {
    private fun ovlDs(): DsImage? {
        val dir = TestData.dataDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        return OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
    }

    /** `702A`: `0484[048E]`, then " level" (`587A`); italia.bin `AC60`. */
    @Test
    fun levelDefault() {
        val ds = ovlDs() ?: return
        assertEquals("Galley Slave level", levelText(ds))
        capture("slice15/panels/italia.bin")?.let { assertEquals(it.cstr(0xAC60), levelText(ds)) }
    }

    /** `7044..7058`: a byte of `048F..0491` differing from `048E` -> strcpy `[048C]`. */
    @Test
    fun levelFineTuning() {
        val ds = ovlDs() ?: return
        ds.w8(0x048F, 1)
        assertEquals("Fine Tuning level", levelText(ds))
    }

    @Test
    fun levelAllEmperor() {
        val ds = ovlDs() ?: return
        for (k in 0 until 4) ds.w8(0x048E + k, 3)
        assertEquals("Emperor level", levelText(ds))
    }

    /**
     * `6FE7..6FF7`: courage 100 / 25 = 4 reads `7486[4]` = ptr `0x007C` (no clamp). docs/quirks.md Q-PANEL-02: at run
     * time (map-new.bin) `DS:007C` is ten 0xFF, then 0x06; the OVL image has 0x00 for the 0x06.
     */
    @Test
    fun Q_PANEL_02_courageIndex4() {
        val ovl = ovlDs() ?: return
        val ds = capture("slice15/panels/map-new.bin") ?: return
        val ff = List(10) { 0xFF }
        fun DsImage.at7C() = List(12) { u8(0x007C + it) }
        assertEquals(0x007C, ovl.u16(0x7486 + 2 * 4))
        assertEquals(ff + 0x00 + 0x00, ovl.at7C())
        assertEquals(0x007C, ds.u16(0x7486 + 2 * 4))
        assertEquals(ff + 0x06 + 0x00, ds.at7C())
        ds.w8(GameState.PROVINCES + 32 * 4 + 0x0E, 100)
        val text = stateText(GameState(ds), 4)
        assertTrue(text.endsWith("\nCourage: " + "\u00FF".repeat(10) + "\u0006"), text)
    }
}
