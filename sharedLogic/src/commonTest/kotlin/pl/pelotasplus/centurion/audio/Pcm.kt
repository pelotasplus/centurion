package pl.pelotasplus.centurion.audio

/** Plays [samples] from 0 to the end, then again and again from [loopStart]; null: once. */
class Pcm(private val samples: ShortArray, private val loopStart: Int?) : MusicSource {
    private var position = 0
    override val ended get() = position == samples.size

    override fun next(): Short = samples[position++].also {
        if (position == samples.size && loopStart != null) position = loopStart
    }
}
