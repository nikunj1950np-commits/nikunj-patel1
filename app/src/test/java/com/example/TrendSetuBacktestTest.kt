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

    private fun premiumReport(dir: String, data: B.Data): String {
        val file = File(dir, "opt.csv")
        if (!file.exists()) return "\nOption premium backtest: no option data"
        val chain = HashMap<B.Contract, MutableList<B.Quote>>()
        file.forEachLine { line ->
            val c = line.split(",")
            chain.getOrPut(B.Contract(c[0].toLong(), c[1].toInt(), c[2] == "CE")) { mutableListOf() }
                .add(B.Quote(c[3].toLong(), c[4].toDouble(), c[5].toDouble(), c[6].toDouble(), c[7].toDouble()))
        }
        chain.values.forEach { quotes -> quotes.sortBy { it.time } }
        val normal = B.premiumExit(chain)
        val wide = B.premiumExit(chain, stopFraction = 0.75, targetFraction = 1.50)
        val variants = listOf(
            Triple("Current", B.trendSetu, normal),
            Triple("Morning only (before 11:15)", B.trendSetuWith(lastEntryMin = 11 * 60 + 15), normal),
            Triple("ADX above 25", B.trendSetuWith(adxMin = 25.0), normal),
            Triple("SL 25% target 50%", B.trendSetu, wide),
            Triple("Simple Rules", B.simpleRules, normal)
        )
        // 1 November 2026, 00:00 IST
        val cut = 1_793_471_400L
        return variants.joinToString("") { (name, strategy, model) ->
            val trades = B.run(data, strategy, model)
            "\nOPTION PREMIUM " + B.report(name, data, trades, model) + " || " + B.split(data, trades, cut)
        } + "\nATM option, cost 2 rupees per unit; points are premium rupees. SL 20% and target 40% unless named."
    }

    @Test
    fun premiumStopFillsAtGapOpen() {
        val start = 1_798_694_700L
        val spot = listOf(
            OhlcvBar(start - 180, 25_000.0, 25_001.0, 24_999.0, 25_000.0, 0),
            OhlcvBar(start, 25_000.0, 25_001.0, 24_999.0, 25_000.0, 0),
            OhlcvBar(start + 180, 25_000.0, 25_001.0, 24_999.0, 25_000.0, 0)
        )
        val data = B.Data(spot, emptyList(), emptyList(), emptyList(), emptyList())
        val quotes = listOf(B.Quote(start, 100.0, 101.0, 95.0, 100.0), B.Quote(start + 180, 70.0, 75.0, 60.0, 65.0))
        val model = B.premiumExit(mapOf(B.Contract((start + 19_800) / 86_400 + 5, 25_000, true) to quotes))
        assertEquals(-32.0, model.exit(data, 1, true)!!.points, 0.001)
        assertEquals(null, model.exit(data, 1, false))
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
            "The two lines above are index points: option theta and IV are not included."
        ).joinToString("\n") + premiumReport(dir!!, data)
        println(text)
        File(dir!!, "report.txt").writeText(text + "\n")
    }
}
