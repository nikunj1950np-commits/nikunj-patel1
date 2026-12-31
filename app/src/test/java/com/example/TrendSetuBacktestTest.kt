package com.example

import com.example.backtest.TrendSetuBacktest as B
import com.example.domain.engine.OhlcvBar
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class TrendSetuBacktestTest {

    private fun bar(i: Int, high: Double, low: Double, close: Double) =
        OhlcvBar(1_798_694_700L + i * 180L, 100.0, high, low, close, 0)

    @Test
    fun stopCountsFirstWhenOneBarTouchesBoth() {
        assertEquals(-52.0, B.exitPoints(listOf(bar(0, 250.0, 0.0, 100.0)), 0, true).first, 0.001)
    }

    @Test
    fun targetAndPutDirection() {
        val bars = listOf(bar(0, 110.0, 90.0, 100.0), bar(1, 105.0, 0.0, 5.0))
        assertEquals(92.0, B.exitPoints(bars, 0, false).first, 0.001)
    }

    @Test
    fun expiryMovesToMondayWhenTuesdayIsHoliday() {
        // Epoch day 5 is a Tuesday; days 11 (Monday) and 13 follow, with Tuesday 12 missing.
        assertEquals(setOf(5L, 11L), B.expiryDays(listOf(4L, 5L, 11L)))
    }

    /** Runs only when TRENDSETU_DATA points to the CSV folder written by trendsetu_fetch.py. */
    @Test
    fun report() {
        val dir = System.getenv("TRENDSETU_DATA")
        assumeTrue(!dir.isNullOrBlank() && File(dir, "fut5.csv").exists())
        fun load(name: String) = File(dir!!, name).readLines().map { line ->
            val c = line.split(",")
            OhlcvBar(c[0].toLong(), c[1].toDouble(), c[2].toDouble(), c[3].toDouble(), c[4].toDouble(), c[5].toLong())
        }
        val data = B.Data(load("spot3.csv"), load("spot5.csv"), load("spot15.csv"), load("fut5.csv"), load("day.csv"))
        val days = data.fut5.map { java.time.Instant.ofEpochSecond(it.timestampSec + 19_800).toString().take(10) }.distinct()
        val text = listOf(
            "Period ${days.first()} to ${days.last()}, ${days.size} trading days",
            B.report("TrendSetu", data, B.run(data, B.trendSetu)),
            B.report("Simple Rules", data, B.run(data, B.simpleRules)),
            "Index points only: option theta and IV are not included."
        ).joinToString("\n")
        println(text)
        File(dir!!, "report.txt").writeText(text + "\n")
    }
}
