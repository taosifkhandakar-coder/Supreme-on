package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.AppCumulativeMetric
import com.example.domain.CumulativeCurveEngine
import com.example.domain.CumulativeCurvePoint
import com.example.domain.CumulativeCurveSeries
import com.example.domain.CumulativeTransportFilter
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.resolveTimeFilter
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Shared monotone-cubic cumulative curve card extracted from DownloadVolumeOverTimeCard
 * so both Network Live and App Intelligence Overview share the same visual language,
 * scrubbing UX, pulsing endpoint bloom, clamped badge, and optional ghost/secondary lines.
 */
@Composable
fun CumulativeCurveCard(
    title: String,
    subtitle: String,
    series: CumulativeCurveSeries,
    accentColor: Color,
    yAxisTicks: List<Double>,
    axisMax: Double,
    formatValue: (Double) -> String,
    formatTick: (Double) -> String,
    endpointBadgeText: String,
    startAxisLabel: String,
    midAxisLabel: String,
    endAxisLabel: String,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    secondaryAccentColor: Color? = null,
    secondarySeriesLabel: String? = null,
    badgeText: String? = null,
    footerHint: String = "Tap or drag curve to inspect date, cumulative & delta",
    footerMeta: String? = null,
    resetKey: Any = title,
    compareSeries: CumulativeCurveSeries? = null,
    compareAccentColor: Color? = null,
    primaryLabel: String = "Total",
    compareLabel: String = "App",
    otherLabel: String = "Other",
    headerControls: (@Composable () -> Unit)? = null
) {
    val tc = LocalTelemetryColors.current
    val pts = series.points
    val ghostPts = series.ghostPoints
    val comparePts = compareSeries?.points.orEmpty()
    val spanMs = (series.endMs - series.startMs).coerceAtLeast(1L)
    val hasActive = series.hasData && series.totalValue > 0.0

    val animatedMax by animateFloatAsState(
        targetValue = axisMax.toFloat().coerceAtLeast(1f),
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "${testTagPrefix}_axis_max"
    )

    // Persist inspection by timestamp in a single stable MutableState so pointerInput coroutines
    // never write to a discarded state instance after resetKey changes (e.g., switching metrics).
    var inspectedTimestampMs by remember {
        mutableStateOf<Long?>(null)
    }
    LaunchedEffect(resetKey) {
        inspectedTimestampMs = null
    }
    val clampedInspectedIdx = inspectedTimestampMs?.let { ts ->
        CumulativeCurveEngine.findNearestIndexByTimestamp(pts, ts)
    }
    val inspectedPoint = clampedInspectedIdx?.let { pts[it] }
    val inspectedComparePoint = inspectedTimestampMs?.let { ts ->
        CumulativeCurveEngine.findNearestIndexByTimestamp(comparePts, ts)?.let { comparePts[it] }
    }

    val pulseTransition = rememberInfiniteTransition(label = "${testTagPrefix}_pulse")
    val pulsePhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "${testTagPrefix}_endpoint_pulse"
    )
    val effectivePulse = if (hasActive) pulsePhase else 0.2f

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 0.9.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    accentColor.copy(alpha = if (hasActive) 0.45f else 0.24f),
                    tc.cardBorder.copy(alpha = 0.65f)
                )
            )
        ),
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.055f), Color.Transparent)
                    )
                )
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (hasActive) accentColor else tc.textMuted.copy(alpha = 0.5f))
                            )
                            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = tc.textMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (inspectedPoint != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accentColor.copy(alpha = 0.16f))
                                .border(0.8.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .minimumInteractiveComponentSize()
                                .clickable { inspectedTimestampMs = null }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("${testTagPrefix}_clear_inspect_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear inspection",
                                    tint = accentColor,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "DONE",
                                    style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = accentColor
                                )
                            }
                        }
                    } else if (!badgeText.isNullOrBlank()) {
                        QualityTag(text = badgeText, accent = if (hasActive) accentColor else tc.textMuted)
                    }
                }

                if (headerControls != null) {
                    Spacer(Modifier.height(10.dp))
                    headerControls()
                }

                AnimatedVisibility(visible = inspectedPoint != null) {
                    inspectedPoint?.let { pt ->
                        if (compareSeries != null && compareAccentColor != null && inspectedComparePoint != null) {
                            val tot = pt.cumulativeValue
                            val app = inspectedComparePoint.cumulativeValue.coerceAtMost(tot)
                            val oth = (tot - app).coerceAtLeast(0.0)
                            val share = if (tot > 0.0) (app / tot) * 100.0 else 0.0
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(accentColor.copy(alpha = 0.10f))
                                    .border(0.8.dp, accentColor.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                    .testTag("${testTagPrefix}_inspect_readout"),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = pt.label.ifBlank { formatInspectTime(pt.timestampMs, series.isHourly) },
                                        style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "$primaryLabel ${formatValue(tot)} (+${formatValue(pt.bucketDelta)})",
                                        style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                        color = accentColor
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "$compareLabel ${formatValue(app)} (${String.format(Locale.US, "%.0f%%", share)})",
                                        style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                        color = compareAccentColor
                                    )
                                    Text(
                                        text = "$otherLabel ${formatValue(oth)}",
                                        style = MonoValueSmall.copy(fontSize = 10.sp),
                                        color = tc.textMuted
                                    )
                                }
                            }
                        } else {
                            val pctOfTotal = if (series.totalValue > 0.0) {
                                ((pt.cumulativeValue / series.totalValue) * 100.0).coerceIn(0.0, 100.0)
                            } else 0.0
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(accentColor.copy(alpha = 0.12f))
                                    .border(0.8.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("${testTagPrefix}_inspect_readout"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = pt.label.ifBlank { formatInspectTime(pt.timestampMs, series.isHourly) },
                                    style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = formatValue(pt.cumulativeValue),
                                    style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                    color = accentColor
                                )
                                Text(
                                    text = "+${formatValue(pt.bucketDelta)} · ${String.format(Locale.US, "%.0f%%", pctOfTotal)}",
                                    style = MonoValueSmall.copy(fontSize = 10.sp),
                                    color = tc.textMuted
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(204.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(tc.cardElevated.copy(alpha = 0.85f))
                        .border(
                            width = 0.8.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(accentColor.copy(alpha = 0.24f), tc.cardBorder.copy(alpha = 0.65f))
                            ),
                            shape = RoundedCornerShape(16.dp)
                        )
                ) {
                    if (!series.hasData || pts.size < 2) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = series.emptyMessage ?: "No data recorded in this window.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp)
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(54.dp)
                                    .fillMaxHeight()
                                    .padding(end = 6.dp)
                                    .testTag("${testTagPrefix}_y_axis"),
                                verticalArrangement = Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.End
                            ) {
                                yAxisTicks.forEach { tick ->
                                    Text(
                                        text = formatTick(tick),
                                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                                        color = tc.textMuted.copy(alpha = 0.85f),
                                        textAlign = TextAlign.End,
                                        maxLines = 1
                                    )
                                }
                            }

                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                val density = LocalDensity.current
                                val boxW = with(density) { maxWidth.toPx() }
                                val boxH = with(density) { maxHeight.toPx() }
                                val topPadPx = with(density) { 10.dp.toPx() }
                                val bottomPadPx = with(density) { 8.dp.toPx() }
                                val chartHPx = (boxH - topPadPx - bottomPadPx).coerceAtLeast(1f)
                                val baseBottomYPx = topPadPx + chartHPx

                                fun mapCoords(list: List<CumulativeCurvePoint>, pickY: (CumulativeCurvePoint) -> Double): List<Offset> =
                                    list.map { pt ->
                                        val xf = ((pt.timestampMs - series.startMs).toDouble() / spanMs.toDouble()).toFloat().coerceIn(0f, 1f)
                                        val yf = (pickY(pt) / animatedMax.toDouble()).toFloat().coerceIn(0f, 1f)
                                        Offset(xf * boxW, baseBottomYPx - yf * chartHPx)
                                    }

                                val coords = remember(pts, series.startMs, spanMs, animatedMax, boxW, boxH) {
                                    mapCoords(pts) { it.cumulativeValue }
                                }
                                val measuredCoords = remember(pts, series.startMs, spanMs, animatedMax, boxW, boxH, secondaryAccentColor) {
                                    if (secondaryAccentColor != null && series.recoveredTotalValue > 0.0) {
                                        mapCoords(pts) { it.measuredCumulativeValue }
                                    } else emptyList()
                                }
                                val ghostCoords = remember(ghostPts, series.startMs, spanMs, animatedMax, boxW, boxH) {
                                    if (ghostPts.size >= 2) mapCoords(ghostPts) { it.cumulativeValue } else emptyList()
                                }
                                val compareCoords = remember(comparePts, series.startMs, spanMs, animatedMax, boxW, boxH) {
                                    if (comparePts.size >= 2) mapCoords(comparePts) { it.cumulativeValue } else emptyList()
                                }
                                val latestPts by rememberUpdatedState(pts)
                                val latestStartMs by rememberUpdatedState(series.startMs)
                                val latestSpanMs by rememberUpdatedState(spanMs)
                                val latestBoxW by rememberUpdatedState(boxW)

                                fun updateInspectionAtX(touchX: Float) {
                                    val pList = latestPts
                                    val w = latestBoxW.coerceAtLeast(1f)
                                    if (pList.isEmpty()) return
                                    val frac = (touchX / w).coerceIn(0f, 1f)
                                    val targetMs = latestStartMs + (frac.toDouble() * latestSpanMs.toDouble()).toLong()
                                    val idx = CumulativeCurveEngine.findNearestIndexByTimestamp(pList, targetMs) ?: return
                                    inspectedTimestampMs = pList[idx].timestampMs
                                }

                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            detectTapGestures(onTap = { updateInspectionAtX(it.x) })
                                        }
                                        .pointerInput(Unit) {
                                            detectHorizontalDragGestures(
                                                onDragStart = { updateInspectionAtX(it.x) },
                                                onHorizontalDrag = { change, _ ->
                                                    change.consume()
                                                    updateInspectionAtX(change.position.x)
                                                }
                                            )
                                        }
                                ) {
                                    val w = size.width
                                    val h = size.height
                                    val topPad = 10.dp.toPx()
                                    val bottomPad = 8.dp.toPx()
                                    val chartH = (h - topPad - bottomPad).coerceAtLeast(1f)
                                    val baseBottomY = topPad + chartH
                                    val gridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                                    val tickCount = (yAxisTicks.size - 1).coerceAtLeast(1)

                                    for (idx in 0..tickCount) {
                                        val frac = idx.toFloat() / tickCount.toFloat()
                                        val y = topPad + chartH * frac
                                        drawLine(
                                            color = tc.cardBorder.copy(alpha = if (idx == tickCount) 0.36f else 0.16f),
                                            start = Offset(0f, y),
                                            end = Offset(w, y),
                                            strokeWidth = 0.85.dp.toPx(),
                                            pathEffect = if (idx == tickCount) null else gridDash
                                        )
                                    }

                                    // Previous-period dashed ghost curve
                                    if (ghostCoords.size >= 2) {
                                        val gPath = buildMonotonePath(ghostCoords, topPad, baseBottomY)
                                        drawPath(
                                            path = gPath,
                                            color = tc.textMuted.copy(alpha = 0.42f),
                                            style = Stroke(
                                                width = 1.6.dp.toPx(),
                                                cap = StrokeCap.Round,
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                                            )
                                        )
                                    }

                                    // Main cumulative line + area fill
                                    if (coords.size >= 2) {
                                        val linePath = buildMonotonePath(coords, topPad, baseBottomY)
                                        val fillPath = Path().apply {
                                            moveTo(coords.first().x, baseBottomY)
                                            lineTo(coords.first().x, coords.first().y)
                                            val segs = AdvancedNetworkEngine.computeMonotoneCubicSegments(
                                                xs = FloatArray(coords.size) { coords[it].x },
                                                ys = FloatArray(coords.size) { coords[it].y },
                                                minY = topPad,
                                                maxY = baseBottomY
                                            )
                                            for (seg in segs) {
                                                cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x1, seg.y1)
                                            }
                                            lineTo(coords.last().x, baseBottomY)
                                            close()
                                        }

                                        drawPath(
                                            path = fillPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    (secondaryAccentColor ?: accentColor).copy(alpha = 0.28f),
                                                    accentColor.copy(alpha = 0.06f),
                                                    Color.Transparent
                                                ),
                                                startY = topPad,
                                                endY = baseBottomY
                                            )
                                        )
                                        // Full-mode dashed amber total overlay when recovered time exists
                                        if (measuredCoords.size >= 2 && secondaryAccentColor != null) {
                                            val mPath = buildMonotonePath(measuredCoords, topPad, baseBottomY)
                                            drawPath(
                                                path = linePath,
                                                color = secondaryAccentColor,
                                                style = Stroke(
                                                    width = 2.2.dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round,
                                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                                                )
                                            )
                                            drawPath(
                                                path = mPath,
                                                color = accentColor,
                                                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )
                                        } else {
                                            drawPath(
                                                path = linePath,
                                                color = accentColor.copy(alpha = 0.22f),
                                                style = Stroke(width = 5.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )
                                            drawPath(
                                                path = linePath,
                                                color = accentColor,
                                                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )
                                        }
                                    }

                                    // Optional comparison curve (e.g., selected app vs whole device total)
                                    if (compareCoords.size >= 2 && compareAccentColor != null) {
                                        val cPath = buildMonotonePath(compareCoords, topPad, baseBottomY)
                                        val cFill = Path().apply {
                                            moveTo(compareCoords.first().x, baseBottomY)
                                            lineTo(compareCoords.first().x, compareCoords.first().y)
                                            val segs = AdvancedNetworkEngine.computeMonotoneCubicSegments(
                                                xs = FloatArray(compareCoords.size) { compareCoords[it].x },
                                                ys = FloatArray(compareCoords.size) { compareCoords[it].y },
                                                minY = topPad,
                                                maxY = baseBottomY
                                            )
                                            for (seg in segs) {
                                                cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x1, seg.y1)
                                            }
                                            lineTo(compareCoords.last().x, baseBottomY)
                                            close()
                                        }
                                        drawPath(
                                            path = cFill,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(compareAccentColor.copy(alpha = 0.24f), Color.Transparent),
                                                startY = topPad,
                                                endY = baseBottomY
                                            )
                                        )
                                        drawPath(
                                            path = cPath,
                                            color = compareAccentColor,
                                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )
                                    }

                                    // Inspection cursor
                                    if (clampedInspectedIdx != null && clampedInspectedIdx in coords.indices) {
                                        val sel = coords[clampedInspectedIdx]
                                        drawLine(
                                            color = accentColor.copy(alpha = 0.7f),
                                            start = Offset(sel.x, topPad),
                                            end = Offset(sel.x, baseBottomY),
                                            strokeWidth = 1.2.dp.toPx(),
                                            pathEffect = gridDash
                                        )
                                        drawCircle(accentColor.copy(alpha = 0.30f), 7.dp.toPx(), sel)
                                        drawCircle(accentColor, 3.5.dp.toPx(), sel)
                                        drawCircle(Color.White, 1.5.dp.toPx(), sel)
                                        if (compareCoords.size >= 2 && compareAccentColor != null && inspectedTimestampMs != null) {
                                            CumulativeCurveEngine.findNearestIndexByTimestamp(comparePts, inspectedTimestampMs!!)?.let { cIdx ->
                                                if (cIdx in compareCoords.indices) {
                                                    val cSel = compareCoords[cIdx]
                                                    drawCircle(compareAccentColor.copy(alpha = 0.30f), 6.5.dp.toPx(), cSel)
                                                    drawCircle(compareAccentColor, 3.2.dp.toPx(), cSel)
                                                    drawCircle(Color.White, 1.4.dp.toPx(), cSel)
                                                }
                                            }
                                        }
                                    }

                                    // Endpoint pulsing bloom
                                    val endPt = coords.last()
                                    val outerR = (6.5f + 4.5f * effectivePulse).dp.toPx()
                                    val dotColor = secondaryAccentColor?.takeIf { series.recoveredTotalValue > 0.0 } ?: accentColor
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(dotColor.copy(alpha = 0.42f + 0.24f * effectivePulse), Color.Transparent),
                                            center = endPt,
                                            radius = outerR
                                        ),
                                        radius = outerR,
                                        center = endPt
                                    )
                                    drawCircle(dotColor, 3.3.dp.toPx(), endPt)
                                    drawCircle(Color.White.copy(alpha = 0.9f), 1.4.dp.toPx(), endPt)
                                }

                                val endPt = coords.lastOrNull()
                                if (endPt != null) {
                                    var badgeW by remember { mutableFloatStateOf(with(density) { 96.dp.toPx() }) }
                                    var badgeH by remember { mutableFloatStateOf(with(density) { 24.dp.toPx() }) }
                                    val (bx, by) = AdvancedNetworkEngine.computeClampedBadgeOffsetPx(
                                        anchorX = endPt.x,
                                        anchorY = endPt.y,
                                        badgeWidth = badgeW,
                                        badgeHeight = badgeH,
                                        containerWidth = boxW,
                                        containerHeight = boxH,
                                        marginPx = with(density) { 4.dp.toPx() },
                                        gapPx = with(density) { 8.dp.toPx() }
                                    )
                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(bx.roundToInt(), by.roundToInt()) }
                                            .onSizeChanged {
                                                badgeW = it.width.toFloat()
                                                badgeH = it.height.toFloat()
                                            }
                                            .clip(RoundedCornerShape(50))
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                                            .border(0.9.dp, accentColor.copy(alpha = 0.65f), RoundedCornerShape(50))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                            .testTag("${testTagPrefix}_endpoint_badge")
                                    ) {
                                        Text(
                                            text = endpointBadgeText,
                                            style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = accentColor,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 54.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(startAxisLabel, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
                    Text(midAxisLabel, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
                    Text(endAxisLabel, style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = accentColor)
                }

                if (!secondarySeriesLabel.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = secondarySeriesLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryAccentColor ?: tc.amber
                    )
                }

                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.30f), modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = footerHint,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    if (!footerMeta.isNullOrBlank()) {
                        Text(
                            text = footerMeta,
                            style = MonoValueSmall.copy(fontSize = 10.sp),
                            color = tc.textMuted
                        )
                    }
                }
            }
        }
    }
}

