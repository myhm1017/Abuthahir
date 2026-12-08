package com.vidforge.app

import com.vidforge.app.media.CropHandle
import com.vidforge.app.media.CropMath
import com.vidforge.app.media.CropRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    private val c = CropRect(0.2f, 0.2f, 0.5f, 0.5f)

    @Test fun hitTesting() {
        assertEquals(CropHandle.NW, CropMath.hit(c, 0.21f, 0.19f, 0.03f, 0.03f))
        assertEquals(CropHandle.SE, CropMath.hit(c, 0.7f, 0.7f, 0.03f, 0.03f))
        assertEquals(CropHandle.E, CropMath.hit(c, 0.71f, 0.45f, 0.03f, 0.03f))
        assertEquals(CropHandle.MOVE, CropMath.hit(c, 0.45f, 0.45f, 0.03f, 0.03f))
        assertEquals(null, CropMath.hit(c, 0.95f, 0.95f, 0.03f, 0.03f))
    }

    @Test fun moveIsClampedToFrame() {
        val m = CropMath.drag(c, CropHandle.MOVE, 0.9f, -0.9f, null)
        assertEquals(0.5f, m.x, 1e-6f); assertEquals(0f, m.y, 1e-6f); assertEquals(0.5f, m.w, 1e-6f)
    }

    @Test fun freeResizeFromCorner() {
        val r = CropMath.drag(c, CropHandle.SE, 0.1f, 0.2f, null)
        assertEquals(0.6f, r.w, 1e-6f); assertEquals(0.7f, r.h, 1e-6f); assertEquals(0.2f, r.x, 1e-6f)
        val l = CropMath.drag(c, CropHandle.W, -0.5f, 0f, null)
        assertEquals(0f, l.x, 1e-6f); assertEquals(0.7f, l.w, 1e-6f)
    }

    @Test fun lockedRatioIsKeptEvenWhenHittingEdges() {
        val ratio = CropMath.fracRatio(1f, 1920, 1080) // square in pixels
        val start = CropRect.centered(1f, 1920, 1080)
        for (h in CropHandle.entries.filter { it != CropHandle.MOVE }) {
            for ((dx, dy) in listOf(0.3f to 0.3f, -0.3f to -0.3f, 0.05f to -0.02f, -0.6f to 0.6f)) {
                val r = CropMath.drag(start, h, dx, dy, ratio)
                assertEquals("$h $dx $dy", ratio, r.w / r.h, 1e-3f)
                assertTrue("$h inside", r.x >= -1e-6f && r.y >= -1e-6f && r.x + r.w <= 1.00001f && r.y + r.h <= 1.00001f)
            }
        }
        val shrink = CropMath.drag(start, CropHandle.SE, -0.1f, -0.1f, ratio)
        assertTrue(shrink.w < start.w)
        assertEquals(start.x, shrink.x, 1e-6f); assertEquals(start.y, shrink.y, 1e-6f)
    }
}
