package com.example.temupikmin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GrowthTest {
    @Test
    fun stagesStartAtEachThreshold() {
        assertEquals(0, Growth.stage(0))
        assertEquals(0, Growth.stage(999))
        assertEquals(1, Growth.stage(1_000))
        assertEquals(2, Growth.stage(5_000))
        assertEquals(3, Growth.stage(15_000))
        assertEquals(4, Growth.stage(40_000))
        assertEquals(4, Growth.stage(1_000_000))
    }

    @Test
    fun negativeTotalsStayAtTheFirstStage() {
        assertEquals(0, Growth.stage(-500))
    }

    @Test
    fun toNextCountsDownToTheNextThreshold() {
        assertEquals(1.0, Growth.toNext(0)!!, 1e-9)
        assertEquals(2.5, Growth.toNext(2_500)!!, 1e-9)
        assertEquals(25.0, Growth.toNext(15_000)!!, 1e-9)
        assertNull(Growth.toNext(40_000))
    }

    @Test
    fun progressIsTheFractionOfTheCurrentStage() {
        assertEquals(0f, Growth.progress(0), 1e-6f)
        assertEquals(0.5f, Growth.progress(500), 1e-6f)
        assertEquals(0.25f, Growth.progress(2_000), 1e-6f)
        assertEquals(0f, Growth.progress(5_000), 1e-6f)
        assertEquals(1f, Growth.progress(40_000), 1e-6f)
        assertEquals(1f, Growth.progress(99_000), 1e-6f)
    }

    @Test
    fun everyStageHasAName() {
        assertEquals(Growth.STAGES, Growth.THRESHOLD_KG.size)
        assertEquals(Growth.STAGES, Growth.NAMES.size)
    }
}
