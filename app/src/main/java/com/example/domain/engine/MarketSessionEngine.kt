package com.example.domain.engine

import com.example.domain.config.ClockSkew
import com.example.domain.model.DailyReportType
import com.example.domain.model.DataStatus
import com.example.domain.model.MarketSessionPhase
import com.example.domain.model.MarketSessionStatus
import com.example.domain.model.UsMarketSessionStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Automatic Indian Market Session Engine (IST — Asia/Kolkata) with Official NSE Holiday Calendar
 * AND Official US NYSE/NASDAQ Session Engine (America/New_York) with Official US Market Holidays
 * and Early-Close (1:00 PM ET) sessions.
 *
 * Guarantees:
 * - India (IST): Pre-Market (<09:15), Live (09:15–15:30), Post-Market (>15:30), Weekend, NSE Holiday.
 * - US (ET): Pre-Market (<09:30), Live (09:30–16:00 or 13:00 on early-close days), Post-Market, Weekend, NYSE/NASDAQ Holiday.
 * - Never marks closed, weekend, holiday, or delayed data as LIVE.
 */
object MarketSessionEngine {

    private val IST_TZ: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val US_EASTERN_TZ: TimeZone = TimeZone.getTimeZone("America/New_York")

    /**
     * Official NSE India Equity & Equity Derivatives Trading Holidays (2025–2027).
     * Key format: "yyyy-MM-dd"
     */
    val NSE_HOLIDAYS: Map<String, String> = mapOf(
        // 2025 NSE Holidays
        "2025-02-26" to "Mahashivratri",
        "2025-03-14" to "Holi",
        "2025-03-31" to "Id-Ul-Fitr (Ramzan Id)",
        "2025-04-10" to "Shri Mahavir Jayanti",
        "2025-04-14" to "Dr. Baba Saheb Ambedkar Jayanti",
        "2025-04-18" to "Good Friday",
        "2025-05-01" to "Maharashtra Day",
        "2025-08-15" to "Independence Day",
        "2025-08-27" to "Ganesh Chaturthi",
        "2025-10-02" to "Mahatma Gandhi Jayanti / Dussehra",
        "2025-10-21" to "Diwali Laxmi Pujan",
        "2025-10-22" to "Diwali Balipratipada",
        "2025-11-05" to "Prakash Gurpurb Sri Guru Nanak Dev",
        "2025-12-25" to "Christmas",
        // 2026 NSE Holidays
        "2026-01-26" to "Republic Day",
        "2026-03-03" to "Holi",
        "2026-03-26" to "Shri Ram Navami",
        "2026-03-31" to "Shri Mahavir Jayanti",
        "2026-04-03" to "Good Friday",
        "2026-04-14" to "Dr. Baba Saheb Ambedkar Jayanti",
        "2026-05-01" to "Maharashtra Day",
        "2026-05-28" to "Bakri Id",
        "2026-06-26" to "Muharram",
        "2026-09-14" to "Ganesh Chaturthi",
        "2026-10-02" to "Mahatma Gandhi Jayanti",
        "2026-10-20" to "Dussehra",
        "2026-11-10" to "Diwali Balipratipada",
        "2026-11-24" to "Prakash Gurpurb Sri Guru Nanak Dev",
        "2026-12-25" to "Christmas",
        // 2027 NSE Fixed National Holidays (lunar/regional holidays pending official 2027 NSE circular)
        "2027-01-26" to "Republic Day",
        "2027-03-22" to "Holi",
        "2027-03-26" to "Good Friday",
        "2027-04-14" to "Dr. Baba Saheb Ambedkar Jayanti",
        "2027-08-15" to "Independence Day",
        "2027-10-02" to "Mahatma Gandhi Jayanti",
        "2027-12-25" to "Christmas"
    )

