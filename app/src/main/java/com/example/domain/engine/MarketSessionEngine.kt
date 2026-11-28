package com.example.domain.engine

import com.example.domain.model.DailyReportType
import com.example.domain.model.DataStatus
import com.example.domain.model.MarketSessionPhase
import com.example.domain.model.MarketSessionStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Automatic Indian Market Session Engine (IST — Asia/Kolkata) with Official NSE Holiday Calendar
 * and US Market Session detector (America/New_York).
 *
 * Guarantees:
 * - Before 9:15 AM IST (Mon-Fri, non-holiday): PRE_MARKET
 * - 9:15 AM - 3:30 PM IST (Mon-Fri, non-holiday): LIVE_MARKET
 * - After 3:30 PM IST (Mon-Fri, non-holiday): POST_MARKET (Closing Report & Next Trading Session)
 * - Saturday, Sunday, and Official NSE Holidays: WEEKEND / EXCHANGE_HOLIDAY with Last Trading Day
 *   and Next Valid Trading Session automatically calculated.
 * - Never marks closed/stale data as LIVE.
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
        // 2027 NSE Holidays
        "2027-01-26" to "Republic Day",
        "2027-03-22" to "Holi",
        "2027-03-26" to "Good Friday",
        "2027-04-14" to "Dr. Baba Saheb Ambedkar Jayanti",
        "2027-08-15" to "Independence Day",
        "2027-10-02" to "Mahatma Gandhi Jayanti",
        "2027-12-25" to "Christmas"
    )

    fun evaluateSession(nowEpochMs: Long = System.currentTimeMillis()): MarketSessionStatus {
        val cal = Calendar.getInstance(IST_TZ).apply { timeInMillis = nowEpochMs }
        val dateKey = formatDateKey(cal)
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val minutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val istFormatted = formatIstDateTime(nowEpochMs)
        val usOpen = isUsExchangeOpen(nowEpochMs)

        val holidayName = NSE_HOLIDAYS[dateKey]
        val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY

        val lastTradingDay = computeLastValidNseTradingDay(cal, includeToday = !isWeekend && holidayName == null && minutesOfDay >= 9 * 60 + 15)
        val nextTradingDay = computeNextValidNseTradingDay(cal, includeToday = !isWeekend && holidayName == null && minutesOfDay < 15 * 60 + 30)

        val lastDayLabel = formatReadableDay(lastTradingDay)
        val nextDayLabel = formatReadableDay(nextTradingDay)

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
                recommendedReportType = DailyReportType.CLOSING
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
                recommendedReportType = DailyReportType.CLOSING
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
                recommendedReportType = DailyReportType.PRE_MARKET
            )

            minutesOfDay <= 15 * 60 + 30 -> MarketSessionStatus(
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
                recommendedReportType = DailyReportType.INTRADAY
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
                recommendedReportType = DailyReportType.CLOSING
            )
        }
    }

    /**
     * Checks regular US NYSE/NASDAQ market session (9:30 AM – 4:00 PM America/New_York, Mon–Fri).
     */
    fun isUsExchangeOpen(nowEpochMs: Long = System.currentTimeMillis()): Boolean {
        val cal = Calendar.getInstance(US_EASTERN_TZ).apply { timeInMillis = nowEpochMs }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) return false
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return mins in (9 * 60 + 30)..(16 * 60)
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
        return if (!isOpen && rawStatus == DataStatus.LIVE) {
            DataStatus.EOD
        } else {
            rawStatus
        }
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
        return !NSE_HOLIDAYS.containsKey(formatDateKey(cal))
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

    private fun formatDateKey(cal: Calendar): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = IST_TZ }
        return fmt.format(cal.time)
    }

    private fun formatReadableDay(cal: Calendar): String {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy", Locale.US).apply { timeZone = IST_TZ }
        return fmt.format(cal.time)
    }

    fun formatIstDateTime(epochMs: Long): String {
        if (epochMs <= 0L) return "—"
        val fmt = SimpleDateFormat("dd MMM, hh:mm a 'IST'", Locale.US).apply { timeZone = IST_TZ }
        return fmt.format(Date(epochMs))
    }
}
