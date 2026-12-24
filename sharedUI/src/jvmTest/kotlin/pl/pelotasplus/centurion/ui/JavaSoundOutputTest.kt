package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.GameSongs
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicSource
import pl.pelotasplus.centurion.audio.TrackMixer
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS
import javax.sound.sampled.SourceDataLine
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** With a [FakeLine]: no test here opens a sound device. */
class JavaSoundOutputTest {
    private val lines = LinkedBlockingQueue<FakeLine>()
    private val outputs = mutableListOf<JavaSoundOutput>()

    /** Takes a block only when the test asks for one, so the test sets the pace. */
    private class FakeLine : AudioLine {
        private val blocks = LinkedBlockingQueue<ShortArray>(1)
        private val closed = CountDownLatch(1)
        @Volatile private var released = false
        @Volatile private var full = false

        override fun write(bytes: ByteArray, count: Int): Int {
            val block = ShortArray(count / 2) { i -> ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort() }
            while (!released && !blocks.offer(block, 10, MILLISECONDS)) full = true
            return count
        }

        override fun close() = closed.countDown()

        /** Until the writer is held up; good as long as nothing is taken. */
        fun awaitFull() {
            val inTime = deadline("the line is never full")
            while (!full) { inTime(); Thread.sleep(1) }
        }

        fun block(): ShortArray = blocks.poll(5, SECONDS) ?: fail("no block")

        /** Takes blocks until one fits. */
        fun blockWhere(what: String, fits: (ShortArray) -> Boolean): ShortArray {
            repeat(1000) { block().let { if (fits(it)) return it } }
            fail("never $what")
        }

        fun take(count: Int): List<Short> = buildList { while (size < count) addAll(block().toList()) }.take(count)

        /** Takes what comes until the line is closed. */
        fun untilClosed(): List<Short> = buildList {
            val inTime = deadline("the line is still open")
            while (closed.count > 0) {
                inTime()
                blocks.poll(1, MILLISECONDS)?.let { addAll(it.toList()) }
            }
            blocks.poll()?.let { addAll(it.toList()) }
        }

        fun release() { released = true; blocks.clear() }
    }

    private fun output(openLine: () -> AudioLine? = { FakeLine().also(lines::put) }) = JavaSoundOutput(openLine).also(outputs::add)

    private fun line(): FakeLine = (lines.poll(5, SECONDS) ?: fail("no line opened")).also(used::add)
    private val used = mutableListOf<FakeLine>()

    /** Its samples run from [base] up, so that each place is known by its sample. */
    private fun track(frames: Int, base: Int, loopStart: Int? = null) =
        Track(ShortArray(frames) { (base + it % 1000).toShort() }, loopStart)

    /** Plays [samples], then again and again from [loopStart]; null: once. */
    private class Track(val samples: ShortArray, val loopStart: Int?) {
        fun source() = object : MusicSource {
            private var position = 0
            override val ended get() = position == samples.size
            override fun next(): Short = samples[position++].also { if (ended && loopStart != null) position = loopStart }
        }
    }

    private fun JavaSoundOutput.start(track: Track) = start(track.source())

    @AfterTest
    fun close() {
        outputs.forEach { it.close() }
        // A line may be opened late: let go of all of them until the threads are gone.
        val inTime = deadline("a thread runs on")
        for (o in outputs) while (o.thread.isAlive) {
            inTime()
            (used + lines).forEach { it.release() }
            o.thread.join(5)
        }
    }

    @Test
    fun aTrackReachesTheLineSampleForSample() {
        val track = track(2500, 1000, loopStart = 700)
        output().start(track)
        val loop = track.samples.drop(700)
        assertEquals(track.samples.toList() + loop + loop + loop, line().take(2500 + 3 * 1800))
    }

