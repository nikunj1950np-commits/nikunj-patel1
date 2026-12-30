package com.example

import com.example.data.remote.FreePublicMarketDataProvider
import com.example.domain.model.DataStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Phase62EnforceUpstoxTest {

    private val provider = FreePublicMarketDataProvider()

    @Test
    fun testLegacyNseScrapingRemoved() = runBlocking {
        val bundle = provider.fetchNseDirectBundlePublic()
        assertNotNull(bundle)
        assertEquals(DataStatus.UNAVAILABLE, bundle!!.fiiDiiFlow.dataStatus)
        assertTrue(bundle.fiiDiiFlow.statusNote?.contains("Phase 6.2") == true)
        assertEquals(DataStatus.UNAVAILABLE, bundle.niftyDerivatives.dataStatus)
        assertEquals(DataStatus.UNAVAILABLE, bundle.bankNiftyDerivatives.dataStatus)
        assertEquals(DataStatus.UNAVAILABLE, bundle.finniftyDerivatives?.dataStatus)
    }

    @Test
    fun testOptionsChainReturnsUnavailable() = runBlocking {
        val optionChain = provider.fetchOptionsChainForSymbol("^NSEI", null)
        assertNotNull(optionChain)
        assertEquals(DataStatus.UNAVAILABLE, optionChain.dataStatus)
        assertTrue(optionChain.statusNote?.contains("Phase 6.2") == true)
        assertTrue(optionChain.strikeRows.isEmpty())
    }

    @Test
    fun testCoreIndicesReturnUnavailable() = runBlocking {
        val coreStage = provider.fetchCoreIndicesAndMacros()
        assertNotNull(coreStage)
        assertTrue(coreStage!!.indices.isNotEmpty())
        coreStage.indices.values.forEach { quote ->
            assertEquals(DataStatus.UNAVAILABLE, quote.dataStatus)
            assertNull(quote.price)
        }
    }
}