    /**
     * Official NYSE & NASDAQ Full-Day Market Holidays (2025–2027).
     * Key format: "yyyy-MM-dd" in America/New_York.
     */
    val US_MARKET_HOLIDAYS: Map<String, String> = mapOf(
        // 2025 NYSE & NASDAQ Holidays
        "2025-01-01" to "New Year's Day",
        "2025-01-09" to "National Day of Mourning (Jimmy Carter)",
        "2025-01-20" to "Martin Luther King, Jr. Day",
        "2025-02-17" to "Washington's Birthday (Presidents' Day)",
        "2025-04-18" to "Good Friday",
        "2025-05-26" to "Memorial Day",
        "2025-06-19" to "Juneteenth National Independence Day",
        "2025-07-04" to "Independence Day",
        "2025-09-01" to "Labor Day",
        "2025-11-27" to "Thanksgiving Day",
        "2025-12-25" to "Christmas Day",
        // 2026 NYSE & NASDAQ Holidays
        "2026-01-01" to "New Year's Day",
        "2026-01-19" to "Martin Luther King, Jr. Day",
        "2026-02-16" to "Washington's Birthday (Presidents' Day)",
        "2026-04-03" to "Good Friday",
        "2026-05-25" to "Memorial Day",
        "2026-06-19" to "Juneteenth National Independence Day",
        "2026-07-03" to "Independence Day (Observed)",
        "2026-09-07" to "Labor Day",
        "2026-11-26" to "Thanksgiving Day",
        "2026-12-25" to "Christmas Day",
        // 2027 NYSE & NASDAQ Holidays
        "2027-01-01" to "New Year's Day",
        "2027-01-18" to "Martin Luther King, Jr. Day",
        "2027-02-15" to "Washington's Birthday (Presidents' Day)",
        "2027-03-26" to "Good Friday",
        "2027-05-31" to "Memorial Day",
        "2027-06-18" to "Juneteenth National Independence Day (Observed)",
        "2027-07-05" to "Independence Day (Observed)",
        "2027-09-06" to "Labor Day",
        "2027-11-25" to "Thanksgiving Day",
        "2027-12-24" to "Christmas Day (Observed)"
    )

    /**
     * Official NYSE & NASDAQ Early-Close Sessions (1:00 PM ET close).
     */
    val US_EARLY_CLOSE_DAYS: Map<String, String> = mapOf(
        "2025-07-03" to "Day Before Independence Day (1:00 PM ET Close)",
        "2025-11-28" to "Day After Thanksgiving (1:00 PM ET Close)",
        "2025-12-24" to "Christmas Eve (1:00 PM ET Close)",
        "2026-11-27" to "Day After Thanksgiving (1:00 PM ET Close)",
        "2026-12-24" to "Christmas Eve (1:00 PM ET Close)",
        "2027-11-26" to "Day After Thanksgiving (1:00 PM ET Close)"
    )

