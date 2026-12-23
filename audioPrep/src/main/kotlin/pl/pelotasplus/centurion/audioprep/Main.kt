package pl.pelotasplus.centurion.audioprep

import pl.pelotasplus.centurion.archive.Archive
import pl.pelotasplus.centurion.archive.BlockCodec
import pl.pelotasplus.centurion.audio.MUSIC_RATE
import pl.pelotasplus.centurion.audio.MusicManifest
import pl.pelotasplus.centurion.audio.SONGS
import pl.pelotasplus.centurion.audio.Song
import pl.pelotasplus.centurion.audio.TrackInfo
import pl.pelotasplus.centurion.audio.Wav
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(run(args))
}

/** `--out DIR`, `--data-dir DIR` (default `./game-data`). Returns 0, 2 if nothing was touched, or 1 if writing failed. */
fun run(args: Array<String>): Int =
    run(args, File(System.getProperty("user.home").orEmpty()), ::println, System.err::println)

internal fun run(args: Array<String>, home: File, report: (String) -> Unit, explain: (String) -> Unit): Int {
    val out: File
    val data: LoadResult.Ready
    try {
        val options = parseOptions(args)
        val dataDir = File(options[DATA_DIR] ?: "./game-data")
        out = File(options[OUT] ?: throw Refused("$OUT DIR is required: the folder for the music")).canonicalFile
        checkTarget(out, dataDir.canonicalFile, home.canonicalFile)
        data = loadData(dataDir)
        checkWritable(out)
    } catch (e: Refused) {
        explain(e.message.orEmpty())
        return 2
    } catch (e: IOException) {
        explain("Cannot use these folders: ${e.message}")
        return 2
    }
    return try {
        prepare(data, out, report)
        0
    } catch (e: IOException) {
        explain("The music could not be written, run this again: $e")
        1
    }
}

/**
 * Renders all songs into [out]. It replaces only its own files there. The manifest goes first and comes back
 * last, so a run that breaks off leaves none.
 */
