package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.engine.CheckStatus
import com.example.domain.engine.IntradaySetupEngine
import com.example.domain.engine.IntradaySetupInputs
import com.example.domain.engine.SetupSide
import com.example.domain.engine.SetupVerdict
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.SaffronAmber

/**
 * Advisory intraday entry checklist (opening range, VWAP, EMA, Supertrend, daily trend, pivot/PDH/PDL,
 * entry window and expiry day). Missing data shows as WAIT, never PASS. It does not change the 15-factor score.
 */
@Composable
fun IntradaySetupCard(side: SetupSide?, inputs: IntradaySetupInputs?) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, SaffronAmber)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Intraday Setup Check (NIFTY)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            when {
                side == null -> Text(
                    text = "Recommended candidate nahi hai, isliye setup check nahi chala.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                inputs == null -> Text(
                    text = "NIFTY intraday candles abhi load nahi hue.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> {
                    val result = IntradaySetupEngine.evaluate(inputs, side)
                    val (verdictLabel, verdictColor) = when (result.verdict) {
                        SetupVerdict.READY -> "READY" to BullishEmerald
                        SetupVerdict.WAIT -> "WAIT" to SaffronAmber
                        SetupVerdict.AVOID -> "AVOID" to BearishCrimson
                    }
                    Text(
                        text = "$verdictLabel  •  ${side.name}  •  ${result.passCount}/${result.checks.size} PASS",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = verdictColor
                    )
                    result.checks.forEach { check ->
                        val (tag, tagColor) = when (check.status) {
                            CheckStatus.PASS -> "PASS" to BullishEmerald
                            CheckStatus.FAIL -> "FAIL" to BearishCrimson
                            CheckStatus.UNKNOWN -> "WAIT" to SaffronAmber
                        }
                        CheckRow(tag = tag, tagColor = tagColor, name = check.name, detail = check.detail)
                    }
                    Text(
                        text = "Advisory only. Final faisla aapka hai. Ye 15-factor score ko change nahi karta.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckRow(tag: String, tagColor: Color, name: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = tag,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = tagColor
        )
        Column {
            Text(text = name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
