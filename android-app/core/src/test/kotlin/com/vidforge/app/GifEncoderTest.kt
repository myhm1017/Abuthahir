package com.vidforge.app

import com.vidforge.app.media.GifEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Random
import javax.imageio.ImageIO

class GifEncoderTest {

    private fun decode(bytes: ByteArray): List<java.awt.image.BufferedImage> {
        val reader = ImageIO.getImageReadersByFormatName("gif").next()
        reader.input = ImageIO.createImageInputStream(ByteArrayInputStream(bytes))
        val n = reader.getNumImages(true)
        return (0 until n).map { reader.read(it) }
    }

    @Test
    fun losslessRoundTripWithManyLzwResets() {
        // 60 colours aligned to the quantizer's bin centres -> palette is exact, no dithering.
        val rnd = Random(42)
        val colours = IntArray(60) {
            val r = rnd.nextInt(32) * 8 + 4; val g = rnd.nextInt(32) * 8 + 4; val b = rnd.nextInt(32) * 8 + 4
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val w = 320; val h = 240
        val frames = List(3) { IntArray(w * h) { colours[rnd.nextInt(colours.size)] } }
        val out = ByteArrayOutputStream()
        GifEncoder(out, w, h, 8).apply { frames.forEach { addFrame(it) }; finish() }
        val decoded = decode(out.toByteArray())
        assertEquals(3, decoded.size)
        for (f in frames.indices) {
            val img = decoded[f]
            assertEquals(w, img.width); assertEquals(h, img.height)
            for (i in 0 until w * h) {
                val expected = frames[f][i] and 0xFFFFFF
                val actual = img.getRGB(i % w, i / w) and 0xFFFFFF
                if (expected != actual) throw AssertionError("frame $f pixel $i: expected ${Integer.toHexString(expected)} got ${Integer.toHexString(actual)}")
            }
        }
    }

    @Test
    fun photoLikeFrameStaysClose() {
        val w = 200; val h = 120
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val r = x * 255 / w; val g = y * 255 / h; val b = (x + y) * 255 / (w + h)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val out = ByteArrayOutputStream()
        GifEncoder(out, w, h, 10).apply { addFrame(px); finish() }
        val img = decode(out.toByteArray()).single()
        var err = 0L
        for (i in px.indices) {
            val a = px[i]; val d = img.getRGB(i % w, i / w)
            err += Math.abs((a shr 16 and 255) - (d shr 16 and 255)) + Math.abs((a shr 8 and 255) - (d shr 8 and 255)) + Math.abs((a and 255) - (d and 255))
        }
        val mean = err.toDouble() / (px.size * 3)
        assertTrue("mean channel error $mean too high", mean < 12)
    }

    @Test
    fun emptyAnimationIsValid() {
        val out = ByteArrayOutputStream()
        GifEncoder(out, 4, 4, 10).apply { addFrame(IntArray(16) { 0xFF000000.toInt() }); finish() }
        assertEquals(1, decode(out.toByteArray()).size)
    }
}