fun prepare(data: LoadResult.Ready, out: File, report: (String) -> Unit) {
    val music = GameMusic(data)
    Files.createDirectories(out.toPath())
    Files.deleteIfExists(File(out, MusicManifest.FILE).toPath())

    // The workers only render; files and reports come from here, in the order of the songs.
    val workers = Executors.newFixedThreadPool(WORKERS.coerceAtMost(Runtime.getRuntime().availableProcessors()))
    try {
        val rendering = SONGS.map { song -> workers.submit(Callable { music.render(song) }) }.toMutableList()
        val tracks = SONGS.map { song ->
            val track = try {
                rendering.removeFirst().get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
            val pcm = track.pcm
            replace(File(out, song.file), Wav.write(pcm.samples))
            report(describe(song, track))
            TrackInfo(song.id, song.file, pcm.samples.size, pcm.loopStart)
        }
        replace(File(out, MusicManifest.FILE), MusicManifest(tracks).format().toByteArray())
    } finally {
        workers.shutdownNow()
    }
}

/** A few songs at a time: one takes up to 100 MB. */
private const val WORKERS = 4

private const val OUT = "--out"
private const val DATA_DIR = "--data-dir"

private val Song.file get() = "$name.wav"

/** Nothing was changed; the message, one line, says why. */
private class Refused(message: String) : Exception(message)

/** `--name VALUE` or `--name=VALUE`. */
private fun parseOptions(args: Array<String>): Map<String, String> {
    val options = mutableMapOf<String, String>()
    val words = args.iterator()
    while (words.hasNext()) {
        val word = words.next()
        val name = word.substringBefore('=')
        if (name != OUT && name != DATA_DIR) throw Refused("Unknown argument $word; use $DATA_DIR DIR and $OUT DIR")
        val value = when {
            '=' in word -> word.substringAfter('=')
            words.hasNext() -> words.next().takeUnless { it.startsWith("--") }
            else -> null
        }
        if (value.isNullOrBlank()) throw Refused("$name needs a folder")
        if (options.put(name, value) != null) throw Refused("$name is given twice")
    }
    return options
}

/** Looks only; all three are canonical. */
private fun checkTarget(out: File, dataDir: File, home: File) {
    val existing = generateSequence(out) { it.parentFile }.first { it.exists() }
    if (!existing.isDirectory) throw Refused("$existing is not a folder")
    if (out.startsWith(dataDir)) throw Refused("$out is in the game data folder; the music needs its own")
    if (insideGitCheckout(out, home)) throw Refused("$out is inside a git checkout; the music must not be shared, use another folder")
    val taken = (SONGS.map { it.file } + MusicManifest.FILE).map { File(out, it) }.firstOrNull { it.isDirectory }
    if (taken != null) throw Refused("$taken is a folder; the music needs that name")
}

/** By the nearest `.git` upwards. Some people keep their home folder in git: that does not count. */
internal fun insideGitCheckout(folder: File, home: File): Boolean {
    val top = generateSequence(folder) { it.parentFile }.firstOrNull { File(it, ".git").exists() }
    return top != null && top != home
}

private fun loadData(dir: File): LoadResult.Ready = when (val result = GameDataLoader.validate(DataFolder(dir))) {
    is LoadResult.Ready -> result
    is LoadResult.Invalid -> {
        val problems = listOf("missing" to result.missing, "not the supported version" to result.wrong)
            .filter { it.second.isNotEmpty() }
            .joinToString("; ") { (what, names) -> "$what: ${names.joinToString()}" }
        throw Refused("No usable game data in ${dir.canonicalPath} ($problems)")
    }
}

/** By trying: permissions alone do not tell on every system. */
private fun checkWritable(out: File) {
    try {
        Files.createDirectories(out.toPath())
        Files.delete(Files.createTempFile(out.toPath(), ".centurion", ".tmp"))
    } catch (e: IOException) {
        throw Refused("Cannot write to $out ($e)")
    }
}

/** The driver and all songs, unpacked and measured, so that damaged data shows before anything is written. */
private class GameMusic(data: LoadResult.Ready) {
    private val archives = mutableMapOf<String, Archive>()
    private val driver = data.block("CENT", "ADLIB")
    private val songs = SONGS.associateWith { data.block(it.archive, it.name) }
    private val lengths = songs.mapValues { (_, song) -> songLength(song) }

    private fun LoadResult.Ready.block(archive: String, name: String): ByteArray {
        val parsed = archives.getOrPut(archive) { Archive.parse(files.getValue("$archive.DIR"), files.getValue("$archive.DAT")) }
        return BlockCodec.decodePacked(parsed.stored("$name.LZW"))
    }

    /** With a new driver: instruments stay loaded in one from song to song. */
    fun render(song: Song): FinishedTrack {
        val length = lengths.getValue(song)
        val ticks = streamTicks(length)
        val adLib = AdLibDriver(driver)
        adLib.play(songs.getValue(song))
        repeat(ticks) { adLib.tick() }
        return finishTrack(renderRaw(adLib.writes, ticks), length)
    }
}

/** The new content appears under the name only when it is complete. */
private fun replace(file: File, bytes: ByteArray) {
    val temporary = Files.createTempFile(file.parentFile.toPath(), ".${file.name}.", ".tmp")
    try {
        Files.write(temporary, bytes)
        Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temporary)
    }
}

private fun describe(song: Song, track: FinishedTrack): String {
    fun seconds(frames: Int) = "%.2f s".format(Locale.ROOT, frames.toDouble() / MUSIC_RATE)
    val loop = track.pcm.loopStart?.let { "loops from ${seconds(it)}" } ?: "plays once"
    return "%-4s %8s, %-19s peak %5d, %d clipped"
        .format(Locale.ROOT, song.name, seconds(track.pcm.samples.size), "$loop,", track.peak, track.clipped)
}