    @Test
    fun stopAndPauseEndInSilence() {
        val out = output()
        val track = track(5000, 10_000, loopStart = 0)
        out.start(track)
        for (silence in listOf({ out.setPaused(true) }, { out.stop() })) {
            val line = line()
            assertTrue(line.blockWhere("loud") { it.any { s -> s > 0 } }.any { it >= 9_000 })
            silence()
            // The whole fade and more than the device's buffer of silence reach the line before it is let go.
            val tail = line.untilClosed()
            val lastSound = tail.indexOfLast { it != 0.toShort() }
            assertTrue(tail[lastSound] < 100, "fades out: ${tail[lastSound]}")
            assertTrue(tail.size - lastSound > 48 * 80, "${tail.size - lastSound} silent samples")
            out.setPaused(false)
        }
        assertNull(lines.poll(), "nothing opens a line after the stop")
    }

    @Test
    fun aPausedSongGoesOnFromItsPlace() {
        val out = output()
        val track = track(5000, 10_000)
        out.start(track)
        val first = line()
        val heard = first.block().toList()
        out.setPaused(true)
        val before = (heard + first.untilClosed()).count { it != 0.toShort() }
        out.setPaused(false)
        val after = line().untilClosed().dropLastWhile { it == 0.toShort() }
        assertTrue(before < track.samples.size)
        // The first sample of the new fade has the level 0.
        assertEquals(track.samples.size, before + after.size)
        assertEquals(track.samples.drop(before + TrackMixer.FADE), after.drop(TrackMixer.FADE))
    }

    @Test
    fun aSongStartedWhilePausedWaits() {
        val out = output()
        val track = track(1000, 10_000)
        out.setPaused(true)
        out.start(track)
        out.setGain(0.5f)
        out.setGain(1f)
        assertNull(lines.poll(20, MILLISECONDS), "no device while paused")
        out.setPaused(false)
        assertEquals(track.samples.toList(), line().take(1000))
    }

    @Test
    fun Q_AUDIO_05_aMutedSongRunsOn() {
        val out = output()
        // Each block has its own value.
        val track = Track(ShortArray(480 * 1000) { (1000 + it / 480).toShort() }, loopStart = 0)
        out.start(track)
        val line = line()
        var taken = 0
        fun block() = line.block().also { taken++ }
        fun ShortArray.silent() = all { it == 0.toShort() }
        assertEquals(1000, block()[0])
        out.setGain(0f)
        while (!block().silent()) assertTrue(taken < 100)
        repeat(300) { assertTrue(block().silent(), "silence is written on") }
        out.setGain(1f)
        while (block().silent()) assertTrue(taken < 500)
        assertEquals(1000 + taken, block()[0].toInt(), "at the place it would have without the mute")
    }

    @Test
    fun aLostDeviceIsSilentAndTheNextSongTriesAgain() {
        val good = FakeLine().also(used::add)
        var tries = 0
        val opened = LinkedBlockingQueue<Int>()
        val lostClosed = CountDownLatch(1)
        val lost = object : AudioLine {
            override fun write(bytes: ByteArray, count: Int) = 0
            override fun close() = lostClosed.countDown()
        }
        val out = output { listOf(null, lost, good)[tries++].also { opened.put(tries) } }
        val track = track(1000, 10_000, loopStart = 0)
        val half = track.samples.map { (it * 0.5f).let(Math::round).toShort() }
        out.setGain(0.5f)
        out.start(track)
        assertEquals(1, opened.poll(5, SECONDS))
        out.setPaused(true); out.setPaused(false)
        assertNull(opened.poll(50, MILLISECONDS), "one try for each song")
        out.start(track)
        assertEquals(2, opened.poll(5, SECONDS))
        assertTrue(lostClosed.await(5, SECONDS))
        assertNull(opened.poll(50, MILLISECONDS))
        out.start(track)
        assertEquals(3, opened.poll(5, SECONDS))
        assertEquals(half, good.take(1000), "from the start, with the gain it had")
    }

    @Test
    fun aDeviceThatThrowsIsLostToo() {
        var tries = 0
        val good = FakeLine().also(used::add)
        val failed = LinkedBlockingQueue<Int>()
        val broken = object : AudioLine {
            override fun write(bytes: ByteArray, count: Int): Int = error("gone")
            override fun close() { failed.put(2); error("gone") }
        }
        val out = output {
            when (++tries) { 1 -> { failed.put(1); error("none") }; 2 -> broken; else -> good }
        }
        val track = track(1000, 10_000)
        for (n in 1..2) { out.start(track); assertEquals(n, failed.poll(5, SECONDS)) }
        out.start(track)
        assertEquals(track.samples.toList(), good.take(1000))
    }

