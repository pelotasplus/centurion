package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import kotlin.test.assertIs

/** The game data in `CENTURION_DATA_DIR`, or null without it: the test then returns early. */
internal fun readyOrSkip(): LoadResult.Ready? {
    val path = System.getenv("CENTURION_DATA_DIR")
    if (path.isNullOrBlank()) {
        println("SKIPPED: CENTURION_DATA_DIR not set")
        return null
    }
    val dir = File(path)
    val source = object : DataSource {
        override fun list() = dir.list()?.toList().orEmpty()
        override fun read(name: String) = findCaseInsensitive(list(), name)?.let { File(dir, it).readBytes() }
    }
    return assertIs<LoadResult.Ready>(GameDataLoader.validate(source))
}
