package pl.pelotasplus.centurion.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DataDirArgTest {
    @Test
    fun parsesBothFormsAndDefault() {
        assertEquals("./game-data", dataDirArg(arrayOf()))
        assertEquals("/x", dataDirArg(arrayOf("--data-dir", "/x")))
        assertEquals("/y", dataDirArg(arrayOf("--data-dir=/y")))
    }

    @Test
    fun rejectsMissingOrBlankPath() {
        for (args in listOf(arrayOf("--data-dir"), arrayOf("--data-dir", " "), arrayOf("--data-dir="), arrayOf("--data-dir=  ")))
            assertFailsWith<IllegalArgumentException>(args.joinToString()) { dataDirArg(args) }
    }
}
