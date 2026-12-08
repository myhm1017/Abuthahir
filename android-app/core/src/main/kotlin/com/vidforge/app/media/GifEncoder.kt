package com.vidforge.app.media

import java.io.OutputStream

/**
 * Small, dependency-free animated GIF encoder.
 *
 * Each frame gets its own 256-colour palette (median cut on a 15-bit histogram),
 * light ordered dithering to avoid banding, and standard GIF LZW compression.
 * Pixels are ARGB ints (Android `Bitmap.getPixels` layout).
 */
class GifEncoder(
    private val out: OutputStream,
    private val width: Int,
    private val height: Int,
    private val delayCs: Int,
) {
    private var started = false

    fun addFrame(argb: IntArray) {
        require(argb.size >= width * height) { "frame too small" }
        if (!started) writeHeader()
        val (palette, indices) = Quantizer.quantize(argb, width, height)
        // Graphic control extension: disposal = keep, delay
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x04))
        writeShort(delayCs)
        out.write(byteArrayOf(0, 0))
        // Image descriptor with a 256-entry local colour table
        out.write(0x2C)
        writeShort(0); writeShort(0); writeShort(width); writeShort(height)
        out.write(0x87)
        val table = ByteArray(256 * 3)
        for (i in 0 until 256) {
            val c = if (i < palette.size) palette[i] else 0
            table[i * 3] = (c shr 16 and 0xFF).toByte()
            table[i * 3 + 1] = (c shr 8 and 0xFF).toByte()
            table[i * 3 + 2] = (c and 0xFF).toByte()
        }
        out.write(table)
        LzwEncoder(indices).encode(out)
    }

    fun finish() {
        if (!started) writeHeader()
        out.write(0x3B)
        out.flush()
    }

    private fun writeHeader() {
        started = true
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShort(width); writeShort(height)
        out.write(byteArrayOf(0x70, 0, 0)) // no global colour table
        // Loop forever (NETSCAPE2.0 application extension)
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(3, 1, 0, 0, 0))
    }

    private fun writeShort(v: Int) {
        out.write(v and 0xFF)
        out.write(v shr 8 and 0xFF)
    }
}

internal object Quantizer {
    private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    private fun bin(r: Int, g: Int, b: Int) = (r shr 3 shl 10) or (g shr 3 shl 5) or (b shr 3)

    /** Returns (palette RGB ints, palette index per pixel). */
    fun quantize(argb: IntArray, w: Int, h: Int): Pair<IntArray, ByteArray> {
        val n = w * h
        val hist = IntArray(32768)
        for (i in 0 until n) {
            val c = argb[i]
            hist[bin(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)]++
        }
        val palette = medianCut(hist, 256)
        val lut = IntArray(32768) { -1 }
        val idx = ByteArray(n)
        // Dither amplitude in 0..255 units; smaller when the palette is small (flat images).
        val amp = if (palette.size < 64) 0 else 10
        var p = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = argb[p]
                val d = if (amp == 0) 0 else (BAYER[(y and 3) * 4 + (x and 3)] - 7) * amp / 8
                val r = ((c shr 16 and 0xFF) + d).coerceIn(0, 255)
                val g = ((c shr 8 and 0xFF) + d).coerceIn(0, 255)
                val b = ((c and 0xFF) + d).coerceIn(0, 255)
                val k = bin(r, g, b)
                var pi = lut[k]
                if (pi < 0) {
                    pi = nearest(palette, (k shr 10 shl 3) + 4, (k shr 5 and 31 shl 3) + 4, (k and 31 shl 3) + 4)
                    lut[k] = pi
                }
                idx[p] = pi.toByte()
                p++
            }
        }
        return palette to idx
    }

    private fun nearest(pal: IntArray, r: Int, g: Int, b: Int): Int {
        var best = 0
        var bestD = Int.MAX_VALUE
        for (i in pal.indices) {
            val c = pal[i]
            val dr = (c shr 16 and 0xFF) - r
            val dg = (c shr 8 and 0xFF) - g
            val db = (c and 0xFF) - b
            val dist = dr * dr * 3 + dg * dg * 4 + db * db * 2
            if (dist < bestD) { bestD = dist; best = i }
        }
        return best
    }

    private class Box(val lo: Int, val hi: Int, val count: Long)

    private fun medianCut(hist: IntArray, maxColors: Int): IntArray {
        var used = 0
        for (v in hist) if (v > 0) used++
        val bins = IntArray(used)
        var j = 0
        for (i in hist.indices) if (hist[i] > 0) bins[j++] = i
        if (used <= maxColors) {
            return IntArray(used) { (bins[it] shr 10 shl 19) or (bins[it] shr 5 and 31 shl 11) or (bins[it] and 31 shl 3) or 0x040404 }
        }
        val boxes = ArrayList<Box>()
        boxes += Box(0, used, bins.sumOf { hist[it].toLong() })
        while (boxes.size < maxColors) {
            // split the box with the most pixels that still has more than one colour
            var bi = -1
            var bestScore = -1L
            for (i in boxes.indices) {
                val bx = boxes[i]
                if (bx.hi - bx.lo > 1 && bx.count > bestScore) { bestScore = bx.count; bi = i }
            }
            if (bi < 0) break
            val box = boxes.removeAt(bi)
            val shift = longestAxisShift(bins, box)
            sortRange(bins, box.lo, box.hi, shift)
            val half = box.count / 2
            var acc = 0L
            var mid = box.lo
            while (mid < box.hi - 1) {
                acc += hist[bins[mid]]
                mid++
                if (acc >= half) break
            }
            val leftCount = (box.lo until mid).sumOf { hist[bins[it]].toLong() }
            boxes += Box(box.lo, mid, leftCount)
            boxes += Box(mid, box.hi, box.count - leftCount)
        }
        return IntArray(boxes.size) { i ->
            val bx = boxes[i]
            var r = 0L; var g = 0L; var b = 0L; var c = 0L
            for (k in bx.lo until bx.hi) {
                val v = bins[k]
                val wgt = hist[v].toLong()
                r += ((v shr 10 shl 3) + 4) * wgt
                g += ((v shr 5 and 31 shl 3) + 4) * wgt
                b += ((v and 31 shl 3) + 4) * wgt
                c += wgt
            }
            if (c == 0L) 0 else ((r / c).toInt() shl 16) or ((g / c).toInt() shl 8) or (b / c).toInt()
        }
    }

    private fun longestAxisShift(bins: IntArray, box: Box): Int {
        var rMin = 31; var rMax = 0; var gMin = 31; var gMax = 0; var bMin = 31; var bMax = 0
        for (k in box.lo until box.hi) {
            val v = bins[k]
            val r = v shr 10; val g = v shr 5 and 31; val b = v and 31
            if (r < rMin) rMin = r; if (r > rMax) rMax = r
            if (g < gMin) gMin = g; if (g > gMax) gMax = g
            if (b < bMin) bMin = b; if (b > bMax) bMax = b
        }
        val rr = rMax - rMin; val gr = gMax - gMin; val br = bMax - bMin
        return when {
            gr >= rr && gr >= br -> 5
            rr >= br -> 10
            else -> 0
        }
    }

    private fun sortRange(bins: IntArray, lo: Int, hi: Int, shift: Int) {
        val keys = LongArray(hi - lo) { ((bins[lo + it] shr shift and 31).toLong() shl 32) or bins[lo + it].toLong() }
        keys.sort()
        for (i in keys.indices) bins[lo + i] = (keys[i] and 0xFFFFFFFFL).toInt()
    }
}

