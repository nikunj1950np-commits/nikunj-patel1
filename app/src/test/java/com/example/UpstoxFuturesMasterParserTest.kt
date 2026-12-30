package com.example

import com.example.data.remote.upstox.UpstoxFuturesMasterParser
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.GZIPOutputStream

class UpstoxFuturesMasterParserTest {

    private fun gz(json: String): ByteArrayInputStream {
        val bos = java.io.ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(json.toByteArray()) }
        return ByteArrayInputStream(bos.toByteArray())
    }

    @Test
    fun keepsOnlyFuturesOfRequestedSegmentAndSkipsBadRows() {
        val json = """[
          {"instrument_key":"MCX_FO|1","trading_symbol":"CRUDEOIL26JANFUT","segment":"MCX_FO","instrument_type":"FUT","expiry":1769000000000},
          {"instrument_key":"MCX_FO|2","trading_symbol":"CRUDEOIL26JANCE7000","segment":"MCX_FO","instrument_type":"CE","expiry":1769000000000},
          {"instrument_key":"NSE_EQ|3","trading_symbol":"RELIANCE","segment":"NSE_EQ","instrument_type":"EQ"},
          {"instrument_key":"MCX_FO|4","trading_symbol":"CRUDEOIL26FEBFUT","segment":"MCX_FO","instrument_type":"FUT","expiry":"1771000000"},
          {"instrument_key":"bad","trading_symbol":"CRUDEOIL26MARFUT","segment":"MCX_FO","instrument_type":"FUT","expiry":1772000000000}
        ]"""
        val rows = UpstoxFuturesMasterParser.parseFutures(gz(json), "MCX_FO")
        assertEquals(listOf("CRUDEOIL26JANFUT", "CRUDEOIL26FEBFUT"), rows.map { it.tradingSymbol })
        assertEquals(1769000000000L, rows[0].expiryEpochMs)
        assertEquals(1771000000000L, rows[1].expiryEpochMs)
    }
}
