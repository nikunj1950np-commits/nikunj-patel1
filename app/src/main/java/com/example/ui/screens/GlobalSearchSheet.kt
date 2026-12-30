package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.GlobalMarketRegion
import com.example.domain.model.GlobalSearchSuggestion
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldBg
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SaffronAmber
import com.example.ui.theme.SaffronAmberBg
import com.example.ui.theme.SlateCard
import com.example.ui.theme.TelemetryCyan
import com.example.ui.theme.TelemetryCyanBg
import com.example.ui.viewmodel.TerminalUiState

/**
 * Universal Global Stock Search Overlay — searches NSE/BSE Indian stocks, NIFTY/F&O stocks,
 * US stocks (NASDAQ/NYSE like NVDA, AAPL, TSLA, MSFT), ETFs, and major indices via curated local registry.
 */
@Composable
fun GlobalSearchScreen(
    state: TerminalUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectSymbol: (String) -> Unit
) {
    BackHandler(onBack = onBack)
    val isHindi = state.language == AppLanguage.HI
    var selectedRegion by remember { mutableStateOf(GlobalMarketRegion.ALL) }

    val filteredResults = remember(state.globalSearchResults, selectedRegion) {
        if (selectedRegion == GlobalMarketRegion.ALL) {
            state.globalSearchResults
        } else {
            state.globalSearchResults.filter { it.region == selectedRegion }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
            .testTag("global_search_screen")
    ) {
        // Header with Back + Global Search Input
        Surface(
            color = CarbonSurface,
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("global_search_back_btn")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TelemetryCyan
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isHindi) "ग्लोबल स्टॉक सर्च (भारत + यूएस + ETF)" else "Global Stock Search (India • US • ETFs)",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "NSE/BSE • F&O • NASDAQ • NYSE • Major Indices",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                    if (state.isSearchingGlobal) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = TelemetryCyan
                        )
                    }
                }

                OutlinedTextField(
                    value = state.globalSearchQuery,
                    onValueChange = onQueryChange,
                    placeholder = {
                        Text("Search RELIANCE, HDFCBANK, NVDA, AAPL, TSLA, NIFTY...")
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = TelemetryCyan)
                    },
                    trailingIcon = {
                        if (state.globalSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search", tint = SaffronAmber)
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TelemetryCyan,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = ObsidianCanvas,
                        unfocusedContainerColor = ObsidianCanvas
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("global_search_input")
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(GlobalMarketRegion.entries) { region ->
                        FilterChip(
                            selected = selectedRegion == region,
                            onClick = { selectedRegion = region },
                            label = { Text(region.labelEn, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan
                            ),
                            modifier = Modifier.testTag("global_search_region_${region.name}")
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.globalSearchQuery.isBlank()) {
                item {
                    Text(
                        text = if (isHindi) "प्रमुख भारतीय और अमेरिकी शेयर (त्वरित चयन)" else "Featured India & US Tickers (Tap to Analyze)",
                        style = MaterialTheme.typography.labelLarge,
                        color = SaffronAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (filteredResults.isEmpty() && !state.isSearchingGlobal) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.dp, HairlineBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "No matching symbols found for \"${state.globalSearchQuery}\"",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Try NSE symbols (RELIANCE, SBIN, INFY), BSE symbols (.BO), US tickers (NVDA, AAPL, MSFT, TSLA), or ETFs (SPY, QQQ, NIFTYBEES).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            items(filteredResults, key = { it.symbol }) { item ->
                GlobalSearchSuggestionRow(
                    item = item,
                    onClick = { onSelectSymbol(item.symbol) }
                )
            }
        }
    }
}

@Composable
private fun GlobalSearchSuggestionRow(
    item: GlobalSearchSuggestion,
    onClick: () -> Unit
) {
    val (badgeBg, badgeFg) = when (item.region) {
        GlobalMarketRegion.INDIA -> BullishEmeraldBg to BullishEmerald
        GlobalMarketRegion.US -> TelemetryCyanBg to TelemetryCyan
        else -> SaffronAmberBg to SaffronAmber
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("global_search_item_${item.shortSymbol}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Default.Public,
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.shortSymbol,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.companyName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!item.isin.isNullOrBlank() || !item.upstoxInstrumentKey.isNullOrBlank()) {
                        val metaLine = buildString {
                            item.isin?.let { append("ISIN: $it") }
                            if (!item.isin.isNullOrBlank() && !item.upstoxInstrumentKey.isNullOrBlank()) {
                                append(" • ")
                            }
                            item.upstoxInstrumentKey?.let { append(it) }
                        }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    color = badgeBg,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "${item.exchange} • ${item.quoteType}",
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${item.symbol} (${item.currencySymbol})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
