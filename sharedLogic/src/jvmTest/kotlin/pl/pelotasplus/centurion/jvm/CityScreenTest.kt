package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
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

    /** `6FE7..6FF7`: courage 100 / 25 = 4 reads `7486[4]` = ptr `0x007C` (no clamp). */
    @Test
    fun Q_PANEL_02_courageIndex4() {
        val ds = ovlDs() ?: return
        ds.w8(GameState.PROVINCES + 32 * 4 + 0x0E, 100)
        val text = stateText(GameState(ds), 4)
        assertEquals(ds.cstr(0x007C), ds.ptrStr(0x7486, 4))
        assertTrue(text.endsWith("\nCourage: " + ds.ptrStr(0x7486, 4)), text)
    }
}
