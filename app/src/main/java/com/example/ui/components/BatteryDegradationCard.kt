package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.BatteryDegradationPrediction
import com.example.domain.DegradationPredictionStatus
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BatteryDegradationPredictionCard(
    prediction: BatteryDegradationPrediction,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val (statusLabel, statusAccent) = when (prediction.status) {
        DegradationPredictionStatus.INSUFFICIENT_DATA ->
            "Baseline (${prediction.sampleCount}/3)" to tc.cyan
        DegradationPredictionStatus.STABLE_NO_WEAR ->
            "Stable" to tc.emerald
        DegradationPredictionStatus.EARLY_TREND ->
            "Early Trend" to tc.amber
        DegradationPredictionStatus.RELIABLE_TREND ->
            if ((prediction.wearRatePctPerYear ?: 0.0) > 10.0) "Elevated Wear" to tc.coral
            else "Active Forecast" to tc.amber
    }

    val monthYearFmt = remember { SimpleDateFormat("MMM yyyy", Locale.US) }

    val etaPrimaryText = when {
        prediction.status == DegradationPredictionStatus.INSUFFICIENT_DATA -> "Pending"
        prediction.alreadyBelow80Pct -> "Reached"
        prediction.status == DegradationPredictionStatus.STABLE_NO_WEAR -> "> 10 yrs"
        prediction.daysTo80PctHealth != null -> {
            val d = prediction.daysTo80PctHealth
            when {
                d < 60.0 -> "~${"%.0f".format(d)} days"
                d < 730.5 -> "~${"%.1f".format(d / 30.4375)} mos"
                d <= 365.25 * 15.0 -> "~${"%.1f".format(d / 365.25)} yrs"
                else -> "> 15 yrs"
            }
        }
        else -> "> 15 yrs"
    }

    val etaSubText = when {
        prediction.status == DegradationPredictionStatus.INSUFFICIENT_DATA -> "Need 3+ sess / 1d+"
        prediction.alreadyBelow80Pct -> "<= 80% health now"
        prediction.status == DegradationPredictionStatus.STABLE_NO_WEAR -> "No downward wear"
        prediction.estimated80PctEpochMs != null -> monthYearFmt.format(Date(prediction.estimated80PctEpochMs))
        else -> "Long-horizon"
    }

    val wearPrimaryText = when {
        prediction.status == DegradationPredictionStatus.INSUFFICIENT_DATA -> "Pending"
        prediction.status == DegradationPredictionStatus.STABLE_NO_WEAR -> "~0.0 %/yr"
        prediction.wearRatePctPerYear != null -> "-${"%.1f".format(prediction.wearRatePctPerYear)} %/yr"
        else -> "—"
    }

    val wearSubText = when {
        prediction.status == DegradationPredictionStatus.INSUFFICIENT_DATA -> "${prediction.sampleCount} charging est."
        prediction.status == DegradationPredictionStatus.STABLE_NO_WEAR -> "Within noise floor"
        prediction.wearRateMahPerMonth != null -> "-${"%.0f".format(prediction.wearRateMahPerMonth)} mAh/mo"
        else -> null
    }

    TelemetryCard(modifier = modifier.testTag("battery_degradation_prediction_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                GuruIconCircle(
                    icon = Icons.AutoMirrored.Filled.TrendingDown,
                    tint = statusAccent,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column {
                    Text(
                        text = "Degradation Prediction",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Charging-based health forecast over time",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            QualityTag(statusLabel, statusAccent)
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PredictionKpiCell(
                label = "Modeled Health",
                value = prediction.currentModeledHealthPct?.let { "%.1f%%".format(it) } ?: "Unavailable",
                subValue = prediction.currentModeledCapacityMah?.let { "${it.toInt()} mAh" },
                accent = tc.cyan,
                modifier = Modifier.weight(1f)
            )
            PredictionKpiCell(
                label = "Est. Wear Rate",
                value = wearPrimaryText,
                subValue = wearSubText,
                accent = statusAccent,
                modifier = Modifier.weight(1f)
            )
            PredictionKpiCell(
                label = "80% Health ETA",
                value = etaPrimaryText,
                subValue = etaSubText,
                accent = if (prediction.alreadyBelow80Pct) tc.coral else tc.emerald,
                modifier = Modifier.weight(1f)
            )
        }

        if (prediction.historyPoints.isNotEmpty() && prediction.horizons.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            DegradationTrajectoryChart(
                prediction = prediction,
                lineAccent = statusAccent
            )
        }

        if (prediction.horizons.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Predicted Health Timeline",
                style = MaterialTheme.typography.labelMedium,
                color = tc.textMuted
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                prediction.horizons.forEach { h ->
                    val hColor = when {
                        h.predictedHealthPct >= 90.0 -> tc.emerald
                        h.predictedHealthPct >= 85.0 -> tc.cyan
                        h.predictedHealthPct >= 80.0 -> tc.amber
                        else -> tc.coral
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tc.cardElevated)
                            .border(0.8.dp, hColor.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = h.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = tc.textMuted,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f%%", h.predictedHealthPct),
                            style = MonoValueSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            color = hColor,
                            maxLines = 1
                        )
                        Text(
                            text = "${h.predictedCapacityMah.toInt()} mAh",
                            style = MonoValueSmall.copy(fontSize = 9.5.sp),
                            color = tc.textMuted,
                            maxLines = 1
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(tc.cardElevated)
                    .border(0.7.dp, tc.cyan.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GuruIconCircle(Icons.Filled.Timeline, tc.cyan, size = 28.dp, iconSize = 15.dp)
                Text(
                    text = "Complete charging sessions with >= 20 percentage-point gain across multiple days to build the degradation curve.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }

        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 10.dp))
        Text(
            text = buildString {
                append(prediction.statusReason)
                prediction.rSquared?.let { append(" • Fit R²=${"%.2f".format(it)}") }
                if (prediction.rejectedOutlierCount > 0) {
                    append(" • ${prediction.rejectedOutlierCount} outlier(s) excluded")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
}

@Composable
private fun PredictionKpiCell(
    label: String,
    value: String,
    subValue: String?,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, accent.copy(alpha = 0.26f), RoundedCornerShape(12.dp))
            .padding(horizontal = 9.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = tc.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subValue != null) {
            Text(
                text = subValue,
                style = MonoValueSmall.copy(fontSize = 9.5.sp),
                color = tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DegradationTrajectoryChart(
    prediction: BatteryDegradationPrediction,
    lineAccent: Color
) {
    val tc = LocalTelemetryColors.current
    val hist = prediction.historyPoints
    val horizons = prediction.horizons
    val currentPct = prediction.currentModeledHealthPct ?: hist.lastOrNull()?.healthPct ?: 100.0

    val allPcts = hist.map { it.healthPct } + horizons.map { it.predictedHealthPct } + listOf(currentPct, 80.0)
    val minY = ((allPcts.minOrNull() ?: 75.0) - 4.0).coerceIn(40.0, 78.0)
    val maxY = ((allPcts.maxOrNull() ?: 100.0) + 3.0).coerceIn(95.0, 112.0)
    val ySpan = (maxY - minY).coerceAtLeast(10.0)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Capacity Trajectory (% of Design)",
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LegendDot(tc.cyan, "Observed")
                LegendDot(lineAccent, "Forecast")
                LegendDot(tc.coral, "80%")
            }
        }
        Spacer(Modifier.height(6.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
        ) {
            val padH = 8.dp.toPx()
            val padV = 8.dp.toPx()
            val w = (size.width - padH * 2).coerceAtLeast(1f)
            val h = (size.height - padV * 2).coerceAtLeast(1f)

            fun yFor(pct: Double): Float {
                val frac = ((pct - minY) / ySpan).toFloat().coerceIn(0f, 1f)
                return padV + h * (1f - frac)
            }

            // Split X axis: 0..0.38 for historical observations, 0.38..1.0 for Now -> +2 Yr forecast
            val splitFrac = 0.38f
            val firstTs = hist.first().timestampMs
            val lastTs = maxOf(hist.last().timestampMs, firstTs + 1L)
            val histSpan = (lastTs - firstTs).toDouble()

            fun xForHist(ts: Long): Float {
                val f = if (hist.size <= 1) splitFrac else ((ts - firstTs) / histSpan).toFloat().coerceIn(0f, 1f) * splitFrac
                return padH + w * f
            }

            fun xForForecastDays(daysFromNow: Double): Float {
                val maxForecastDays = horizons.lastOrNull()?.horizonDays ?: 730.5
                val f = splitFrac + ((daysFromNow / maxForecastDays).toFloat().coerceIn(0f, 1f) * (1f - splitFrac))
                return padH + w * f
            }

            // 80% threshold dashed line
            val y80 = yFor(80.0)
            drawLine(
                color = tc.coral.copy(alpha = 0.65f),
                start = Offset(padH, y80),
                end = Offset(padH + w, y80),
                strokeWidth = 1.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            )

            // "Now" subtle vertical divider
            val xNow = padH + w * splitFrac
            drawLine(
                color = tc.textMuted.copy(alpha = 0.30f),
                start = Offset(xNow, padV),
                end = Offset(xNow, padV + h),
                strokeWidth = 1.dp.toPx()
            )

            // Observed history points & connecting path
            if (hist.size >= 2) {
                val obsPath = Path()
                hist.forEachIndexed { idx, pt ->
                    val px = xForHist(pt.timestampMs)
                    val py = yFor(pt.healthPct)
                    if (idx == 0) obsPath.moveTo(px, py) else obsPath.lineTo(px, py)
                }
                drawPath(
                    path = obsPath,
                    color = tc.cyan.copy(alpha = 0.7f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            hist.forEach { pt ->
                val px = xForHist(pt.timestampMs)
                val py = yFor(pt.healthPct)
                drawCircle(color = tc.cyan, radius = 3.dp.toPx(), center = Offset(px, py))
            }

            // Forecast dashed line + shaded area
            val nowOffset = Offset(xNow, yFor(currentPct))
            val projPath = Path().apply {
                moveTo(nowOffset.x, nowOffset.y)
                horizons.forEach { hz ->
                    lineTo(xForForecastDays(hz.horizonDays), yFor(hz.predictedHealthPct))
                }
            }
            val fillPath = Path().apply {
                addPath(projPath)
                val lastX = horizons.lastOrNull()?.let { xForForecastDays(it.horizonDays) } ?: xNow
                lineTo(lastX, padV + h)
                lineTo(nowOffset.x, padV + h)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineAccent.copy(alpha = 0.22f), Color.Transparent)
                )
            )
            drawPath(
                path = projPath,
                color = lineAccent,
                style = Stroke(
                    width = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                )
            )

            drawCircle(color = lineAccent, radius = 4.dp.toPx(), center = nowOffset)
            horizons.forEach { hz ->
                drawCircle(
                    color = lineAccent,
                    radius = 3.2.dp.toPx(),
                    center = Offset(xForForecastDays(hz.horizonDays), yFor(hz.predictedHealthPct))
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("History", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = tc.cyan)
            Text("Today (${"%.0f".format(currentPct)}%)", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = tc.textMuted)
            Text("+1 Yr", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = tc.textMuted)
            Text("+2 Yr", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = lineAccent)
        }
    }
}

@Composable
fun BatteryHistoricalRateAndHealthCard(
    sessions: List<com.example.data.db.BatterySessionEntity>,
    prediction: BatteryDegradationPrediction,
    livePowerW: Double?,
    liveHealthPct: Double?,
    overallHealthPoints: List<com.example.domain.DegradationHistoryPoint> = emptyList(),
    liveRateMahPerHr: Double? = null,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val dateFmt = remember { SimpleDateFormat("M/d", Locale.US) }

    val healthPoints = remember(overallHealthPoints, prediction.historyPoints) {
        val base = overallHealthPoints.ifEmpty { prediction.historyPoints }
        base.sortedBy { it.timestampMs }.takeLast(30)
    }

    val currentPct = liveHealthPct ?: healthPoints.lastOrNull()?.healthPct
    val minRecordedPct = healthPoints.minOfOrNull { it.healthPct }
    val maxRecordedPct = healthPoints.maxOfOrNull { it.healthPct }

    TelemetryCard(modifier = modifier.testTag("battery_historical_rate_health_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Overall Health Trend (%)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Longitudinal battery capacity health with numbered % & sample axes",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            QualityTag("${healthPoints.size} pts", tc.emerald)
        }

        Spacer(Modifier.height(10.dp))

        // KPI Summary Row
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PredictionKpiCell(
                label = "Current Health",
                value = currentPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "Unavailable",
                subValue = healthPoints.lastOrNull()?.let { "${it.capacityMah.toInt()} mAh" },
                accent = tc.emerald,
                modifier = Modifier.weight(1f)
            )
            PredictionKpiCell(
                label = "Tracked Points",
                value = "${healthPoints.size}",
                subValue = if (healthPoints.isNotEmpty()) "${dateFmt.format(Date(healthPoints.first().timestampMs))} – ${dateFmt.format(Date(healthPoints.last().timestampMs))}" else "Awaiting cycles",
                accent = tc.cyan,
                modifier = Modifier.weight(1f)
            )
            PredictionKpiCell(
                label = "Observed Range",
                value = if (minRecordedPct != null && maxRecordedPct != null) {
                    "${"%.0f".format(minRecordedPct)}–${"%.0f".format(maxRecordedPct)}%"
                } else "N/A",
                subValue = "80% wear threshold",
                accent = tc.amber,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))

        // Overall Battery Health Status (%) Chart with Numbered Y-Axis & X-Axis
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tc.cardElevated)
                .border(0.8.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Health % Over Sessions", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LegendDot(tc.emerald, "Health %")
                    LegendDot(tc.coral, "80% Target")
                }
            }
            Spacer(Modifier.height(10.dp))

            if (healthPoints.isEmpty()) {
                Text(
                    text = liveHealthPct?.let {
                        "Current overall health: ${String.format(Locale.US, "%.1f%%", it)}. Complete >= 20 percentage-point charge or discharge sessions to plot longitudinal points."
                    } ?: "Complete >= 20 percentage-point charge or discharge sessions to plot overall battery health over time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                val rawMin = healthPoints.minOfOrNull { it.healthPct } ?: 75.0
                val rawMax = healthPoints.maxOfOrNull { it.healthPct } ?: 100.0
                val minY = (kotlin.math.floor((minOf(rawMin, 78.0) - 2.0) / 5.0) * 5.0).coerceIn(40.0, 80.0)
                val maxY = (kotlin.math.ceil((maxOf(rawMax, 100.0) + 2.0) / 5.0) * 5.0).coerceIn(95.0, 115.0)
                val ySpan = (maxY - minY).coerceAtLeast(10.0)
                val yMidHigh = minY + ySpan * (2.0 / 3.0)
                val yMidLow = minY + ySpan * (1.0 / 3.0)
                val yTicks = listOf(maxY, yMidHigh, yMidLow, minY)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Explicit numbered Y-axis ticks (%)
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(42.dp)
                            .padding(end = 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        yTicks.forEach { tick ->
                            Text(
                                text = "${tick.toInt()}%",
                                style = MonoValueSmall.copy(fontSize = 10.sp),
                                color = tc.textMuted
                            )
                        }
                    }

                    // Plot Canvas
                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        val padH = 8.dp.toPx()
                        val padV = 8.dp.toPx()
                        val w = (size.width - padH * 2).coerceAtLeast(1f)
                        val h = (size.height - padV * 2).coerceAtLeast(1f)

                        // Horizontal gridlines matching the 4 numbered Y-axis ticks
                        listOf(0f, 1f / 3f, 2f / 3f, 1f).forEach { frac ->
                            val gy = padV + h * frac
                            drawLine(
                                color = tc.cardBorder.copy(alpha = 0.45f),
                                start = Offset(padH, gy),
                                end = Offset(padH + w, gy),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        // Vertical guide lines (start, mid, end)
                        listOf(0f, 0.5f, 1f).forEach { xf ->
                            val gx = padH + w * xf
                            drawLine(
                                color = tc.cardBorder.copy(alpha = 0.25f),
                                start = Offset(gx, padV),
                                end = Offset(gx, padV + h),
                                strokeWidth = 0.8.dp.toPx()
                            )
                        }

                        // 80% threshold dashed line
                        if (80.0 in minY..maxY) {
                            val y80 = padV + h * (1f - ((80.0 - minY) / ySpan).toFloat().coerceIn(0f, 1f))
                            drawLine(
                                color = tc.coral.copy(alpha = 0.72f),
                                start = Offset(padH, y80),
                                end = Offset(padH + w, y80),
                                strokeWidth = 1.4.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))
                            )
                        }

                        if (healthPoints.size == 1) {
                            val pt = healthPoints.first()
                            val y = padV + h * (1f - ((pt.healthPct - minY) / ySpan).toFloat().coerceIn(0f, 1f))
                            drawLine(
                                color = tc.emerald.copy(alpha = 0.6f),
                                start = Offset(padH, y),
                                end = Offset(padH + w, y),
                                strokeWidth = 1.8.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                            drawCircle(color = tc.emerald.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = Offset(padH + w * 0.5f, y))
                            drawCircle(color = tc.emerald, radius = 4.5.dp.toPx(), center = Offset(padH + w * 0.5f, y))
                        } else {
                            val denom = (healthPoints.size - 1).coerceAtLeast(1).toFloat()
                            val linePath = Path()
                            val fillPath = Path()
                            var lastX = padH
                            healthPoints.forEachIndexed { idx, pt ->
                                val x = padH + (idx / denom) * w
                                val y = padV + h * (1f - ((pt.healthPct - minY) / ySpan).toFloat().coerceIn(0f, 1f))
                                if (idx == 0) {
                                    linePath.moveTo(x, y)
                                    fillPath.moveTo(x, padV + h)
                                    fillPath.lineTo(x, y)
                                } else {
                                    linePath.lineTo(x, y)
                                    fillPath.lineTo(x, y)
                                }
                                lastX = x
                            }
                            fillPath.lineTo(lastX, padV + h)
                            fillPath.lineTo(padH, padV + h)
                            fillPath.close()

                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(listOf(tc.emerald.copy(alpha = 0.28f), Color.Transparent))
                            )
                            drawPath(
                                path = linePath,
                                color = tc.emerald,
                                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                            )
                            healthPoints.forEachIndexed { idx, pt ->
                                val x = padH + (idx / denom) * w
                                val y = padV + h * (1f - ((pt.healthPct - minY) / ySpan).toFloat().coerceIn(0f, 1f))
                                drawCircle(color = tc.cardElevated, radius = 4.2.dp.toPx(), center = Offset(x, y))
                                drawCircle(color = tc.emerald, radius = 3.dp.toPx(), center = Offset(x, y))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Numbered X-axis ticks (session index + date)
                val xIndices = when {
                    healthPoints.size == 1 -> listOf(0)
                    healthPoints.size == 2 -> listOf(0, 1)
                    healthPoints.size <= 4 -> listOf(0, healthPoints.size / 2, healthPoints.lastIndex)
                    else -> listOf(
                        0,
                        healthPoints.lastIndex / 3,
                        (healthPoints.lastIndex * 2) / 3,
                        healthPoints.lastIndex
                    ).distinct()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 42.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    xIndices.forEach { idx ->
                        val pt = healthPoints[idx]
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "#${idx + 1}",
                                style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                color = if (idx == healthPoints.lastIndex) tc.emerald else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = dateFmt.format(Date(pt.timestampMs)),
                                style = MonoValueSmall.copy(fontSize = 9.sp),
                                color = tc.textMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