private fun buildMonotonePath(coords: List<Offset>, minY: Float, maxY: Float): Path {
    val segs = AdvancedNetworkEngine.computeMonotoneCubicSegments(
        xs = FloatArray(coords.size) { coords[it].x },
        ys = FloatArray(coords.size) { coords[it].y },
        minY = minY,
        maxY = maxY
    )
    return Path().apply {
        moveTo(coords.first().x, coords.first().y)
        for (seg in segs) {
            cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x1, seg.y1)
        }
    }
}

private fun formatInspectTime(tsMs: Long, isHourly: Boolean): String =
    SimpleDateFormat(if (isHourly) "MMM d HH:00" else "MMM d", Locale.getDefault()).format(Date(tsMs))

/**
 * App Intelligence → Overview cumulative curve card supporting Screen time (Complete/Full),
 * Data used (Combined / Download / Upload), and Battery used (measured-only).
 */
@Composable
fun AppCumulativeCurveCard(
    packageName: String,
    series: CumulativeCurveSeries,
    selectedMetric: AppCumulativeMetric,
    onSelectMetric: (AppCumulativeMetric) -> Unit,
    selectedDataSubMetric: CumulativeVolumeMetric,
    onSelectDataSubMetric: (CumulativeVolumeMetric) -> Unit,
    selectedTransport: CumulativeTransportFilter = CumulativeTransportFilter.ALL,
    onSelectTransport: (CumulativeTransportFilter) -> Unit = {},
    timeFilterState: TimeFilterState,
    onTimeFilterStateChange: (TimeFilterState) -> Unit,
    displayMode: ScreenTimeDisplayMode,
    earliestDate: String?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val window = remember(timeFilterState, earliestDate) {
        resolveTimeFilter(timeFilterState, earliestDate = earliestDate)
    }

    val accent = when (selectedMetric) {
        AppCumulativeMetric.SCREEN_TIME -> tc.cyan
        AppCumulativeMetric.DATA_USED -> tc.networkTotal
        AppCumulativeMetric.BATTERY_USED -> tc.amber
    }

    val hasRecoveredOverlay = selectedMetric == AppCumulativeMetric.SCREEN_TIME &&
        displayMode == ScreenTimeDisplayMode.FULL &&
        series.recoveredTotalValue > 0.0

    val peakVal = maxOf(
        series.totalValue,
        series.ghostPoints.maxOfOrNull { it.cumulativeValue } ?: 0.0
    )
    val (axisMax, ticks) = remember(selectedMetric, peakVal) {
        when (selectedMetric) {
            AppCumulativeMetric.SCREEN_TIME -> CumulativeCurveEngine.computeDurationAxisTicks(peakVal.toLong(), 4)
            AppCumulativeMetric.DATA_USED -> {
                val (m, t) = AdvancedNetworkEngine.computeByteAxisTicks(peakVal.toLong(), 4)
                m.toDouble() to t.map { it.toDouble() }
            }
            AppCumulativeMetric.BATTERY_USED -> CumulativeCurveEngine.computeMahAxisTicks(peakVal, 4)
        }
    }

    val fmtValue: (Double) -> String = { v ->
        when (selectedMetric) {
            AppCumulativeMetric.SCREEN_TIME -> TimeAndFormatUtils.formatDurationSeconds(v.toLong().coerceAtLeast(0L))
            AppCumulativeMetric.DATA_USED -> TimeAndFormatUtils.formatBytes(v.toLong().coerceAtLeast(0L))
            AppCumulativeMetric.BATTERY_USED -> TimeAndFormatUtils.formatMah(v.coerceAtLeast(0.0))
        }
    }
    val fmtTick: (Double) -> String = { v ->
        when (selectedMetric) {
            AppCumulativeMetric.SCREEN_TIME -> CumulativeCurveEngine.formatAxisDuration(v)
            AppCumulativeMetric.DATA_USED -> AdvancedNetworkEngine.formatAxisBytes(v.toLong())
            AppCumulativeMetric.BATTERY_USED -> CumulativeCurveEngine.formatAxisMah(v)
        }
    }

    val deltaSuffix = series.deltaPct?.let { d ->
        val sign = if (d >= 0) "+" else ""
        " ($sign${String.format(Locale.US, "%.0f%%", d)})"
    }.orEmpty()

    val axisFmt = remember(series.isHourly) {
        SimpleDateFormat(if (series.isHourly) "MMM d HH:mm" else "MMM d", Locale.getDefault())
    }
    val startLbl = axisFmt.format(Date(series.startMs))
    val midLbl = axisFmt.format(Date((series.startMs + series.endMs) / 2L))
    val endLbl = if (window.endDate == TimeAndFormatUtils.todayLocalDate()) "Now" else axisFmt.format(Date(series.endMs))

    val subtitleText = when {
        hasRecoveredOverlay ->
            "Measured ${TimeAndFormatUtils.formatDurationSeconds(series.measuredTotalValue.toLong())} + Recovered ${TimeAndFormatUtils.formatDurationSeconds(series.recoveredTotalValue.toLong())}"
        selectedMetric == AppCumulativeMetric.BATTERY_USED ->
            "${window.label} • Measured-only attributed drain"
        else -> "${window.label} • ${window.spanLabel}"
    }

    CumulativeCurveCard(
        title = "Cumulative ${selectedMetric.label}",
        subtitle = if (selectedMetric == AppCumulativeMetric.DATA_USED) {
            "${window.label} • ${selectedTransport.label} · ${selectedDataSubMetric.label}"
        } else subtitleText,
        series = series,
        accentColor = accent,
        secondaryAccentColor = if (hasRecoveredOverlay) tc.amber else null,
        secondarySeriesLabel = if (hasRecoveredOverlay) {
            "Solid cyan: Measured · Dashed amber: Full (Measured + Recovered)"
        } else null,
        yAxisTicks = ticks,
        axisMax = axisMax,
        formatValue = fmtValue,
        formatTick = fmtTick,
        endpointBadgeText = "${fmtValue(series.totalValue)}$deltaSuffix",
        startAxisLabel = startLbl,
        midAxisLabel = midLbl,
        endAxisLabel = endLbl,
        badgeText = if (series.isHourly) "Hourly" else "Daily",
        footerHint = if (series.ghostPoints.size >= 2) {
            "Dashed grey: prior ${window.dayCount}d • Tap/drag to inspect"
        } else "Tap or drag curve to inspect date, cumulative & delta",
        footerMeta = "${series.points.size} pts",
        resetKey = listOf(packageName, selectedMetric, selectedDataSubMetric, selectedTransport, timeFilterState),
        testTagPrefix = "app_detail_cumulative_curve",
        modifier = modifier,
        headerControls = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GuruSegmentedBar(
                    items = AppCumulativeMetric.entries.map { it.label },
                    selectedIndex = AppCumulativeMetric.entries.indexOf(selectedMetric).coerceAtLeast(0),
                    onSelect = { idx -> onSelectMetric(AppCumulativeMetric.entries[idx]) },
                    testTags = AppCumulativeMetric.entries.map { "app_detail_cumulative_curve_metric_${it.key}" },
                    activeColor = accent
                )
                if (selectedMetric == AppCumulativeMetric.DATA_USED) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                CumulativeVolumeMetric.COMBINED to "Combined",
                                CumulativeVolumeMetric.DOWNLOAD to "↓ Down",
                                CumulativeVolumeMetric.UPLOAD to "↑ Up"
                            ).forEach { (opt, lbl) ->
                                FilterChip(
                                    selected = selectedDataSubMetric == opt,
                                    onClick = { onSelectDataSubMetric(opt) },
                                    label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = tc.networkTotal.copy(alpha = 0.2f),
                                        selectedLabelColor = tc.networkTotal
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("app_detail_cumulative_curve_data_${opt.key}")
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CumulativeTransportFilter.entries.forEach { tr ->
                                FilterChip(
                                    selected = selectedTransport == tr,
                                    onClick = { onSelectTransport(tr) },
                                    label = { Text(tr.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = tc.cyan.copy(alpha = 0.2f),
                                        selectedLabelColor = tc.cyan
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("app_detail_cumulative_curve_transport_${tr.key.lowercase()}")
                                )
                            }
                        }
                    }
                }
                StandardTimeFilterBar(
                    state = timeFilterState,
                    onStateChange = onTimeFilterStateChange,
                    earliestDate = earliestDate,
                    testTagPrefix = "app_detail_cumulative_filter",
                    showNavigator = false
                )
            }
        }
    )
}