/** GIF flavoured LZW (variable code size, LSB-first, 255-byte sub-blocks). */
internal class LzwEncoder(private val pixels: ByteArray) {
    private val minCodeSize = 8
    private val clearCode = 1 shl minCodeSize
    private val eoiCode = clearCode + 1
    private val table = IntArray(1 shl 20)
    private var nextCode = eoiCode + 1
    private var codeSize = minCodeSize + 1
    private var maxCode = (1 shl codeSize) - 1
    private var resetPending = false

    private val block = ByteArray(255)
    private var blockLen = 0
    private var bitBuf = 0
    private var bitCount = 0
    private lateinit var out: OutputStream

    fun encode(os: OutputStream) {
        out = os
        out.write(minCodeSize)
        emit(clearCode)
        if (pixels.isEmpty()) {
            emit(eoiCode); flushBits(); out.write(0); return
        }
        var prefix = pixels[0].toInt() and 0xFF
        for (i in 1 until pixels.size) {
            val k = pixels[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            val code = table[key] - 1
            if (code >= 0) {
                prefix = code
                continue
            }
            emit(prefix)
            if (nextCode < 4096) {
                table[key] = nextCode + 1
                nextCode++
            } else {
                // table full: write a clear code (at the current width), then restart at 9 bits
                java.util.Arrays.fill(table, 0)
                nextCode = eoiCode + 1
                resetPending = true
                emit(clearCode)
            }
            prefix = k
        }
        emit(prefix)
        emit(eoiCode)
        flushBits()
        out.write(0) // block terminator
    }

    private fun emit(code: Int) {
        bitBuf = bitBuf or (code shl bitCount)
        bitCount += codeSize
        while (bitCount >= 8) {
            writeByte(bitBuf and 0xFF)
            bitBuf = bitBuf ushr 8
            bitCount -= 8
        }
        if (resetPending) {
            codeSize = minCodeSize + 1
            maxCode = (1 shl codeSize) - 1
            resetPending = false
        } else if (nextCode > maxCode && codeSize < 12) {
            codeSize++
            maxCode = (1 shl codeSize) - 1
        }
    }

    private fun flushBits() {
        if (bitCount > 0) writeByte(bitBuf and 0xFF)
        bitBuf = 0; bitCount = 0
        if (blockLen > 0) {
            out.write(blockLen); out.write(block, 0, blockLen); blockLen = 0
        }
    }

    private fun writeByte(b: Int) {
        block[blockLen++] = b.toByte()
        if (blockLen == 255) {
            out.write(255); out.write(block, 0, 255); blockLen = 0
        }
    }
}
