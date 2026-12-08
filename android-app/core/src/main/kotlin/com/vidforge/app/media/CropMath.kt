package com.vidforge.app.media

import kotlin.math.abs

enum class CropHandle { MOVE, N, S, E, W, NE, NW, SE, SW }

object CropMath {
    const val MIN = 0.06f

    /**
     * Which handle is under a touch at fractional position (px, py)?
     * `tolX/tolY` are the touch slop expressed as fractions of the frame.
     */
    fun hit(c: CropRect, px: Float, py: Float, tolX: Float, tolY: Float): CropHandle? {
        val l = c.x; val t = c.y; val r = c.x + c.w; val b = c.y + c.h
        val nearL = abs(px - l) < tolX; val nearR = abs(px - r) < tolX
        val nearT = abs(py - t) < tolY; val nearB = abs(py - b) < tolY
        val inX = px > l - tolX && px < r + tolX
        val inY = py > t - tolY && py < b + tolY
        return when {
            nearL && nearT -> CropHandle.NW
            nearR && nearT -> CropHandle.NE
            nearL && nearB -> CropHandle.SW
            nearR && nearB -> CropHandle.SE
            nearT && inX -> CropHandle.N
            nearB && inX -> CropHandle.S
            nearL && inY -> CropHandle.W
            nearR && inY -> CropHandle.E
            px in l..r && py in t..b -> CropHandle.MOVE
            else -> null
        }
    }

    /**
     * Apply a drag of (dx, dy) fractions to the rect captured at drag start.
     * `ratio` is the locked aspect ratio expressed in fractional units (w/h of the fractions), or null for free.
     */
    fun drag(start: CropRect, handle: CropHandle, dx: Float, dy: Float, ratio: Float?): CropRect {
        if (handle == CropHandle.MOVE) {
            return CropRect((start.x + dx).coerceIn(0f, 1f - start.w), (start.y + dy).coerceIn(0f, 1f - start.h), start.w, start.h)
        }
        var l = start.x; var t = start.y; var r = start.x + start.w; var b = start.y + start.h
        val name = handle.name
        if ('W' in name) l = (l + dx).coerceIn(0f, r - MIN)
        if ('E' in name) r = (r + dx).coerceIn(l + MIN, 1f)
        if ('N' in name) t = (t + dy).coerceIn(0f, b - MIN)
        if ('S' in name) b = (b + dy).coerceIn(t + MIN, 1f)
        if (ratio == null) return CropRect(l, t, r - l, b - t)

        var w = r - l; var h = b - t
        when (handle) {
            CropHandle.N, CropHandle.S -> w = h * ratio
            CropHandle.E, CropHandle.W -> h = w / ratio
            else -> if (w / h > ratio) h = w / ratio else w = h * ratio
        }
        // fit inside the frame while keeping the ratio
        val maxW = when {
            'W' in name -> start.x + start.w
            'E' in name -> 1f - start.x
            else -> 1f
        }
        val maxH = when {
            'N' in name -> start.y + start.h
            'S' in name -> 1f - start.y
            else -> 1f
        }
        val k = minOf(1f, maxW / w, maxH / h)
        w *= k; h *= k
        if (w < MIN || h < MIN) return start
        val cx = start.x + start.w / 2; val cy = start.y + start.h / 2
        val nl = when { 'W' in name -> start.x + start.w - w; 'E' in name -> start.x; else -> cx - w / 2 }
        val nt = when { 'N' in name -> start.y + start.h - h; 'S' in name -> start.y; else -> cy - h / 2 }
        return CropRect(nl.coerceIn(0f, 1f - w), nt.coerceIn(0f, 1f - h), w, h)
    }

    /** Convert a pixel aspect ratio to the ratio of fractions for a W x H frame. */
    fun fracRatio(pixelRatio: Float, frameW: Int, frameH: Int) = pixelRatio * frameH / frameW
}
