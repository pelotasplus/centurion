package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import java.io.FileNotFoundException
import kotlin.test.assertIs

/** Full-data test helpers; synthetic tests never need these. */
object TestData {
    /** The game-data dir from CENTURION_DATA_DIR, or null after printing a SKIPPED line. */
    fun dataDirOrSkip(): File? {
        val path = System.getenv("CENTURION_DATA_DIR")
        if (path.isNullOrBlank()) {
            println("SKIPPED: CENTURION_DATA_DIR not set")
            return null
        }
        return File(path)
    }

    /** The private RE repo dir from CENTURION_RE_DIR (captures/), or null after printing a SKIPPED line. */
    fun reDirOrSkip(): File? {
        val path = System.getenv("CENTURION_RE_DIR")
        if (path.isNullOrBlank()) {
            println("SKIPPED: CENTURION_RE_DIR not set")
            return null
        }
        return File(path)
    }

    /** Reads [name] from [dir], matching the filename case-insensitively. */
    fun readGameFile(dir: File, name: String): ByteArray {
        val names = dir.list()?.toList() ?: throw FileNotFoundException("not a directory: $dir")
        val actual = findCaseInsensitive(names, name) ?: throw FileNotFoundException("$name not in $dir")
        return File(dir, actual).readBytes()
    }

    /** [dir] as a [DataSource]; unreadable or absent files read as null. */
    fun source(dir: File): DataSource = object : DataSource {
        override fun list() = dir.list()?.toList().orEmpty()
        override fun read(name: String) = runCatching { readGameFile(dir, name) }.getOrNull()
    }
}

/** The game data, or null (SKIPPED) without `CENTURION_DATA_DIR`; a directory without it fails. */
internal fun readyOrSkip(): LoadResult.Ready? {
    val dir = TestData.dataDirOrSkip() ?: return null
    return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
}
