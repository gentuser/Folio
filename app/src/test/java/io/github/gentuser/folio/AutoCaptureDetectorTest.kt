package io.github.gentuser.folio

import io.github.gentuser.folio.data.model.ScanCorner
import io.github.gentuser.folio.domain.AutoCaptureDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCaptureDetectorTest {
    private val quad = listOf(
        ScanCorner(0.15f, 0.10f), ScanCorner(0.85f, 0.10f),
        ScanCorner(0.85f, 0.90f), ScanCorner(0.15f, 0.90f)
    )

    private fun frame(
        corners: List<ScanCorner>? = quad,
        sharpness: Double = 30.0,
        area: Double = 0.56,
        at: Long
    ) = AutoCaptureDetector.FrameObservation(corners, sharpness, area, at)

    @Test
    fun `captures only after sustained stability`() {
        val d = AutoCaptureDetector()
        assertFalse(d.onFrame(frame(at = 0)).shouldCapture)
        assertFalse(d.onFrame(frame(at = 200)).shouldCapture)
        assertFalse(d.onFrame(frame(at = 400)).shouldCapture)
        assertFalse(d.onFrame(frame(at = 600)).shouldCapture)
        val decision = d.onFrame(frame(at = 700))
        assertTrue(decision.shouldCapture)
        assertEquals(AutoCaptureDetector.Status.TRIGGERED, decision.status)
    }

    @Test
    fun `drift restarts stability window`() {
        val d = AutoCaptureDetector()
        d.onFrame(frame(at = 0))
        d.onFrame(frame(at = 300))
        val moved = quad.map { it.copy(x = it.x + 0.05f) }
        val decision = d.onFrame(frame(corners = moved, at = 500))
        assertFalse(decision.shouldCapture)
        assertEquals(AutoCaptureDetector.Status.DETECTING, decision.status)
        assertFalse(d.onFrame(frame(corners = moved, at = 1100)).shouldCapture)
        assertTrue(d.onFrame(frame(corners = moved, at = 1300)).shouldCapture)
    }

    @Test
    fun `blurry or undetected frame breaks stability`() {
        val d = AutoCaptureDetector()
        d.onFrame(frame(at = 0))
        assertFalse(d.onFrame(frame(sharpness = 2.0, at = 400)).shouldCapture)
        assertFalse(d.onFrame(frame(at = 900)).shouldCapture)
        assertFalse(d.onFrame(frame(corners = null, area = 0.0, at = 1000)).shouldCapture)
        assertFalse(d.onFrame(frame(at = 1800)).shouldCapture)
        assertTrue(d.onFrame(frame(at = 2500)).shouldCapture)
    }

    @Test
    fun `small quad never triggers`() {
        val d = AutoCaptureDetector()
        repeat(10) { assertFalse(d.onFrame(frame(area = 0.30, at = it * 200L)).shouldCapture) }
    }

    @Test
    fun `cooldown blocks immediate retrigger`() {
        val d = AutoCaptureDetector()
        var triggered = false
        for (i in 0..10) triggered = d.onFrame(frame(at = i * 200L)).shouldCapture || triggered
        assertTrue(triggered)
        // During cooldown, even a stable sheet must not fire again.
        assertFalse(d.onFrame(frame(at = 2200)).shouldCapture)
        assertFalse(d.onFrame(frame(at = 3000)).shouldCapture)
    }

    @Test
    fun `reset clears pending stability`() {
        val d = AutoCaptureDetector()
        d.onFrame(frame(at = 0))
        d.onFrame(frame(at = 500))
        d.reset()
        assertFalse(d.onFrame(frame(at = 600)).shouldCapture)
        assertTrue(d.onFrame(frame(at = 1400)).shouldCapture)
    }

    @Test
    fun `quadArea of unit square is one`() {
        val square = listOf(
            ScanCorner(0f, 0f), ScanCorner(1f, 0f),
            ScanCorner(1f, 1f), ScanCorner(0f, 1f)
        )
        assertEquals(1.0, AutoCaptureDetector.quadArea(square), 1e-9)
    }
}