    fun evaluateSession(nowEpochMs: Long = System.currentTimeMillis()): MarketSessionStatus {
        val cal = Calendar.getInstance(IST_TZ).apply { timeInMillis = nowEpochMs }
        val dateKey = formatDateKey(cal, IST_TZ)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val minutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val istFormatted = formatIstDateTime(nowEpochMs)
        val usSession = evaluateUsSession(nowEpochMs)
        val usOpen = usSession.isUsExchangeOpen

        val holidayName = NSE_HOLIDAYS[dateKey]
        val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY

        val lastTradingDay = computeLastValidNseTradingDay(cal, includeToday = !isWeekend && holidayName == null && minutesOfDay >= 9 * 60 + 15)
        val nextTradingDay = computeNextValidNseTradingDay(cal, includeToday = !isWeekend && holidayName == null && minutesOfDay < 15 * 60 + 30)

        val lastDayLabel = formatReadableDay(lastTradingDay, IST_TZ)
        val nextDayLabel = formatReadableDay(nextTradingDay, IST_TZ)

        return when {
            isWeekend -> MarketSessionStatus(
                phase = MarketSessionPhase.WEEKEND,
                badgeLabelEn = "CLOSED",
                badgeLabelHi = "बंद",
                titleEn = "Weekend — Last Trading Day Report & Next Session Outlook",
                titleHi = "सप्ताहांत — पिछले सत्र की रिपोर्ट और अगला सत्र",
                subtitleEn = "NSE/BSE closed for weekend. Showing verified closing data from $lastDayLabel.",
                subtitleHi = "NSE/BSE सप्ताहांत पर बंद है। $lastDayLabel का सत्यापित क्लोजिंग डेटा दिखाया जा रहा है।",
                currentIstFormatted = istFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "$nextDayLabel • 09:15 IST",
                holidayName = if (dow == Calendar.SATURDAY) "Saturday" else "Sunday",
                isIndianExchangeOpen = false,
                isUsExchangeOpen = usOpen,
                shouldAutoRefreshLive = false,
                recommendedReportType = DailyReportType.CLOSING,
                usSession = usSession
            )

            holidayName != null -> MarketSessionStatus(
                phase = MarketSessionPhase.EXCHANGE_HOLIDAY,
                badgeLabelEn = "NSE HOLIDAY",
                badgeLabelHi = "NSE अवकाश",
                titleEn = "NSE Holiday ($holidayName) — Last Trading Day & Outlook",
                titleHi = "NSE अवकाश ($holidayName) — पिछला सत्र और आउटलुक",
                subtitleEn = "Indian exchanges closed for $holidayName. Showing verified close from $lastDayLabel.",
                subtitleHi = "$holidayName के कारण भारतीय बाजार बंद। $lastDayLabel का क्लोजिंग डेटा।",
                currentIstFormatted = istFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "$nextDayLabel • 09:15 IST",
                holidayName = holidayName,
                isIndianExchangeOpen = false,
                isUsExchangeOpen = usOpen,
                shouldAutoRefreshLive = false,
                recommendedReportType = DailyReportType.CLOSING,
                usSession = usSession
            )

            minutesOfDay < 9 * 60 + 15 -> MarketSessionStatus(
                phase = MarketSessionPhase.PRE_MARKET,
                badgeLabelEn = "PRE-MARKET",
                badgeLabelHi = "प्री-मार्केट",
                titleEn = "Pre-Market Analysis (Before 09:15 AM IST)",
                titleHi = "प्री-मार्केट विश्लेषण (सुबह 9:15 से पहले)",
                subtitleEn = "Global cues, US close, Crude & Pre-open setup ahead of 09:15 AM IST opening bell.",
                subtitleHi = "09:15 AM IST ओपनिंग से पहले ग्लोबल संकेत, यूएस क्लोज और प्री-ओपन तैयारी।",
                currentIstFormatted = istFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "Today • 09:15 IST",
                isIndianExchangeOpen = false,
                isUsExchangeOpen = usOpen,
                shouldAutoRefreshLive = minutesOfDay >= 8 * 60 + 45,
                recommendedReportType = DailyReportType.PRE_MARKET,
                usSession = usSession
            )

            minutesOfDay < 15 * 60 + 30 -> MarketSessionStatus(
                phase = MarketSessionPhase.LIVE_MARKET,
                badgeLabelEn = "LIVE MARKET",
                badgeLabelHi = "लाइव बाजार",
                titleEn = "Live Market & Intraday Monitoring (09:15–15:30 IST)",
                titleHi = "लाइव मार्केट और इंट्राडे मॉनिटरिंग (09:15–15:30 IST)",
                subtitleEn = "NSE/BSE active regular session. Auto-refreshing quotes, breadth, and intraday signals.",
                subtitleHi = "NSE/BSE नियमित सत्र सक्रिय। लाइव भाव, ब्रेड्थ और इंट्राडे सिग्नल अपडेट हो रहे हैं।",
                currentIstFormatted = istFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "Closes Today • 15:30 IST",
                isIndianExchangeOpen = true,
                isUsExchangeOpen = usOpen,
                shouldAutoRefreshLive = true,
                recommendedReportType = DailyReportType.INTRADAY,
                usSession = usSession
            )

            else -> MarketSessionStatus(
                phase = MarketSessionPhase.POST_MARKET,
                badgeLabelEn = "CLOSED",
                badgeLabelHi = "बंद (EOD)",
                titleEn = "Closing Report & Next Trading Session Outlook",
                titleHi = "क्लोजिंग रिपोर्ट और अगले सत्र का आउटलुक",
                subtitleEn = "NSE/BSE closed at 15:30 IST. Live polling paused — displaying verified EOD closing data.",
                subtitleHi = "NSE/BSE 15:30 IST पर बंद। लाइव पोलिंग बंद — सत्यापित EOD क्लोजिंग डेटा।",
                currentIstFormatted = istFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "$nextDayLabel • 09:15 IST",
                isIndianExchangeOpen = false,
                isUsExchangeOpen = usOpen,
                shouldAutoRefreshLive = false,
                recommendedReportType = DailyReportType.CLOSING,
                usSession = usSession
            )
        }
    }

