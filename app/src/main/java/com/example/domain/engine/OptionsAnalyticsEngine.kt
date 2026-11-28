package com.example.domain.engine

import com.example.domain.model.OptionChainStrikeRow
import com.example.domain.model.OptionGreeks
import com.example.domain.model.UnusualOiAlert
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Pure quantitative options analytics engine:
 * 1. Real Unusual OI & Volume spike detection strictly from actual options-chain rows.
 * 2. Black-Scholes Option Greeks (Delta, Gamma, Theta/day, Vega per 1% IV) computed ONLY
 *    when valid Spot, Strike, Expiry (> now), and IV (> 0) are available.
 *    Always explicitly labeled as Calculated (Black-Scholes), never exchange-provided.
 *    Never fabricates OI alerts, option prices, IV, or Greeks.
 */
object OptionsAnalyticsEngine {

    // India 91-day T-Bill / MIBOR proxy risk-free rate (6.8% annualized)
    const val DEFAULT_INDIA_RISK_FREE_RATE = 0.068
    const val CALCULATED_GREEKS_LABEL = "Calculated (Black-Scholes)"

    private val IST_TZ: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    /**
     * Parses an NSE expiry date string (e.g. "26-Nov-2026" or "2026-11-26") to time-to-expiry in years
     * relative to 15:30 IST on the expiry date. Returns null if unparseable or already expired.
     */
    fun parseNseExpiryToYears(
        expiryDateStr: String?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Double? {
        if (expiryDateStr.isNullOrBlank()) return null
        val trimmed = expiryDateStr.trim()
        val formats = listOf("dd-MMM-yyyy", "yyyy-MM-dd", "dd/MM/yyyy")
        for (pattern in formats) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = IST_TZ
                    isLenient = false
                }
                val parsed = fmt.parse(trimmed) ?: continue
                val cal = Calendar.getInstance(IST_TZ).apply {
                    time = parsed
                    set(Calendar.HOUR_OF_DAY, 15)
                    set(Calendar.MINUTE, 30)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val diffMs = cal.timeInMillis - nowEpochMs
                if (diffMs <= 0L) return null
                val years = diffMs.toDouble() / (365.0 * 24.0 * 3600.0 * 1000.0)
                return if (years.isFinite() && years > 1e-6) years else null
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return null
    }

    /**
     * Calculates European Black-Scholes Greeks strictly from valid inputs.
     * Returns null whenever any required input (Spot, Strike, TimeToExpiry, IV%) is missing,
     * non-finite, or outside realistic positive bounds — never estimates or fabricates Greeks.
     */
    fun calculateBlackScholesGreeks(
        spotPrice: Double?,
        strikePrice: Double,
        timeToExpiryYears: Double?,
        impliedVolatilityPct: Double?,
        isCall: Boolean,
        riskFreeRate: Double = DEFAULT_INDIA_RISK_FREE_RATE
    ): OptionGreeks? {
        if (spotPrice == null || timeToExpiryYears == null || impliedVolatilityPct == null) return null
        if (!spotPrice.isFinite() || !strikePrice.isFinite() || !timeToExpiryYears.isFinite() || !impliedVolatilityPct.isFinite() || !riskFreeRate.isFinite()) {
            return null
        }
        if (spotPrice <= 0.0 || strikePrice <= 0.0 || timeToExpiryYears <= 1e-6 || impliedVolatilityPct <= 0.0 || impliedVolatilityPct > 500.0) {
            return null
        }

        val sigma = impliedVolatilityPct / 100.0
        val sqrtT = sqrt(timeToExpiryYears)
        val sigmaSqrtT = sigma * sqrtT
        if (sigmaSqrtT <= 1e-9) return null

        val d1 = (ln(spotPrice / strikePrice) + (riskFreeRate + 0.5 * sigma * sigma) * timeToExpiryYears) / sigmaSqrtT
        val d2 = d1 - sigmaSqrtT

        val pdfD1 = standardNormalPdf(d1)
        val cdfD1 = standardNormalCdf(d1)
        val cdfD2 = standardNormalCdf(d2)
        val discount = exp(-riskFreeRate * timeToExpiryYears)

        val delta = if (isCall) cdfD1 else (cdfD1 - 1.0)
        val gamma = pdfD1 / (spotPrice * sigmaSqrtT)
        val vegaPer1Pct = (spotPrice * pdfD1 * sqrtT) / 100.0
        val rhoPer1PctRate = if (isCall) {
            (strikePrice * timeToExpiryYears * discount * cdfD2) / 100.0
        } else {
            (-strikePrice * timeToExpiryYears * discount * standardNormalCdf(-d2)) / 100.0
        }

        val annualTheta = if (isCall) {
            -(spotPrice * pdfD1 * sigma) / (2.0 * sqrtT) - riskFreeRate * strikePrice * discount * cdfD2
        } else {
            -(spotPrice * pdfD1 * sigma) / (2.0 * sqrtT) + riskFreeRate * strikePrice * discount * standardNormalCdf(-d2)
        }
        val thetaPerDay = annualTheta / 365.0

        if (!delta.isFinite() || !gamma.isFinite() || !thetaPerDay.isFinite() || !vegaPer1Pct.isFinite() || !rhoPer1PctRate.isFinite()) {
            return null
        }

        return OptionGreeks(
            delta = delta,
            gamma = gamma,
            thetaPerDay = thetaPerDay,
            vegaPer1PctIv = vegaPer1Pct,
            isCalculated = true,
            sourceLabel = CALCULATED_GREEKS_LABEL,
            riskFreeRatePct = riskFreeRate * 100.0,
            rhoPer1PctRate = rhoPer1PctRate
        )
    }

    /**
     * Enriches strike rows with calculated Black-Scholes Greeks ONLY where Spot, Strike, Expiry,
     * and the side's Implied Volatility are valid. Never overwrites exchange-provided Greeks.
     */
    fun attachCalculatedGreeks(
        rows: List<OptionChainStrikeRow>,
        spotPrice: Double?,
        expiryDateStr: String?,
        nowEpochMs: Long = System.currentTimeMillis(),
        riskFreeRate: Double = DEFAULT_INDIA_RISK_FREE_RATE
    ): List<OptionChainStrikeRow> {
        val tYears = parseNseExpiryToYears(expiryDateStr, nowEpochMs)
        if (spotPrice == null || spotPrice <= 0.0 || tYears == null) return rows
        return rows.map { row ->
            val ceGreeks = row.ceGreeks ?: calculateBlackScholesGreeks(
                spotPrice = spotPrice,
                strikePrice = row.strikePrice,
                timeToExpiryYears = tYears,
                impliedVolatilityPct = row.ceIv,
                isCall = true,
                riskFreeRate = riskFreeRate
            )
            val peGreeks = row.peGreeks ?: calculateBlackScholesGreeks(
                spotPrice = spotPrice,
                strikePrice = row.strikePrice,
                timeToExpiryYears = tYears,
                impliedVolatilityPct = row.peIv,
                isCall = false,
                riskFreeRate = riskFreeRate
            )
            row.copy(ceGreeks = ceGreeks, peGreeks = peGreeks)
        }
    }

    /**
     * Detects genuine Unusual OI Change and Unusual Volume Spikes across an options chain.
     * Uses median-anchored thresholds separately for OI change and Volume so small/illiquid
     * or empty chains never produce fabricated alerts.
     */
    fun detectUnusualOiAndVolumeSpikes(
        indexOrSymbolName: String,
        allRows: List<OptionChainStrikeRow>,
        candidateRows: List<OptionChainStrikeRow> = allRows,
        maxAlerts: Int = 8
    ): List<UnusualOiAlert> {
        if (allRows.size < 3 || candidateRows.isEmpty()) return emptyList()

        val absOiChanges = allRows.flatMap { r ->
            listOf(abs(r.ceChangeInOi ?: 0L), abs(r.peChangeInOi ?: 0L))
        }.filter { it > 0L }.sorted()

        val volumes = allRows.flatMap { r ->
            listOf(r.ceVolume ?: 0L, r.peVolume ?: 0L)
        }.filter { it > 0L }.sorted()

        val medianAbsChg = medianLong(absOiChanges)
        val avgAbsChg = absOiChanges.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val oiBaseline = maxOf(medianAbsChg.toDouble(), avgAbsChg)

        val medianVol = medianLong(volumes)
        val avgVol = volumes.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val volBaseline = maxOf(medianVol.toDouble(), avgVol)

        val alerts = mutableListOf<Pair<Double, UnusualOiAlert>>()

        fun evaluateSide(
            strike: Double,
            side: String,
            oi: Long?,
            chgOi: Long?,
            vol: Long?,
            buildup: com.example.domain.model.OptionBuildupType
        ) {
            val safeOi = (oi ?: 0L).coerceAtLeast(0L)
            val safeChg = chgOi ?: 0L
            val absChg = abs(safeChg)
            val safeVol = (vol ?: 0L).coerceAtLeast(0L)

            val oiRatio = if (oiBaseline > 0.0) absChg.toDouble() / oiBaseline else 0.0
            val volRatio = if (volBaseline > 0.0) safeVol.toDouble() / volBaseline else 0.0

            val isOiSpike = oiBaseline > 0.0 && absChg >= 5_000L && oiRatio >= 2.2
            val isVolSpike = volBaseline > 0.0 && safeVol >= 2_500L && volRatio >= 2.5 &&
                (safeOi == 0L || safeVol.toDouble() >= safeOi * 0.5)

            if (!isOiSpike && !isVolSpike) return

            val reasons = buildList {
                if (isOiSpike) {
                    val sign = if (safeChg >= 0) "+" else ""
                    add("OI Δ $sign$safeChg (${String.format(Locale.US, "%.1fx", oiRatio)} baseline)")
                }
                if (isVolSpike) {
                    add("Vol Spike $safeVol (${String.format(Locale.US, "%.1fx", volRatio)} baseline)")
                }
            }.joinToString(" • ")

            val score = maxOf(oiRatio, volRatio)
            val typeTag = when {
                isOiSpike && isVolSpike -> "OI_AND_VOLUME_SPIKE"
                isVolSpike -> "VOLUME_SPIKE"
                else -> "OI_SPIKE"
            }
            alerts += score to UnusualOiAlert(
                indexName = indexOrSymbolName,
                strikePrice = strike,
                side = side,
                changeInOi = safeChg,
                totalOi = safeOi,
                buildup = buildup,
                explanation = "${buildup.labelEn} — $reasons",
                volume = safeVol.takeIf { it > 0L },
                alertType = typeTag
            )
        }

        for (row in candidateRows) {
            if (!row.strikePrice.isFinite() || row.strikePrice <= 0.0) continue
            evaluateSide(row.strikePrice, "CE", row.ceOi, row.ceChangeInOi, row.ceVolume, row.ceBuildup)
            evaluateSide(row.strikePrice, "PE", row.peOi, row.peChangeInOi, row.peVolume, row.peBuildup)
        }

        return alerts
            .sortedByDescending { it.first }
            .map { it.second }
            .take(maxAlerts)
    }

    private fun medianLong(sorted: List<Long>): Long {
        if (sorted.isEmpty()) return 0L
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2L
    }

    private fun standardNormalPdf(x: Double): Double =
        exp(-0.5 * x * x) / sqrt(2.0 * PI)

    /**
     * Standard normal CDF using Abramowitz & Stegun formula 7.1.26 (max error < 1.5e-7).
     */
    internal fun standardNormalCdf(x: Double): Double =
        0.5 * (1.0 + erf(x / sqrt(2.0)))

    private fun erf(x: Double): Double {
        val sign = if (x < 0.0) -1.0 else 1.0
        val ax = abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
        return sign * y
    }
}
