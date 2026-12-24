package io.github.itzaeksia.mnemosyne.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File

/** The real reader on made-up screenshots. */
class ReaderTest {
    private val folder = File("../app/src/main/assets/reader")
    private val reader by lazy { TextReader(ReaderFiles(File(folder, "find.onnx").readBytes(), File(folder, "read.onnx").readBytes(), File(folder, "letters.txt").readText())) }

    private fun draw(height: Int, lines: List<String>, dark: Boolean): BufferedImage {
        val image = BufferedImage(1440, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = if (dark) Color(18, 18, 24) else Color.WHITE
        g.fillRect(0, 0, 1440, height)
        g.color = if (dark) Color(225, 225, 230) else Color(30, 30, 30)
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 50)
        lines.forEachIndexed { i, line -> g.drawString(line, 90, 150 + i * 100) }
        g.dispose()
        return image
    }

    private fun BufferedImage.part(slice: Slice) = Picture(width, slice.bottom - slice.top, getRGB(0, slice.top, width, slice.bottom - slice.top, null, 0, width))

    private fun read(image: BufferedImage) = Slices.read(reader, image.width, image.height, false) { image.part(it) }.map { it.text }

    @Test
    fun readsLightAndDark() {
        val lines = listOf("Your parcel arrives Thursday", "Code 482913", "https://example.com/track", "Total £12.99", "Meet at 14:30")
        for (dark in listOf(false, true)) assertEquals(lines, read(draw(3120, lines, dark)))
    }

    @Test
    fun readsALongScreenshotOnceEach() {
        val lines = List(118) { "Line number ${1000 + it} of this page" }
        val found = read(draw(12_000, lines, true))
        assertEquals(lines.toSet(), found.toSet())
        assertEquals("Nothing read twice", lines.size, found.size)
    }

    @Test
    fun anEmptyPictureHasNoText() = assertTrue(read(draw(3120, emptyList(), false)).isEmpty())
}