    /**
     * Evaluates official NYSE & NASDAQ market session in America/New_York, respecting
     * weekends, full-day official holidays, and 1:00 PM ET early-close sessions.
     */
    fun evaluateUsSession(nowEpochMs: Long = System.currentTimeMillis()): UsMarketSessionStatus {
        val cal = Calendar.getInstance(US_EASTERN_TZ).apply { timeInMillis = nowEpochMs }
        val dateKey = formatDateKey(cal, US_EASTERN_TZ)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val etFormatted = formatUsEtDateTime(nowEpochMs)

        val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
        val holidayName = US_MARKET_HOLIDAYS[dateKey]
        val earlyCloseNote = US_EARLY_CLOSE_DAYS[dateKey]
        val closeMinutes = if (earlyCloseNote != null) 13 * 60 else 16 * 60

        val lastDay = computeLastValidUsTradingDay(cal, includeToday = !isWeekend && holidayName == null && mins >= 9 * 60 + 30)
        val nextDay = computeNextValidUsTradingDay(cal, includeToday = !isWeekend && holidayName == null && mins < closeMinutes)

        val lastDayLabel = formatReadableDay(lastDay, US_EASTERN_TZ)
        val nextDayLabel = formatReadableDay(nextDay, US_EASTERN_TZ)

        return when {
            isWeekend -> UsMarketSessionStatus(
                phase = MarketSessionPhase.WEEKEND,
                badgeLabel = "US CLOSED",
                currentEtFormatted = etFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "$nextDayLabel • 09:30 ET",
                holidayName = if (dow == Calendar.SATURDAY) "Saturday" else "Sunday",
                isEarlyCloseDay = false,
                isUsExchangeOpen = false
            )

            holidayName != null -> UsMarketSessionStatus(
                phase = MarketSessionPhase.EXCHANGE_HOLIDAY,
                badgeLabel = "US HOLIDAY",
                currentEtFormatted = etFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "$nextDayLabel • 09:30 ET",
                holidayName = holidayName,
                isEarlyCloseDay = false,
                isUsExchangeOpen = false
            )

            mins < 9 * 60 + 30 -> UsMarketSessionStatus(
                phase = MarketSessionPhase.PRE_MARKET,
                badgeLabel = "US PRE-MARKET",
                currentEtFormatted = etFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "Today • 09:30 ET",
                holidayName = earlyCloseNote,
                isEarlyCloseDay = earlyCloseNote != null,
                isUsExchangeOpen = false
            )

            mins <= closeMinutes -> UsMarketSessionStatus(
                phase = MarketSessionPhase.LIVE_MARKET,
                badgeLabel = if (earlyCloseNote != null) "US EARLY CLOSE" else "US LIVE",
                currentEtFormatted = etFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = if (earlyCloseNote != null) "Closes Today • 13:00 ET" else "Closes Today • 16:00 ET",
                holidayName = earlyCloseNote,
                isEarlyCloseDay = earlyCloseNote != null,
                isUsExchangeOpen = true
            )

            else -> UsMarketSessionStatus(
                phase = MarketSessionPhase.POST_MARKET,
                badgeLabel = "US CLOSED",
                currentEtFormatted = etFormatted,
                lastTradingDayLabel = lastDayLabel,
                nextTradingSessionLabel = "$nextDayLabel • 09:30 ET",
                holidayName = earlyCloseNote,
                isEarlyCloseDay = earlyCloseNote != null,
                isUsExchangeOpen = false
            )
        }
    }

