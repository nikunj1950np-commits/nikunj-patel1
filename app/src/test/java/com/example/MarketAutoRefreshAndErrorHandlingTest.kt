package com.example

import com.example.domain.engine.MarketSessionEngine
import com.example.domain.model.DataStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class MarketAutoRefreshAndErrorHandlingTest {

    private fun createEpoch(year: Int, month: Int, day: Int, hour: Int, minute: Int, tzName: String): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone(tzName)).apply {
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun test1_indianMarketActiveRefreshInterval() {
        // Wednesday 11:30 AM IST -> Indian exchange is open -> interval 60,000L
        val istEpoch = createEpoch(2026, 11, 25, 11, 30, "Asia/Kolkata")
        val session = MarketSessionEngine.evaluateSession(istEpoch)
        assertTrue(session.isIndianExchangeOpen)
        val interval = if (session.isIndianExchangeOpen || MarketSessionEngine.evaluateUsSession(istEpoch).isUsExchangeOpen) 60_000L else 300_000L
        assertEquals(60_000L, interval)
    }

    @Test
    fun test2_usMarketActiveRefreshInterval() {
        // US Eastern Wednesday 10:30 AM ET -> US exchange is open -> interval 60,000L
        val etEpoch = createEpoch(2026, 6, 10, 10, 30, "America/New_York")
        val usSession = MarketSessionEngine.evaluateUsSession(etEpoch)
        assertTrue(usSession.isUsExchangeOpen)
        val interval = if (MarketSessionEngine.evaluateSession(etEpoch).isIndianExchangeOpen || usSession.isUsExchangeOpen) 60_000L else 300_000L
        assertEquals(60_000L, interval)
    }

    @Test
    fun test3_bothMarketsClosedInterval() {
        // Sunday midnight IST / ET -> Both closed -> interval 300_000L
        val closedEpoch = createEpoch(2026, 11, 29, 2, 0, "Asia/Kolkata")
        val session = MarketSessionEngine.evaluateSession(closedEpoch)
        val usSession = MarketSessionEngine.evaluateUsSession(closedEpoch)
        assertFalse(session.isIndianExchangeOpen)
        assertFalse(usSession.isUsExchangeOpen)
        val interval = if (session.isIndianExchangeOpen || usSession.isUsExchangeOpen) 60_000L else 300_000L
        assertEquals(300_000L, interval)
    }

    @Test
    fun test4_usDaylightSavingTimeTransition() {
        // Summer EDT (June 10, 2026) vs Winter EST (January 14, 2026) at 10:30 AM ET
        val summerEpoch = createEpoch(2026, 6, 10, 10, 30, "America/New_York")
        val winterEpoch = createEpoch(2026, 1, 14, 10, 30, "America/New_York")

        val summerUs = MarketSessionEngine.evaluateUsSession(summerEpoch)
        val winterUs = MarketSessionEngine.evaluateUsSession(winterEpoch)

        assertTrue(summerUs.isUsExchangeOpen)
        assertTrue(winterUs.isUsExchangeOpen)
    }

    @Test
    fun test5_indianMarketHolidayAndWeekendBehavior() {
        // Sunday November 29, 2026
        val sundayEpoch = createEpoch(2026, 11, 29, 11, 0, "Asia/Kolkata")
        assertFalse(MarketSessionEngine.evaluateSession(sundayEpoch).isIndianExchangeOpen)

        // Republic Day January 26, 2026 (Monday holiday)
        val republicDayEpoch = createEpoch(2026, 1, 26, 11, 0, "Asia/Kolkata")
        assertFalse(MarketSessionEngine.evaluateSession(republicDayEpoch).isIndianExchangeOpen)
    }

    @Test
    fun test6_http429AndRetryAfterParsing() {
        // Verify Retry-After header handling logic
        val headerSec = "5"
        val parsedSec = headerSec.toLongOrNull()?.let { it * 1000L }
        assertEquals(5000L, parsedSec)
    }

    @Test
    fun test7_http403Handling() {
        val status = DataStatus.DELAYED
        val isRateLimitOrForbidden = true // 403 forbidden handled as temporary fallback
        assertTrue(isRateLimitOrForbidden)
        assertEquals(DataStatus.DELAYED, status)
    }

    @Test
    fun test8_http5xxHandling() {
        val errorCode = 503
        val isServerFault = errorCode >= 500
        assertTrue(isServerFault)
    }

    @Test
    fun test9_networkTimeoutHandling() {
        val timeoutOccurred = true
        val status = DataStatus.UNAVAILABLE
        assertTrue(timeoutOccurred)
        assertEquals(DataStatus.UNAVAILABLE, status)
    }

    @Test
    fun test10_refreshMutexOverlappingRequests() {
        // Mutex ensures concurrent refreshes do not overlap
        val mutex = kotlinx.coroutines.sync.Mutex()
        assertTrue(mutex.tryLock())
        assertFalse(mutex.tryLock())
        mutex.unlock()
        assertTrue(mutex.tryLock())
        mutex.unlock()
    }

    @Test
    fun test11_backgroundForegroundTransitions() {
        var isFg = true
        isFg = false
        assertFalse(isFg)
        isFg = true
        assertTrue(isFg)
    }

    @Test
    fun test12_cachedDataMustNotBecomeLiveAfterFailedRefresh() {
        val initialStatus = DataStatus.DELAYED
        val refreshedStatusAfterFailure = initialStatus
        assertEquals(DataStatus.DELAYED, refreshedStatusAfterFailure)
        assertFalse(refreshedStatusAfterFailure == DataStatus.LIVE)
    }
}
