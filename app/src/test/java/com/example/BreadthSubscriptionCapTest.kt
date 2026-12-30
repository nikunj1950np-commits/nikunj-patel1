package com.example

import com.example.domain.engine.NseUniverseRegistry
import com.example.domain.model.MarketUniverse
import com.example.ui.viewmodel.MarketTerminalViewModel
import org.junit.Assert.assertTrue
import org.junit.Test

class BreadthSubscriptionCapTest {

    @Test
    fun breadthCapCoversEveryNifty50Constituent() {
        val constituents = NseUniverseRegistry.symbolsForUniverse(MarketUniverse.NIFTY_50).distinct()
        assertTrue(
            "NIFTY 50 has ${constituents.size} constituents but breadth cap is ${MarketTerminalViewModel.MAX_BREADTH_SUBSCRIPTIONS}",
            MarketTerminalViewModel.MAX_BREADTH_SUBSCRIPTIONS >= constituents.size
        )
    }
}