    /**
     * Checks regular US NYSE/NASDAQ market session (9:30 AM – 4:00 PM ET, or 1:00 PM ET on early-close days),
     * strictly excluding weekends and official NYSE/NASDAQ holidays.
     */
    fun isUsExchangeOpen(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        return evaluateUsSession(nowEpochMs).isUsExchangeOpen
    }

    /**
     * Strict freshness guard: NEVER allow closed Indian/US exchange data to appear as LIVE.
     */
    fun sanitizeStatusForSymbol(
        symbol: String,
        rawStatus: DataStatus,
        nowEpochMs: Long = System.currentTimeMillis()
    ): DataStatus {
        if (rawStatus == DataStatus.UNAVAILABLE || rawStatus == DataStatus.HISTORICAL || rawStatus == DataStatus.DEMO) {
            return rawStatus
        }
        val isIndian = isIndianSymbol(symbol)
        val isOpen = if (isIndian) {
            evaluateSession(nowEpochMs).isIndianExchangeOpen
        } else {
            isUsExchangeOpen(nowEpochMs)
        }
        return if (!isOpen && (rawStatus == DataStatus.LIVE || rawStatus == DataStatus.REST_SNAPSHOT)) {
            DataStatus.EOD
        } else {
            rawStatus
        }
    }

    const val SIGNAL_MAX_STALENESS_MS = 15L * 60L * 1000L
    const val SWING_MAX_STALENESS_MS = 96L * 60L * 60L * 1000L // 96h covers weekend + holiday EOD close

    enum class DataFreshnessFailure(val reasonEn: String, val reasonHi: String) {
        UNAVAILABLE("LIVE DATA UNAVAILABLE", "लाइव डेटा अनुपलब्ध"),
        REST_SNAPSHOT("REST SNAPSHOT (Not WS LIVE)", "REST स्नैपशॉट (लाइव टिक नहीं)"),
        DELAYED("DELAYED DATA", "विलंबित डेटा"),
        EOD("EOD DATA", "ईओडी डेटा"),
        HISTORICAL("HISTORICAL DATA", "ऐतिहासिक डेटा"),
        DEMO("DEMO DATA", "डेमो डेटा"),
        MISSING_TIMESTAMP("MISSING TIMESTAMP", "टाइमस्टैम्प अनुपलब्ध"),
        FUTURE_TIMESTAMP("FUTURE TIMESTAMP", "भविष्य का टाइमस्टैम्प अमान्य"),
        STALE("STALE DATA (>15 min)", "पुराना डेटा (>15 मिनट)")
    }

    data class DataValidationResult(
        val isValid: Boolean,
        val effectiveStatus: DataStatus,
        val isEodSwing: Boolean = false,
        val failure: DataFreshnessFailure? = null,
        val failureReasonEn: String? = null,
        val failureReasonHi: String? = null
    )

