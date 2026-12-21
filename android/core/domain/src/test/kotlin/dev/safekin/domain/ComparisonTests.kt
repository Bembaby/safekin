package dev.safekin.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComparisonTests {
    @Test
    fun coverageAndZero() {
        val days = MutableList<Int?>(35) { if (it < 28) 5200 else 3900 }
        for (i in 0..7) days[i] = null
        days[28] = null
        days[29] = null
        assertEquals(-25.0, compare(days).percent!!, 0.001)
        days[30] = null
        assertNull(compare(days).difference)
        days[30] = 0
        assertEquals(5, compare(days).recent.days)
        days[8] = null
        assertNull(compare(days).percent)
        assertEquals(3900.0, compare(days).recent.median!!, 0.001)
        assertNull(compare(List(35) { 0 }).percent)
    }

    @Test
    fun sortedMedian() {
        val example = List(28) { 5200 } + listOf(4100, 3600, 4000, null, 5100, 3200, 3800)
        assertEquals(3900.0, compare(example).recent.median!!, 0.001)
        assertEquals(-1300.0, compare(example).difference!!, 0.001)
    }
}