    @Test
    fun onlyTheLastSongCounts() {
        val out = output()
        val all = (1..5).map { track(1000, it * 2000, loopStart = 0) }
        out.start(all[0])
        val line = line()
        line.awaitFull()
        // The thread is held up by the line while these come.
        all.drop(1).forEach { out.start(it) }
        line.blockWhere("the last song") { it.max() >= 10_000 }
            .let { b -> assertTrue(b.all { it < 3000 || it >= 10_000 }, "the end of the first song, then the last") }
        repeat(20) { assertTrue(line.block().all { it >= 10_000 }) }
    }

    @Test
    fun closeEndsTheThread() {
        val track = track(1000, 10_000, loopStart = 0)
        val playing = output()
        playing.start(track)
        val line = line()
        line.block()
        for (out in listOf(playing, output())) {
            assertTrue(out.thread.isDaemon)
            assertEquals("centurion-music", out.thread.name)
            out.close()
            out.close()
            line.release()
            out.thread.join(1000)
            assertFalse(out.thread.isAlive)
            out.start(track); out.stop(); out.setPaused(true); out.setGain(0f)
        }
        line.untilClosed()
        assertNull(lines.poll())
    }

    @Test
    fun aSleepingThreadNeedsNoTime() {
        val out = output()
        val track = track(1000, 10_000)
        out.start(track)
        line().untilClosed()
        val asleep = { out.thread.state == Thread.State.WAITING }
        val inTime = deadline("the thread does not sleep")
        while (!asleep()) { inTime(); Thread.onSpinWait() }
        assertNull(lines.poll(20, MILLISECONDS))
        assertTrue(asleep())
    }

    /** A device with room for [rooms] bytes, one after the other, then for none. It keeps what it got in [got]. */
    private fun device(rooms: List<Int>, got: MutableList<Byte>): SourceDataLine {
        val left = rooms.toMutableList()
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SourceDataLine::class.java)) { _, method, args ->
            when (method.name) {
                "available" -> left.firstOrNull() ?: 0
                "write" -> {
                    val (bytes, from, count) = args
                    assertTrue(count as Int <= left.removeFirst(), "a longer write would block")
                    got += (bytes as ByteArray).drop(from as Int).take(count)
                    count
                }
                else -> fail(method.name)
            }
        } as SourceDataLine
    }

    @Test
    fun aDeviceWithoutRoomIsGivenUp() {
        val bytes = ByteArray(20) { it.toByte() }
        val got = mutableListOf<Byte>()
        assertEquals(20, DeviceLine(device(listOf(7, 100), got), 1).write(bytes, 20))
        assertEquals(bytes.toList(), got)
        assertEquals(6, DeviceLine(device(listOf(7), mutableListOf()), 1, patienceMillis = 20).write(bytes, 20))
    }

    @Test
    fun aStereoDeviceGetsBothSidesAlike() {
        val got = mutableListOf<Byte>()
        assertEquals(4, DeviceLine(device(listOf(7, 100), got), 2).write(byteArrayOf(1, 2, 3, 4, 9), 4))
        assertEquals(listOf<Byte>(1, 2, 1, 2, 3, 4, 3, 4), got)
    }

    /** The title song: it is there without any step before. */
    @Test
    fun theGamesOwnSongReachesTheLine() {
        val songs = GameSongs(readyOrSkip() ?: return)
        MusicPlayer(songs::song, output()).play(0)
        val song = songs.song(0)!!
        val expected = List(48_000) { song.next() }
        assertTrue(expected.max() > 1000, "max ${expected.max()}")
        assertEquals(expected, line().take(48_000))
    }
}

/** For a loop that waits: call the result in each turn. It fails after 5 s. */
private fun deadline(what: String): () -> Unit {
    val end = System.nanoTime() + SECONDS.toNanos(5)
    return { if (System.nanoTime() > end) fail(what) }
}
