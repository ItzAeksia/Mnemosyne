package io.github.itzaeksia.mnemosyne.core

/** One part of a tall picture. A line belongs to the slice whose [from] to [to] holds its centre, so none is read twice. */
class Slice(val top: Int, val bottom: Int, val from: Float, val to: Float)

object Slices {
    fun isTall(width: Int, height: Int) = height > width * 2.4f

    fun of(width: Int, height: Int): List<Slice> {
        if (!isTall(width, height)) return listOf(Slice(0, height, -1f, Float.MAX_VALUE))
        val tall = (width * 1.6f).toInt()
        val overlap = width / 5
        val slices = mutableListOf<Slice>()
        var top = 0
        while (true) {
            val last = top + tall >= height
            val bottom = minOf(height, top + tall)
            slices += Slice(top, bottom, if (top == 0) -1f else top + overlap / 2f, if (last) Float.MAX_VALUE else bottom - overlap / 2f)
            if (last) return slices
            top += tall - overlap
        }
    }

    /** Reads each slice in turn, opened by [open], and puts the lines back where they belong on the whole picture. */
    fun read(reader: TextReader, width: Int, height: Int, mayBeTurned: Boolean, stillWanted: () -> Boolean = { true }, open: (Slice) -> Picture): List<Snippet> = of(width, height).flatMap { slice ->
        (if (stillWanted()) reader.read(open(slice), mayBeTurned, stillWanted) else emptyList())
            .map { it.copy(centreY = it.centreY + slice.top) }
            .filter { it.centreY >= slice.from && it.centreY < slice.to }
    }
}
