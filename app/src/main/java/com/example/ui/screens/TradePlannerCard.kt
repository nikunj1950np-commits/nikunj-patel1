package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.engine.TradePlanningEngine
import com.example.domain.engine.TradePlanningEngine.ExitSignal
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.SaffronAmber
import java.util.Locale

/**
 * Advisory trade planner for a NIFTY / SENSEX option BUY: position sizing (Risk Manager + Budget Manager)
 * and entry/exit reference levels (Entry/Exit Timer). It never places an order.
 * Every number is withheld unless the option premium is LIVE.
 */
@Composable
fun TradePlannerCard(
    candidateLabel: String?,
    premium: Double?,
    premiumIsLive: Boolean,
    lotSize: Int?,
    nowEpochMs: Long
) {
    var capitalText by rememberSaveable { mutableStateOf("500000") }
    var riskText by rememberSaveable { mutableStateOf(TradePlanningEngine.DEFAULT_RISK_PCT.toString()) }
    var slText by rememberSaveable { mutableStateOf(TradePlanningEngine.DEFAULT_STOP_LOSS_PCT.toString()) }
    var targetText by rememberSaveable { mutableStateOf(TradePlanningEngine.DEFAULT_TARGET_PCT.toString()) }
    var entryText by rememberSaveable { mutableStateOf("") }

    val position = TradePlanningEngine.buildPositionPlan(
        premium = premium,
        premiumIsLive = premiumIsLive,
        lotSize = lotSize,
        capital = capitalText.toDoubleOrNull() ?: -1.0,
        riskPct = riskText.toDoubleOrNull() ?: -1.0,
        stopLossPct = slText.toDoubleOrNull() ?: -1.0
    )
    val exit = TradePlanningEngine.buildExitPlan(
        entryPremium = entryText.toDoubleOrNull(),
        currentPremium = premium,
        premiumIsLive = premiumIsLive,
        stopLossPct = slText.toDoubleOrNull() ?: -1.0,
        targetPct = targetText.toDoubleOrNull() ?: -1.0,
        nowEpochMs = nowEpochMs
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = CarbonSurface),
        border = BorderStroke(1.dp, SaffronAmber.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Trade Planner (advisory only)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = SaffronAmber
            )
            Text(
                text = candidateLabel ?: "No recommended contract yet",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (premium != null && premium > 0.0) {
                    String.format(Locale.US, "Premium ₹%.2f • %s", premium, if (premiumIsLive) "LIVE" else "NOT LIVE")
                } else {
                    "Premium unavailable"
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (premiumIsLive) BullishEmerald else SaffronAmber
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = capitalText,
                    onValueChange = { capitalText = it },
                    label = { Text("Capital ₹") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = riskText,
                    onValueChange = { riskText = it },
                    label = { Text("Risk % per trade") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = slText,
                    onValueChange = { slText = it },
                    label = { Text("Stop-loss %") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it },
                    label = { Text("Target %") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            // Risk:reward check (advisory): the target must be at least 2x the stop-loss.
            val slValue = slText.toDoubleOrNull()
            val targetValue = targetText.toDoubleOrNull()
            val rr = if (slValue != null && targetValue != null && slValue > 0.0) targetValue / slValue else null
            val rrPass = rr != null && rr >= 2.0
            Text(
                text = when {
                    rr == null -> "Risk:reward: stop-loss aur target sahi bharein."
                    rrPass -> "Risk:reward 1:${String.format(Locale.US, "%.2f", rr)}: PASS (minimum 1:2)"
                    else -> "Risk:reward 1:${String.format(Locale.US, "%.2f", rr)}: FAIL, minimum 1:2 chahiye (target badhayein ya stop-loss ghatayein)"
                },
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    rr == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    rrPass -> BullishEmerald
                    else -> BearishCrimson
                }
            )

            Text(
                text = "Risk Manager & Budget",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            if (position.isAvailable) {
                Text(
                    text = "Lots: ${position.recommendedLots} (lot size ${position.lotSize})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = BullishEmerald
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Capital used ₹%,.0f • left ₹%,.0f",
                        position.capitalUsed,
                        position.capitalLeft
                    ),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Max risk ₹%,.0f • risk per lot ₹%,.0f",
                        position.maxRiskAmount,
                        position.riskPerLot
                    ),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Text(
                text = position.reason,
                style = MaterialTheme.typography.labelSmall,
                color = if (position.isAvailable) BullishEmerald else SaffronAmber
            )

            Text(
                text = "Entry / Exit Timer",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = entryText,
                onValueChange = { entryText = it },
                label = { Text("Premium you paid ₹") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            if (exit.isAvailable) {
                Text(
                    text = String.format(
                        Locale.US,
                        "Stop-loss level ₹%.2f • Target ₹%.2f",
                        exit.stopLossPremium,
                        exit.targetPremium
                    ),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = String.format(Locale.US, "P&L %+.1f%%", exit.pnlPct ?: 0.0),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if ((exit.pnlPct ?: 0.0) >= 0) BullishEmerald else BearishCrimson
                )
                Text(
                    text = when (exit.signal) {
                        ExitSignal.HOLD -> "HOLD: price is between stop-loss and target"
                        ExitSignal.STOP_LOSS_HIT -> "STOP-LOSS LEVEL HIT: review your exit (your decision)"
                        ExitSignal.TARGET_HIT -> "TARGET LEVEL HIT: review booking (your decision)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = when (exit.signal) {
                        ExitSignal.HOLD -> SaffronAmber
                        ExitSignal.STOP_LOSS_HIT -> BearishCrimson
                        ExitSignal.TARGET_HIT -> BullishEmerald
                    }
                )
            }
            Text(
                text = exit.reason,
                style = MaterialTheme.typography.labelSmall,
                color = if (exit.isAvailable) BullishEmerald else SaffronAmber
            )
            val minutes = exit.minutesToClose
            if (minutes != null) {
                Text(
                    text = "Minutes to market close: $minutes",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (exit.squareOffWarning) {
                Text(
                    text = "Square-off window: plan your exit before 15:30 IST",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = BearishCrimson
                )
            }
        }
    }
}
