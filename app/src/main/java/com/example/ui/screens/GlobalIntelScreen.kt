package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.data.local.NewsImpactHistoryEntity
import com.example.domain.model.AppLanguage
import com.example.domain.model.DailyMarketReport
import com.example.domain.model.DailyReportType
import com.example.domain.model.FiiDiiFlowData
import com.example.domain.model.NewsCountry
import com.example.domain.model.NewsImpactAnalysis
import com.example.domain.model.NseSector
import com.example.domain.model.OfficialNewsItem
import com.example.domain.model.TrackingDimension
import com.example.domain.engine.MarketBiasAssessment
import com.example.domain.engine.MarketBiasDirection
import com.example.ui.components.DataStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.SentimentPill
import com.example.ui.components.formatSignedNum
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonBg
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
import com.example.ui.viewmodel.AsyncPanelState
import com.example.ui.viewmodel.TerminalUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GlobalIntelScreen(
    state: TerminalUiState,
    historicalNewsImpact: List<NewsImpactHistoryEntity>,
    onRefreshNews: () -> Unit,
    onSelectCountry: (NewsCountry) -> Unit,
    onSelectDimension: (TrackingDimension?) -> Unit,
    onSelectSectorFilter: (NseSector?) -> Unit,
    onSearchChange: (String) -> Unit,
    onDateFilterChange: (String) -> Unit,
    onAnalyzeNews: (OfficialNewsItem) -> Unit,
    onClearNewsAnalysis: () -> Unit,
    onSaveNewsAnalysis: (NewsImpactAnalysis) -> Unit,
    onGenerateDailyReport: (DailyReportType) -> Unit,
    onSaveDailyReport: (DailyMarketReport) -> Unit,
    onOpenUrl: (String) -> Unit,
    dailyReportHistory: List<DailyMarketReport> = emptyList(),
    onSelectReportType: (DailyReportType) -> Unit = {},
    onOpenSavedLocalReport: (DailyMarketReport) -> Unit = {},
    onOpenFiiDiiDashboard: () -> Unit = {}
) {
    val isHindi = state.language == AppLanguage.HI
    var showHistoryArchive by remember { mutableStateOf(false) }

    val filteredNews = remember(
        state.officialNews,
        state.selectedCountryFilter,
        state.selectedDimensionFilter,
        state.selectedSectorNewsFilter,
        state.newsDateFilter,
        state.newsSearchQuery
    ) {
        state.officialNews.filter { item ->
            val matchCountry = state.selectedCountryFilter == NewsCountry.ALL || item.country == state.selectedCountryFilter
            val matchDim = state.selectedDimensionFilter == null || item.dimension == state.selectedDimensionFilter
            val matchSector = state.selectedSectorNewsFilter == null ||
                state.selectedSectorNewsFilter in item.dimension.impactedSectors
            val matchDate = state.newsDateFilter.isBlank() || item.eventDate.contains(state.newsDateFilter.trim(), ignoreCase = true)
            val matchSearch = state.newsSearchQuery.isBlank() ||
                item.title.contains(state.newsSearchQuery, ignoreCase = true) ||
                item.summary.contains(state.newsSearchQuery, ignoreCase = true) ||
                item.sourceName.contains(state.newsSearchQuery, ignoreCase = true) ||
                item.dimension.titleEn.contains(state.newsSearchQuery, ignoreCase = true)
            matchCountry && matchDim && matchSector && matchDate && matchSearch
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Daily AI Market Report CTA
        item {
            SectionHeader(
                title = if (isHindi) "भारत-अमेरिका ग्लोबल मार्केट इंटेलिजेंस" else "India-US Global Market Intelligence",
                subtitle = "20 Policy & Macro Dimensions • ${state.newsActiveSources}/${state.newsTotalSources} Official & Market Feeds",
                trailing = {
                    IconButton(
                        onClick = onRefreshNews,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("refresh_news_button")
                    ) {
                        if (state.isRefreshingNews) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = SaffronAmber)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh official news feeds", tint = SaffronAmber)
                        }
                    }
                }
            )
        }

        // Daily AI Market Intelligence Report Card (Pre-Market, Intraday 30m, Closing + Local History)
        item {
            DailyAiReportCard(
                reportState = state.dailyReportState,
                selectedType = state.selectedReportType,
                reportHistory = dailyReportHistory,
                isHindi = isHindi,
                showAiPlaceholderNotice = state.aiPlaceholderNotice,
                onSelectType = onSelectReportType,
                onGenerate = { onGenerateDailyReport(state.selectedReportType) },
                onSave = onSaveDailyReport,
                onOpenPrevious = onOpenSavedLocalReport
            )
        }

        // FII / DII Activity Monitoring Card + Full Dashboard Launcher
        item {
            FiiDiiActivityCard(
                flow = state.fiiDiiFlow,
                isHindi = isHindi,
                onVerifyNse = { onOpenUrl("https://www.nseindia.com/reports/fii-dii") },
                onOpenDashboard = onOpenFiiDiiDashboard
            )
        }

        // Phase 3C Market Bias Assessment Card
        item {
            MarketBiasAssessmentCard(
                assessment = state.marketBiasAssessment,
                isHindi = isHindi
            )
        }

        // 20 Tracking Dimensions Filter Strip
        item {
            SectionHeader(
                title = if (isHindi) "20 प्रमुख ट्रैकिंग आयाम (Dimensions)" else "20 Global & India-US Tracking Dimensions",
                subtitle = if (isHindi) "किसी भी नीति आयाम पर टैप करके फ़िल्टर करें" else "Tap any dimension to filter verified India & US news"
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = state.selectedDimensionFilter == null,
                        onClick = { onSelectDimension(null) },
                        label = { Text(if (isHindi) "सभी 20 आयाम" else "All 20 Dimensions", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SaffronAmberBg,
                            selectedLabelColor = SaffronAmber
                        )
                    )
                }
                items(TrackingDimension.entries, key = { it.id }) { dim ->
                    val selected = dim == state.selectedDimensionFilter
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectDimension(if (selected) null else dim) },
                        label = {
                            Text(
                                text = "${dim.number}. ${if (isHindi) dim.titleHi else dim.titleEn}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SaffronAmberBg,
                            selectedLabelColor = SaffronAmber,
                            containerColor = CarbonSurface
                        ),
                        modifier = Modifier.testTag("dimension_chip_${dim.number}")
                    )
                }
            }
        }

        // Search, Country, Sector, Date & Historical Archive Toggle
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.newsSearchQuery,
                    onValueChange = onSearchChange,
                    placeholder = {
                        Text(
                            if (isHindi) "खबरें, RBI, FOMC, टैरिफ या सेक्टर खोजें..." else "Search headlines, RBI, FOMC, tariffs, defence...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = SaffronAmber) },
                    trailingIcon = {
                        if (state.newsSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear news search")
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SaffronAmber,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = CarbonSurface,
                        unfocusedContainerColor = CarbonSurface
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("news_search_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NewsCountry.entries.forEach { country ->
                        FilterChip(
                            selected = state.selectedCountryFilter == country,
                            onClick = { onSelectCountry(country) },
                            label = { Text(if (isHindi) country.labelHi else country.labelEn, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("country_filter_${country.name}")
                        )
                    }
                }

                // Sector filter + Date input + Historical archive toggle
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = showHistoryArchive,
                            onClick = { showHistoryArchive = !showHistoryArchive },
                            leadingIcon = { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = {
                                Text(
                                    text = if (isHindi) "ऐतिहासिक प्रभाव (${historicalNewsImpact.size})" else "Impact History (${historicalNewsImpact.size})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TelemetryCyanBg,
                                selectedLabelColor = TelemetryCyan
                            ),
                            modifier = Modifier.testTag("toggle_news_history_btn")
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.selectedSectorNewsFilter == null,
                            onClick = { onSelectSectorFilter(null) },
                            label = { Text("All Sectors", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    items(NseSector.entries) { sector ->
                        val selected = state.selectedSectorNewsFilter == sector
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectSectorFilter(if (selected) null else sector) },
                            label = { Text(sector.shortName, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                OutlinedTextField(
                    value = state.newsDateFilter,
                    onValueChange = onDateFilterChange,
                    placeholder = { Text("Filter by Event Date (YYYY-MM-DD)", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TelemetryCyan,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = CarbonSurface,
                        unfocusedContainerColor = CarbonSurface
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (showHistoryArchive) {
            item {
                SectionHeader(
                    title = if (isHindi) "ऐतिहासिक न्यूज़ और मार्केट प्रभाव रिकॉर्ड" else "Historical News & Market Impact Archive",
                    subtitle = "Saved market impact evaluations stored locally in Room DB"
                )
            }
            if (historicalNewsImpact.isEmpty()) {
                item {
                    EmptyTerminalHint("Tap 'AI Impact Analysis' on any headline below to record historical market impact entries here.")
                }
            } else {
                items(historicalNewsImpact, key = { it.id }) { rec ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
                        border = BorderStroke(1.dp, HairlineBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${rec.eventDate} • ${rec.sourceName} • ${rec.sentiment}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan
                            )
                            Text(
                                text = rec.headline,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = rec.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (rec.affectedSectorsCsv.isNotBlank()) {
                                Text(
                                    text = "Sectors: ${rec.affectedSectorsCsv} | Stocks: ${rec.affectedStocksCsv}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SaffronAmber
                                )
                            }
                        }
                    }
                }
            }
        } else {
            if (filteredNews.isEmpty()) {
                item {
                    EmptyTerminalHint(
                        state.newsError ?: if (state.isRefreshingNews) {
                            "Fetching live official RSS feeds from PIB India, RBI, SEBI, Federal Reserve & White House..."
                        } else {
                            "No official news items match your active filters. Try clearing dimension, sector, or date filter."
                        }
                    )
                }
            } else {
                items(filteredNews, key = { it.id }) { news ->
                    FullOfficialNewsCard(
                        news = news,
                        isHindi = isHindi,
                        onAnalyze = { onAnalyzeNews(news) },
                        onOpenSource = { onOpenUrl(news.sourceUrl) }
                    )
                }
            }
        }
    }

    // Gemini AI News Impact Analysis Bottom Sheet
    if (state.newsAnalysisState !is AsyncPanelState.Idle) {
        ModalBottomSheet(
            onDismissRequest = onClearNewsAnalysis,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = CarbonSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = TelemetryCyan)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.aiPlaceholderNotice) {
                                if (isHindi) "समाचार प्रभाव सारांश (Firebase अनकॉन्फ़िगर्ड)" else "News Impact Preview (Firebase Unconfigured)"
                            } else {
                                if (isHindi) "Gemini AI बाजार प्रभाव विश्लेषण" else "Gemini AI News Impact Analysis"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = onClearNewsAnalysis) {
                        Icon(Icons.Default.Close, contentDescription = "Close AI analysis")
                    }
                }

                when (val s = state.newsAnalysisState) {
                    is AsyncPanelState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = TelemetryCyan)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = if (state.aiPlaceholderNotice) {
                                        if (isHindi) "स्थानीय प्रभाव पूर्वावलोकन तैयार हो रहा है (लाइव Gemini के लिए Firebase आवश्यक)..." else "Generating local impact preview (Firebase required for Gemini AI)..."
                                    } else {
                                        if (isHindi) "भारतीय सेक्टर और शेयर प्रभाव का विश्लेषण हो रहा है..." else "Evaluating Indian sector, NSE stock & macro impact via Gemini 3.8 Flash..."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is AsyncPanelState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = s.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }

                    is AsyncPanelState.Success -> {
                        val analysis = s.data
                        if (state.aiPlaceholderNotice) {
                            Surface(
                                color = SaffronAmberBg,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isHindi) {
                                        "AI सुविधाओं के लिए Firebase आवश्यक है — सैंपल प्लेसहोल्डर विश्लेषण दिखाया जा रहा है।"
                                    } else {
                                        "AI features require Firebase — showing sample placeholder response."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SaffronAmber,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SentimentPill(analysis.sentiment, isHindi)
                            Text(
                                text = "Confidence: ${analysis.confidenceScore}% • ${analysis.eventDate}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TelemetryCyan
                            )
                        }
                        Text(
                            text = analysis.headline,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = analysis.impactSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        HorizontalDivider(color = HairlineBorder)
                        Text(
                            text = if (isHindi) "प्रभावित भारतीय सेक्टर" else "Affected Indian Sectors",
                            style = MaterialTheme.typography.labelLarge,
                            color = SaffronAmber
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            analysis.affectedSectors.forEach { sec ->
                                Surface(color = SaffronAmberBg, shape = RoundedCornerShape(8.dp)) {
                                    Text(sec, style = MaterialTheme.typography.labelSmall, color = SaffronAmber, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                }
                            }
                        }
                        Text(
                            text = if (isHindi) "प्रभावित NSE शेयर" else "Affected Indian Stocks",
                            style = MaterialTheme.typography.labelLarge,
                            color = TelemetryCyan
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            analysis.affectedStocks.forEach { st ->
                                Surface(color = TelemetryCyanBg, shape = RoundedCornerShape(8.dp)) {
                                    Text(st, style = MaterialTheme.typography.labelSmall, color = TelemetryCyan, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                }
                            }
                        }
                        Surface(
                            color = SlateCard,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(if (isHindi) "इंट्राडे ट्रेडिंग इंटेलिजेंस" else "Intraday Trading Intelligence", style = MaterialTheme.typography.labelLarge, color = BullishEmerald)
                                Text(analysis.intradayGuidance, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(4.dp))
                                Text(if (isHindi) "स्विंग ट्रेडिंग इंटेलिजेंस" else "Swing Trading Intelligence", style = MaterialTheme.typography.labelLarge, color = TelemetryCyan)
                                Text(analysis.swingGuidance, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Text(
                            text = analysis.disclaimer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onOpenUrl(analysis.sourceUrl) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Official Source")
                            }
                            Button(
                                onClick = { onSaveNewsAnalysis(analysis) },
                                colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_ai_analysis_btn")
                            ) {
                                Icon(Icons.Default.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isHindi) "क्लाउड में सहेजें" else "Save to Cloud")
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                    }

                    AsyncPanelState.Idle -> Unit
                }
            }
        }
    }
}

@Composable
private fun DailyAiReportCard(
    reportState: AsyncPanelState<DailyMarketReport>,
    selectedType: DailyReportType,
    reportHistory: List<DailyMarketReport>,
    isHindi: Boolean,
    showAiPlaceholderNotice: Boolean,
    onSelectType: (DailyReportType) -> Unit,
    onGenerate: () -> Unit,
    onSave: (DailyMarketReport) -> Unit,
    onOpenPrevious: (DailyMarketReport) -> Unit
) {
    var showPreviousReports by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, TelemetryCyan.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = TelemetryCyan, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isHindi) "दैनिक AI मार्केट इंटेलिजेंस रिपोर्ट" else "Daily AI Market Intelligence Report",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Button(
                    onClick = onGenerate,
                    enabled = reportState !is AsyncPanelState.Loading,
                    colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("generate_daily_ai_report_btn")
                ) {
                    Text(
                        text = if (isHindi) "रिपोर्ट बनाएं" else "Generate",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Pre-Market / Intraday (30m) / Closing Report Type Chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(DailyReportType.entries) { type ->
                    FilterChip(
                        selected = type == selectedType,
                        onClick = { onSelectType(type) },
                        label = {
                            Text(
                                text = if (isHindi) type.labelHi else type.labelEn,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelemetryCyanBg,
                            selectedLabelColor = TelemetryCyan,
                            containerColor = CarbonSurface
                        ),
                        modifier = Modifier.testTag("report_type_${type.id}")
                    )
                }
            }

            Text(
                text = "Schedule: ${selectedType.scheduleHint} • Auto-saves to device history",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (showAiPlaceholderNotice) {
                Surface(
                    color = SaffronAmberBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isHindi) {
                            "AI सुविधाओं के लिए Firebase आवश्यक है — रिपोर्ट सैंपल प्लेसहोल्डर डेटा दिखाती है।"
                        } else {
                            "AI features require Firebase — reports currently return sample placeholder responses."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = SaffronAmber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            when (reportState) {
                is AsyncPanelState.Idle -> {
                    Text(
                        text = if (isHindi) {
                            "US/एशियाई बाजार, GIFT NIFTY, India VIX, FII/DII, F&O, ब्रेड्थ, सेक्टर, क्रूड, गोल्ड/सिल्वर, USD/INR और ताज़ा नीतिगत खबरों का एकीकृत ब्रीफिंग प्राप्त करें।"
                        } else {
                            "Covers US & Asian markets, GIFT NIFTY, India VIX, FII/DII, F&O, breadth, sectors, Crude, Gold & Silver, USD/INR, RBI/govt/corporate news, S&R, and direction probabilities."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is AsyncPanelState.Loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TelemetryCyan)
                        Text(
                            text = if (isHindi) "${selectedType.labelHi} तैयार हो रही है..." else "Generating ${selectedType.labelEn} from live telemetry...",
                            style = MaterialTheme.typography.bodySmall,
                            color = TelemetryCyan
                        )
                    }
                }

                is AsyncPanelState.Error -> {
                    Text(
                        text = reportState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = BearishCrimson
                    )
                }

                is AsyncPanelState.Success -> {
                    val r = reportState.data
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SentimentPill(r.overallSentiment, isHindi)
                        Text(
                            text = r.generatedAtIst.ifBlank { r.reportDate },
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                    Text(text = r.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)

                    if (r.bullishProb != null && r.bearishProb != null && r.sidewaysProb != null) {
                        Surface(color = CarbonSurface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Bullish ${r.bullishProb}%", style = MaterialTheme.typography.labelSmall, color = BullishEmerald, fontWeight = FontWeight.Bold)
                                Text("Sideways ${r.sidewaysProb}%", style = MaterialTheme.typography.labelSmall, color = SaffronAmber, fontWeight = FontWeight.Bold)
                                Text("Bearish ${r.bearishProb}%", style = MaterialTheme.typography.labelSmall, color = BearishCrimson, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Text(text = r.executiveSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)

                    if (r.supportResistanceSummary.isNotBlank()) {
                        Text(
                            text = "Key S/R: ${r.supportResistanceSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan
                        )
                    }
                    if (r.indiaUsPolicyHighlights.isNotEmpty()) {
                        Text(
                            text = r.indiaUsPolicyHighlights.joinToString("\n") { "• $it" },
                            style = MaterialTheme.typography.bodySmall,
                            color = SaffronAmber
                        )
                    }
                    Text(
                        text = "Intraday: ${r.intradayPlaybook}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BullishEmerald
                    )
                    Text(
                        text = "Swing: ${r.swingPlaybook}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TelemetryCyan
                    )
                    if (r.missingDataWarnings.isNotEmpty()) {
                        Text(
                            text = "Data Warnings: ${r.missingDataWarnings.take(2).joinToString(" | ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SaffronAmber
                        )
                    }
                    if (r.dataSources.isNotEmpty()) {
                        Text(
                            text = "Sources: ${r.dataSources.joinToString(" • ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "Engine: ${r.generatedByLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { onSave(r) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_daily_report_btn")
                    ) {
                        Icon(Icons.Default.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isHindi) "दैनिक रिपोर्ट क्लाउड में सहेजें" else "Save Daily Report to Cloud")
                    }
                }
            }

            // Local Previous Reports History Viewer
            if (reportHistory.isNotEmpty()) {
                HorizontalDivider(color = HairlineBorder)
                TextButton(
                    onClick = { showPreviousReports = !showPreviousReports },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.testTag("toggle_previous_reports_btn")
                ) {
                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(15.dp), tint = TelemetryCyan)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (showPreviousReports) "Hide Previous Reports (${reportHistory.size})" else "View Previous Reports (${reportHistory.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = TelemetryCyan
                    )
                }
                if (showPreviousReports) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        reportHistory.take(8).forEach { saved ->
                            Surface(
                                color = CarbonSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, HairlineBorder),
                                onClick = { onOpenPrevious(saved) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${saved.reportType.labelEn} • ${saved.generatedAtIst.ifBlank { saved.reportDate }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TelemetryCyan
                                        )
                                        Text(
                                            text = saved.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    SentimentPill(saved.overallSentiment, isHindi)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FiiDiiActivityCard(
    flow: FiiDiiFlowData?,
    isHindi: Boolean,
    onVerifyNse: () -> Unit,
    onOpenDashboard: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isHindi) "FII / DII संस्थागत प्रवाह (₹ करोड़)" else "FII / DII Activity Monitor (₹ Cr)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (flow != null) {
                    DataStatusBadge(flow.dataStatus, isHindi)
                }
            }
            if (flow?.fiiNetCrore != null || flow?.diiNetCrore != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("FII / FPI Net", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "₹${formatSignedNum(flow.fiiNetCrore)} Cr",
                            style = MaterialTheme.typography.titleMedium,
                            color = if ((flow.fiiNetCrore ?: 0.0) >= 0) BullishEmerald else BearishCrimson,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("DII Net", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "₹${formatSignedNum(flow.diiNetCrore)} Cr",
                            style = MaterialTheme.typography.titleMedium,
                            color = if ((flow.diiNetCrore ?: 0.0) >= 0) BullishEmerald else BearishCrimson,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Text(
                text = flow?.statusNote ?: "Checking official NSE institutional flow endpoint...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onVerifyNse,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp), tint = TelemetryCyan)
                    Spacer(Modifier.width(4.dp))
                    Text("Verify on NSE", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                }
                TextButton(
                    onClick = onOpenDashboard,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("open_fiidii_dashboard_btn")
                ) {
                    Text(if (isHindi) "FII/DII डैशबोर्ड →" else "Full FII/DII Intel →", style = MaterialTheme.typography.labelMedium, color = SaffronAmber)
                }
            }
        }
    }
}

@Composable
private fun FullOfficialNewsCard(
    news: OfficialNewsItem,
    isHindi: Boolean,
    onAnalyze: () -> Unit,
    onOpenSource: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, HairlineBorder),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (news.isOfficialVerified) {
                        Icon(
                            Icons.Default.Verified,
                            contentDescription = "Official verified government/central bank source",
                            tint = BullishEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = news.sourceName,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (news.isOfficialVerified) BullishEmerald else TelemetryCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                SentimentPill(news.quickSentiment, isHindi)
            }

            Text(
                text = news.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            if (news.summary.isNotBlank() && news.summary != news.title) {
                Text(
                    text = news.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Published: ${news.publishedTimeDisplay} • Event: ${news.eventDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                DataStatusBadge(news.dataStatus, isHindi)
            }

            Surface(
                color = SaffronAmberBg,
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = "Dimension #${news.dimension.number}: ${if (isHindi) news.dimension.titleHi else news.dimension.titleEn} • ${if (isHindi) news.country.labelHi else news.country.labelEn}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SaffronAmber,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenSource,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isHindi) "आधिकारिक लिंक" else "Official Ref", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = onAnalyze,
                    colors = ButtonDefaults.buttonColors(containerColor = TelemetryCyan, contentColor = ObsidianCanvas),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("analyze_news_btn")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isHindi) "AI प्रभाव विश्लेषण" else "AI Impact Analysis", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun MarketBiasAssessmentCard(
    assessment: MarketBiasAssessment?,
    isHindi: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.2.dp, SaffronAmber.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("phase3c_market_bias_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) "फेज 3C मार्केट बायस व मैक्रो मूल्यांकन" else "Phase 3C Market Bias & Macro Assessment",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = SaffronAmber
                    )
                    Text(
                        text = if (isHindi) "FII/DII + ग्लोबल मैक्रो + विक्स + ब्रेड्थ मल्टी-फैक्टर एनालिसिस" else "FII/DII + Global Macro + VIX + Breadth Multi-Factor Confluence",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (assessment != null) {
                    val (biasBg, biasColor) = when (assessment.overallBias) {
                        MarketBiasDirection.BULLISH -> BullishEmeraldBg to BullishEmerald
                        MarketBiasDirection.BEARISH -> BearishCrimsonBg to BearishCrimson
                        MarketBiasDirection.NEUTRAL -> SlateCard to TelemetryCyan
                        MarketBiasDirection.WAIT -> SaffronAmberBg to SaffronAmber
                    }
                    Surface(
                        color = biasBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, biasColor.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = assessment.overallBias.name,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = biasColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (assessment == null) {
                Text(
                    text = "Aggregating global macro feeds, FII/DII data, and sector breadth...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // Bias row: Intraday & Swing biases + Confidence Score
                Surface(
                    color = SlateCard,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("INTRADAY BIAS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = assessment.intradayBias.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (assessment.intradayBias == MarketBiasDirection.BULLISH) BullishEmerald else if (assessment.intradayBias == MarketBiasDirection.BEARISH) BearishCrimson else SaffronAmber
                            )
                        }
                        Column {
                            Text("SWING BIAS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = assessment.swingBias.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (assessment.swingBias == MarketBiasDirection.BULLISH) BullishEmerald else if (assessment.swingBias == MarketBiasDirection.BEARISH) BearishCrimson else SaffronAmber
                            )
                        }
                        Column {
                            Text("CONFIDENCE", style = MaterialTheme.typography.labelSmall, color = TelemetryCyan)
                            Text(
                                text = "${assessment.confidenceScore}/100",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = TelemetryCyan
                            )
                        }
                    }
                }

                // Explanation
                Text(
                    text = assessment.explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                // Evidence Lists
                if (assessment.bullishEvidence.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Bullish Factors:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = BullishEmerald)
                        assessment.bullishEvidence.take(3).forEach { ev ->
                            Text("• $ev", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (assessment.bearishEvidence.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Bearish Factors:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = BearishCrimson)
                        assessment.bearishEvidence.take(3).forEach { ev ->
                            Text("• $ev", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                if (assessment.macroRiskNotes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        assessment.macroRiskNotes.forEach { r ->
                            Text("ℹ️ $r", style = MaterialTheme.typography.labelSmall, color = SaffronAmber)
                        }
                    }
                }
            }
        }
    }
}