    /**
     * Unified Intraday Signal Data Validation Policy:
     * - Strictly requires [DataStatus.LIVE]
     * - Strictly requires non-missing timestamp (> 0)
     * - Strictly rejects future timestamps (dataTimestampEpochMs > nowEpochMs)
     * - Strictly requires data age <= [maxAgeMs] (default 15 minutes)
     */
    fun validateIntradayData(
        dataStatus: DataStatus,
        dataTimestampEpochMs: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = SIGNAL_MAX_STALENESS_MS
    ): DataValidationResult {
        if (dataStatus != DataStatus.LIVE) {
            val failure = when (dataStatus) {
                DataStatus.UNAVAILABLE -> DataFreshnessFailure.UNAVAILABLE
                DataStatus.REST_SNAPSHOT -> DataFreshnessFailure.REST_SNAPSHOT
                DataStatus.STALE -> DataFreshnessFailure.STALE
                DataStatus.DELAYED -> DataFreshnessFailure.DELAYED
                DataStatus.EOD -> DataFreshnessFailure.EOD
                DataStatus.HISTORICAL -> DataFreshnessFailure.HISTORICAL
                DataStatus.DEMO -> DataFreshnessFailure.DEMO
                DataStatus.LIVE -> DataFreshnessFailure.UNAVAILABLE
            }
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = failure,
                failureReasonEn = failure.reasonEn,
                failureReasonHi = failure.reasonHi
            )
        }
        if (dataTimestampEpochMs <= 0L) {
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = DataFreshnessFailure.MISSING_TIMESTAMP,
                failureReasonEn = DataFreshnessFailure.MISSING_TIMESTAMP.reasonEn,
                failureReasonHi = DataFreshnessFailure.MISSING_TIMESTAMP.reasonHi
            )
        }
        if (dataTimestampEpochMs > nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) {
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = DataFreshnessFailure.FUTURE_TIMESTAMP,
                failureReasonEn = DataFreshnessFailure.FUTURE_TIMESTAMP.reasonEn,
                failureReasonHi = DataFreshnessFailure.FUTURE_TIMESTAMP.reasonHi
            )
        }
        if ((nowEpochMs - dataTimestampEpochMs) > maxAgeMs) {
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = DataFreshnessFailure.STALE,
                failureReasonEn = "STALE DATA (>15 min)",
                failureReasonHi = "पुराना डेटा (>15 मिनट)"
            )
        }
        return DataValidationResult(isValid = true, effectiveStatus = DataStatus.LIVE)
    }

    /**
     * Unified Swing / Positional Data Validation Policy:
     * - Accepts [DataStatus.LIVE] or verified [DataStatus.EOD] closing data within [maxAgeMs] (96h)
     * - Rejects DELAYED, UNAVAILABLE, HISTORICAL, DEMO, missing timestamps (<= 0), and future timestamps (> now)
     * - Marks EOD feeds with [DataValidationResult.isEodSwing] = true so callers explicitly label EOD/SWING analysis
     */
    fun validateSwingData(
        dataStatus: DataStatus,
        dataTimestampEpochMs: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = SWING_MAX_STALENESS_MS
    ): DataValidationResult {
        if (dataStatus != DataStatus.LIVE && dataStatus != DataStatus.EOD) {
            val failure = when (dataStatus) {
                DataStatus.UNAVAILABLE -> DataFreshnessFailure.UNAVAILABLE
                DataStatus.REST_SNAPSHOT -> DataFreshnessFailure.REST_SNAPSHOT
                DataStatus.STALE -> DataFreshnessFailure.STALE
                DataStatus.DELAYED -> DataFreshnessFailure.DELAYED
                DataStatus.HISTORICAL -> DataFreshnessFailure.HISTORICAL
                DataStatus.DEMO -> DataFreshnessFailure.DEMO
                else -> DataFreshnessFailure.UNAVAILABLE
            }
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = failure,
                failureReasonEn = failure.reasonEn,
                failureReasonHi = failure.reasonHi
            )
        }
        if (dataTimestampEpochMs <= 0L) {
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = DataFreshnessFailure.MISSING_TIMESTAMP,
                failureReasonEn = DataFreshnessFailure.MISSING_TIMESTAMP.reasonEn,
                failureReasonHi = DataFreshnessFailure.MISSING_TIMESTAMP.reasonHi
            )
        }
        if (dataTimestampEpochMs > nowEpochMs + ClockSkew.MAX_FUTURE_SKEW_MS) {
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = DataFreshnessFailure.FUTURE_TIMESTAMP,
                failureReasonEn = DataFreshnessFailure.FUTURE_TIMESTAMP.reasonEn,
                failureReasonHi = DataFreshnessFailure.FUTURE_TIMESTAMP.reasonHi
            )
        }
        if ((nowEpochMs - dataTimestampEpochMs) > maxAgeMs) {
            return DataValidationResult(
                isValid = false,
                effectiveStatus = dataStatus,
                failure = DataFreshnessFailure.STALE,
                failureReasonEn = "STALE DATA (>96h swing limit)",
                failureReasonHi = "पुराना डेटा (>96 घंटे स्विंग सीमा)"
            )
        }
        return DataValidationResult(
            isValid = true,
            effectiveStatus = dataStatus,
            isEodSwing = (dataStatus == DataStatus.EOD)
        )
    }

    /**
     * Strict trade-signal freshness gate: never confirm actionable BUY/SELL signals on
     * non-LIVE, zero/missing-timestamp, future-timestamp, or stale (>15m) market quotes.
     */
    fun isDataFreshForSignal(
        dataStatus: DataStatus,
        dataTimestampEpochMs: Long,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = SIGNAL_MAX_STALENESS_MS
    ): Boolean {
        return validateIntradayData(dataStatus, dataTimestampEpochMs, nowEpochMs, maxAgeMs).isValid
    }

    fun isIndianSymbol(symbol: String): Boolean {
        val u = symbol.uppercase(Locale.US)
        return u.endsWith(".NS") || u.endsWith(".BO") ||
            u.startsWith("^NSE") || u.startsWith("^BSE") || u.startsWith("^CNX") ||
            u == "^CRSLDX" || u == "^NSMIDCP" || u == "^INDIAVIX"
    }

    fun isValidNseTradingDay(cal: Calendar): Boolean {
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) return false
        return !NSE_HOLIDAYS.containsKey(formatDateKey(cal, IST_TZ))
    }

    fun isValidUsTradingDay(cal: Calendar): Boolean {
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) return false
        return !US_MARKET_HOLIDAYS.containsKey(formatDateKey(cal, US_EASTERN_TZ))
    }

    private fun computeLastValidNseTradingDay(base: Calendar, includeToday: Boolean): Calendar {
        val c = base.clone() as Calendar
        if (!includeToday) c.add(Calendar.DAY_OF_YEAR, -1)
        var guard = 0
        while (!isValidNseTradingDay(c) && guard < 15) {
            c.add(Calendar.DAY_OF_YEAR, -1)
            guard++
        }
        return c
    }

    private fun computeNextValidNseTradingDay(base: Calendar, includeToday: Boolean): Calendar {
        val c = base.clone() as Calendar
        if (!includeToday) c.add(Calendar.DAY_OF_YEAR, 1)
        var guard = 0
        while (!isValidNseTradingDay(c) && guard < 15) {
            c.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return c
    }

    private fun computeLastValidUsTradingDay(base: Calendar, includeToday: Boolean): Calendar {
        val c = base.clone() as Calendar
        if (!includeToday) c.add(Calendar.DAY_OF_YEAR, -1)
        var guard = 0
        while (!isValidUsTradingDay(c) && guard < 15) {
            c.add(Calendar.DAY_OF_YEAR, -1)
            guard++
        }
        return c
    }

    private fun computeNextValidUsTradingDay(base: Calendar, includeToday: Boolean): Calendar {
        val c = base.clone() as Calendar
        if (!includeToday) c.add(Calendar.DAY_OF_YEAR, 1)
        var guard = 0
        while (!isValidUsTradingDay(c) && guard < 15) {
            c.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return c
    }

    private fun formatDateKey(cal: Calendar, tz: TimeZone): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        return fmt.format(cal.time)
    }

    private fun formatReadableDay(cal: Calendar, tz: TimeZone): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy", Locale.US).apply { timeZone = tz }
        return fmt.format(cal.time)
    }

    fun formatIstDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        val fmt = SimpleDateFormat("dd MMM, hh:mm a 'IST'", Locale.US).apply { timeZone = IST_TZ }
        return fmt.format(Date(epochMs))
    }

    fun formatUsEtDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        val fmt = SimpleDateFormat("dd MMM, hh:mm a 'ET'", Locale.US).apply { timeZone = US_EASTERN_TZ }
        return fmt.format(Date(epochMs))
    }
}
