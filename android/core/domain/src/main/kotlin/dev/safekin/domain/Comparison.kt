package dev.safekin.domain

import java.time.LocalDate

data class Coverage(val days: Int, val median: Double?, val requested: Int = days)

data class Comparison(val earlier: Coverage, val recent: Coverage, val compatible: Boolean = true) {
    val difference =
        if (compatible) recent.median?.let { r -> earlier.median?.let { r - it } } else null
    val percent = earlier.median?.takeIf { it > 0 }?.let { difference?.times(100)?.div(it) }
}

fun compare(days: List<Int?>): Comparison {
    require(days.size == 35 && days.all { it == null || it >= 0 })
    val start = LocalDate.ofEpochDay(0)
    val rows = days.mapIndexed { index, count ->
        Day(start.plusDays(index.toLong()), Metric.STEPS, count?.toLong(), setOf("same"))
    }
    return comparePeriods(rows.take(28), rows.takeLast(7))
}
