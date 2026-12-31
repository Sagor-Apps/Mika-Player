package dev.sagor.mika.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sagor.mika.model.Song
import dev.sagor.mika.ui.icons.MikaIcons
import dev.sagor.mika.ui.theme.mikaScaledIcon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class DonutSegmentItem(
    val label: String,
    val count: Int,
    val color: Color,
    val detail: String = ""
)

@Composable
fun StatsGlassCard(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    MikaClaySurface(
        cornerRadius = 18.dp,
        tintColor = accent,
        tintStrength = 0.09f,
        elevationDp = 6.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (icon != null) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(mikaScaledIcon(14.dp))
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
fun StatsSummaryTile(
    value: String,
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val container = tint.copy(alpha = 0.09f).compositeOver(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = RoundedCornerShape(12.dp),
        color = container,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.22f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(mikaScaledIcon(14.dp))
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatsCuteMetricCard(
    value: String,
    label: String,
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val container = tint.copy(alpha = 0.08f).compositeOver(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = RoundedCornerShape(12.dp),
        color = container,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.22f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(mikaScaledIcon(13.dp))
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatsMetricPill(
    value: String,
    label: String,
    icon: ImageVector? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    StatsCuteMetricCard(
        value = value,
        label = label,
        icon = icon ?: MikaIcons.Chart,
        tint = tint,
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
fun MonthsBarChart(
    monthlyCounts: IntArray,
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val labels = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    val maxVal = (monthlyCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    val peakIdx = monthlyCounts.indices.maxByOrNull { monthlyCounts[it] } ?: -1
    val trackBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val guideColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
        ) {
            val topPad = 8.dp.toPx()
            val usableH = (size.height - topPad).coerceAtLeast(1f)
            // Subtle horizontal guide lines
            for (step in listOf(0.5f, 1f)) {
                val y = topPad + usableH * (1f - step)
                drawLine(
                    color = guideColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.75.dp.toPx()
                )
            }
            val count = 12
            val slotW = size.width / count
            val barW = (slotW * 0.56f).coerceIn(6.dp.toPx(), 18.dp.toPx())
            for (i in 0 until count) {
                val x = i * slotW + (slotW - barW) / 2f
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(x, topPad),
                    size = Size(barW, usableH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
                val valCount = monthlyCounts.getOrElse(i) { 0 }
                if (valCount > 0) {
                    val isPeak = i == peakIdx
                    val ratio = (valCount.toFloat() / maxVal.toFloat()).coerceIn(0.10f, 1f) * progress
                    val barH = (usableH * ratio).coerceAtLeast(6.dp.toPx())
                    val topY = size.height - barH
                    if (isPeak) {
                        drawRoundRect(
                            color = accent.copy(alpha = 0.22f),
                            topLeft = Offset(x - 2.dp.toPx(), topY - 2.dp.toPx()),
                            size = Size(barW + 4.dp.toPx(), barH + 2.dp.toPx()),
                            cornerRadius = CornerRadius(barW / 2f + 2.dp.toPx(), barW / 2f + 2.dp.toPx())
                        )
                    }
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            if (isPeak) listOf(secondaryAccent, accent)
                            else listOf(secondaryAccent.copy(alpha = 0.76f), accent.copy(alpha = 0.62f))
                        ),
                        topLeft = Offset(x, topY),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                    if (isPeak) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.90f),
                            radius = 2.dp.toPx(),
                            center = Offset(x + barW / 2f, topY + barW / 2f)
                        )
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            labels.forEachIndexed { idx, m ->
                val isPeak = (monthlyCounts.getOrElse(idx) { 0 } > 0) && idx == peakIdx
                Text(
                    text = m,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isPeak) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun HourlyBarChart(
    hourCounts: IntArray,
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val maxVal = (hourCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    val peakIdx = hourCounts.indices.maxByOrNull { hourCounts[it] } ?: -1
    val trackBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val guideColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    val axisLabels = listOf(0 to "12a", 6 to "6a", 12 to "12p", 18 to "6p", 23 to "11p")

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(114.dp)
        ) {
            val topPad = 8.dp.toPx()
            val usableH = (size.height - topPad).coerceAtLeast(1f)
            for (step in listOf(0.5f, 1f)) {
                val y = topPad + usableH * (1f - step)
                drawLine(
                    color = guideColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.75.dp.toPx()
                )
            }
            val count = 24
            val slotW = size.width / count
            val barW = (slotW * 0.62f).coerceIn(4.dp.toPx(), 11.dp.toPx())
            for (i in 0 until count) {
                val x = i * slotW + (slotW - barW) / 2f
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(x, topPad),
                    size = Size(barW, usableH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
                val valCount = hourCounts.getOrElse(i) { 0 }
                if (valCount > 0) {
                    val isPeak = i == peakIdx
                    val ratio = (valCount.toFloat() / maxVal.toFloat()).coerceIn(0.08f, 1f) * progress
                    val barH = (usableH * ratio).coerceAtLeast(6.dp.toPx())
                    val topY = size.height - barH
                    if (isPeak) {
                        drawCircle(
                            color = accent.copy(alpha = 0.28f),
                            radius = 5.dp.toPx(),
                            center = Offset(x + barW / 2f, topY)
                        )
                    }
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            if (isPeak) listOf(secondaryAccent, accent)
                            else listOf(secondaryAccent.copy(alpha = 0.75f), accent.copy(alpha = 0.65f))
                        ),
                        topLeft = Offset(x, topY),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            axisLabels.forEach { (_, label) ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun WeeklyPulseBarChart(
    dayLabels: List<String>,
    dayCounts: IntArray,
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val safeLabels = if (dayLabels.size == 7) dayLabels else listOf("S", "M", "T", "W", "T", "F", "S")
    val maxVal = (dayCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    val peakIdx = dayCounts.indices.maxByOrNull { dayCounts[it] } ?: -1
    val trackBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val guideColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (i in 0 until 7) {
                val c = dayCounts.getOrElse(i) { 0 }
                val isPeak = c > 0 && i == peakIdx
                Text(
                    text = if (c > 0) "$c" else "·",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isPeak) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = when {
                        isPeak -> accent
                        c > 0 -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(98.dp)
        ) {
            val usableH = (size.height - 4.dp.toPx()).coerceAtLeast(1f)
            drawLine(
                color = guideColor,
                start = Offset(0f, 4.dp.toPx() + usableH * 0.5f),
                end = Offset(size.width, 4.dp.toPx() + usableH * 0.5f),
                strokeWidth = 0.75.dp.toPx()
            )
            val slotW = size.width / 7f
            val barW = (slotW * 0.48f).coerceIn(12.dp.toPx(), 26.dp.toPx())
            for (i in 0 until 7) {
                val x = i * slotW + (slotW - barW) / 2f
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(x, 4.dp.toPx()),
                    size = Size(barW, usableH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
                val valCount = dayCounts.getOrElse(i) { 0 }
                if (valCount > 0) {
                    val isPeak = i == peakIdx
                    val ratio = (valCount.toFloat() / maxVal.toFloat()).coerceIn(0.12f, 1f) * progress
                    val barH = (usableH * ratio).coerceAtLeast(8.dp.toPx())
                    val topY = size.height - barH
                    if (isPeak) {
                        drawRoundRect(
                            color = accent.copy(alpha = 0.20f),
                            topLeft = Offset(x - 2.5.dp.toPx(), topY - 2.5.dp.toPx()),
                            size = Size(barW + 5.dp.toPx(), barH + 2.5.dp.toPx()),
                            cornerRadius = CornerRadius(barW / 2f + 2.dp.toPx(), barW / 2f + 2.dp.toPx())
                        )
                    }
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            if (isPeak) listOf(accent, secondaryAccent)
                            else listOf(accent.copy(alpha = 0.80f), secondaryAccent.copy(alpha = 0.58f))
                        ),
                        topLeft = Offset(x, topY),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            safeLabels.forEachIndexed { i, label ->
                val isPeak = (dayCounts.getOrElse(i) { 0 } > 0) && i == peakIdx
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isPeak) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun TotalListensAreaChart(
    points: List<Float>,
    startLabel: String,
    midLabel: String,
    endLabel: String,
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val safePoints = if (points.size >= 2) points else listOf(0f, points.firstOrNull() ?: 1f)
    val maxVal = (safePoints.maxOrNull() ?: 1f).coerceAtLeast(1f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
        ) {
            val topPad = 10.dp.toPx()
            val bottomPad = 10.dp.toPx()
            val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            for (g in 0..3) {
                val gy = topPad + usableH * (g / 3f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1.dp.toPx()
                )
            }
            val stepX = size.width / (safePoints.size - 1).coerceAtLeast(1)
            val offsets = safePoints.mapIndexed { idx, v ->
                val norm = (v / maxVal).coerceIn(0f, 1f) * progress
                Offset(idx * stepX, topPad + usableH * (1f - norm))
            }
            val linePath = Path().apply {
                moveTo(offsets.first().x, offsets.first().y)
                for (i in 0 until offsets.lastIndex) {
                    val mx = (offsets[i].x + offsets[i + 1].x) / 2f
                    cubicTo(mx, offsets[i].y, mx, offsets[i + 1].y, offsets[i + 1].x, offsets[i + 1].y)
                }
            }
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(offsets.last().x, topPad + usableH)
                lineTo(offsets.first().x, topPad + usableH)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(accent.copy(alpha = 0.34f), secondaryAccent.copy(alpha = 0.10f), Color.Transparent)
                )
            )
            drawPath(
                path = linePath,
                brush = Brush.horizontalGradient(listOf(accent, secondaryAccent)),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
            val endPt = offsets.last()
            drawCircle(color = accent.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = endPt)
            drawCircle(color = accent, radius = 4.dp.toPx(), center = endPt)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(startLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(midLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(endLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun DaysHeatmapGrid(
    weeks: List<IntArray>, // each week has 7 days (Sun..Sat)
    monthHeaders: List<String>,
    accent: Color
) {
    val maxDay = weeks.maxOfOrNull { w -> w.maxOrNull() ?: 0 }?.coerceAtLeast(1) ?: 1
    val emptyCell = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 18.dp, end = 4.dp)) {
                listOf("S", "M", "T", "W", "T", "F", "S").forEach { d ->
                    Box(modifier = Modifier.size(12.dp), contentAlignment = Alignment.Center) {
                        Text(d, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            weeks.forEachIndexed { wIdx, weekCounts ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = monthHeaders.getOrElse(wIdx) { "" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.height(14.dp)
                    )
                    for (dayIdx in 0 until 7) {
                        val c = weekCounts.getOrElse(dayIdx) { 0 }
                        val levelAlpha = when {
                            c <= 0 -> 0f
                            else -> (0.25f + 0.75f * (c.toFloat() / maxDay.toFloat())).coerceIn(0.25f, 1f)
                        }
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(if (c <= 0) emptyCell else accent.copy(alpha = levelAlpha))
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            listOf(0f, 0.28f, 0.52f, 0.76f, 1f).forEach { a ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (a == 0f) emptyCell else accent.copy(alpha = a))
                )
            }
            Spacer(Modifier.width(6.dp))
            Text("More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ListeningClockRadialChart(
    hourCounts: IntArray, // 24 hours 0..23
    peakHourLabel: String,
    peakDayLabel: String,
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val maxHour = (hourCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    val peakHourIndex = hourCounts.indices.maxByOrNull { hourCounts[it] } ?: -1
    val hasAnyPlays = (hourCounts.maxOrNull() ?: 0) > 0
    val outerRingColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.045f)
    val guideRingColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val innerHoleColor = MaterialTheme.colorScheme.surfaceContainerLow
    val slateTint = lerp(accent, MaterialTheme.colorScheme.onSurfaceVariant, 0.38f)
    val peakTint = lerp(secondaryAccent, accent, 0.25f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("listening_clock_radial_chart"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(254.dp),
            contentAlignment = Alignment.Center
        ) {
            // Cardinal compass labels positioned snugly around the dial
            Text(
                text = "12 AM",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.TopCenter)
            )
            Text(
                text = "12 PM",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
            Text(
                text = "6 PM",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
            )
            Text(
                text = "6 AM",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
            )

            Box(
                modifier = Modifier.size(214.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outerRadius = size.minDimension * 0.47f
                    val innerRadius = size.minDimension * 0.255f
                    val maxBarLen = (outerRadius - innerRadius - 9.dp.toPx()).coerceAtLeast(12f)

                    // Soft radial dial backdrop
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.08f),
                                outerRingColor,
                                Color.Transparent
                            ),
                            center = Offset(cx, cy),
                            radius = outerRadius + 6.dp.toPx()
                        ),
                        radius = outerRadius + 6.dp.toPx(),
                        center = Offset(cx, cy)
                    )

                    // Outer dial rim + concentric guide rings
                    drawCircle(
                        color = guideRingColor.copy(alpha = 0.42f),
                        radius = outerRadius,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx())
                    )
                    for (frac in listOf(0.35f, 0.68f)) {
                        drawCircle(
                            color = guideRingColor.copy(alpha = 0.25f),
                            radius = innerRadius + maxBarLen * frac,
                            center = Offset(cx, cy),
                            style = Stroke(width = 0.8.dp.toPx())
                        )
                    }

                    // 24 perimeter clock tick marks (major every 6 hours)
                    val wedgeStepDeg = 360f / 24f
                    for (h in 0 until 24) {
                        val isCardinal = h % 6 == 0
                        val tickLen = if (isCardinal) 6.dp.toPx() else 3.dp.toPx()
                        rotate(degrees = h * wedgeStepDeg, pivot = Offset(cx, cy)) {
                            drawLine(
                                color = if (isCardinal) accent.copy(alpha = 0.55f) else tickColor,
                                start = Offset(cx, cy - outerRadius),
                                end = Offset(cx, cy - outerRadius + tickLen),
                                strokeWidth = if (isCardinal) 1.8.dp.toPx() else 1.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    // 24 outward radial bars starting at 12 AM (top) clockwise
                    val innerBaseW = ((2f * PI.toFloat() * innerRadius) / 24f) * 0.48f
                    val wedgePath = Path()
                    for (h in 0 until 24) {
                        val count = hourCounts.getOrElse(h) { 0 }
                        val angleDeg = h * wedgeStepDeg
                        if (count <= 0) {
                            // Tiny subtle resting tick so the 24-hour rhythm stays legible
                            rotate(degrees = angleDeg, pivot = Offset(cx, cy)) {
                                drawLine(
                                    color = tickColor.copy(alpha = 0.22f),
                                    start = Offset(cx, cy - innerRadius - 2.dp.toPx()),
                                    end = Offset(cx, cy - innerRadius - 6.dp.toPx()),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                            continue
                        }
                        val intensity = (count.toFloat() / maxHour.toFloat()).coerceIn(0f, 1f)
                        val isPeak = hasAnyPlays && h == peakHourIndex
                        val barLen = (maxBarLen * (0.18f + 0.82f * intensity) * progress).coerceAtLeast(4.dp.toPx())
                        val rOut = innerRadius + barLen
                        val outerW = ((2f * PI.toFloat() * rOut) / 24f) * 0.72f
                        val outerTint = if (isPeak) peakTint else lerp(slateTint, peakTint, (intensity * 0.88f).coerceIn(0f, 1f))
                        val innerTint = outerTint.copy(alpha = 0.36f + 0.25f * intensity)

                        rotate(degrees = angleDeg, pivot = Offset(cx, cy)) {
                            val topY = cy - rOut
                            val botY = cy - innerRadius
                            val halfIn = innerBaseW / 2f
                            val halfOut = outerW / 2f
                            wedgePath.reset()
                            wedgePath.moveTo(cx - halfIn, botY)
                            wedgePath.lineTo(cx - halfOut, topY)
                            wedgePath.lineTo(cx + halfOut, topY)
                            wedgePath.lineTo(cx + halfIn, botY)
                            wedgePath.close()

                            if (isPeak) {
                                drawCircle(
                                    color = accent.copy(alpha = 0.28f),
                                    radius = 8.dp.toPx(),
                                    center = Offset(cx, topY)
                                )
                            }
                            drawPath(
                                path = wedgePath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        outerTint.copy(alpha = 0.72f + 0.28f * intensity),
                                        innerTint
                                    ),
                                    startY = topY,
                                    endY = botY
                                )
                            )
                            if (isPeak) {
                                drawCircle(
                                    color = Color.White,
                                    radius = 3.dp.toPx(),
                                    center = Offset(cx, topY)
                                )
                            }
                        }
                    }

                    // Double-ring inner center dial disc
                    drawCircle(
                        color = innerHoleColor,
                        radius = innerRadius,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = accent.copy(alpha = 0.28f),
                        radius = innerRadius,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    drawCircle(
                        color = accent.copy(alpha = 0.12f),
                        radius = innerRadius - 4.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 0.75.dp.toPx())
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = peakHourLabel,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Text(
                        text = "Top",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp
                        ),
                        color = accent
                    )
                }
            }
        }

        // Sleek compact legend + busiest day badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = accent.copy(alpha = 0.12f),
                border = BorderStroke(0.75.dp, accent.copy(alpha = 0.26f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Text(
                        text = "Top day · $peakDayLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                        maxLines = 1
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Quiet",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .width(42.dp)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(slateTint.copy(alpha = 0.28f), peakTint)
                            )
                        )
                )
                Text(
                    text = "Peak",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun WeekdayBarChart(
    weekdayCounts: IntArray, // 7 days Sun..Sat
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val labels = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    val maxDay = (weekdayCounts.maxOrNull() ?: 0).coerceAtLeast(1)
    val peakIndex = weekdayCounts.indices.maxByOrNull { weekdayCounts[it] } ?: -1
    val hasAny = (weekdayCounts.maxOrNull() ?: 0) > 0
    val baseBarColor = lerp(accent, MaterialTheme.colorScheme.onSurfaceVariant, 0.42f)
    val peakBarColor = lerp(accent, secondaryAccent, 0.30f)
    val emptyBarColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    val guideColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("listening_clock_weekday_chart"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            for (i in 0 until 7) {
                val v = weekdayCounts.getOrElse(i) { 0 }
                val isPeak = hasAny && v > 0 && i == peakIndex
                Text(
                    text = if (v > 0) "$v" else "",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = if (isPeak) FontWeight.ExtraBold else FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (isPeak) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
        ) {
            val topPad = 4.dp.toPx()
            val usableH = (size.height - topPad).coerceAtLeast(1f)
            drawLine(
                color = guideColor,
                start = Offset(0f, topPad + usableH * 0.5f),
                end = Offset(size.width, topPad + usableH * 0.5f),
                strokeWidth = 0.75.dp.toPx()
            )
            drawLine(
                color = guideColor.copy(alpha = 0.45f),
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx()
            )
            val slotW = size.width / 7f
            val barW = (slotW * 0.54f).coerceIn(18.dp.toPx(), 32.dp.toPx())
            val corner = CornerRadius(8.dp.toPx(), 8.dp.toPx())
            for (i in 0 until 7) {
                val x = i * slotW + (slotW - barW) / 2f
                val v = weekdayCounts.getOrElse(i) { 0 }
                drawRoundRect(
                    color = emptyBarColor,
                    topLeft = Offset(x, topPad),
                    size = Size(barW, usableH),
                    cornerRadius = corner
                )
                if (v > 0) {
                    val ratio = (v.toFloat() / maxDay.toFloat()).coerceIn(0.20f, 1f) * progress
                    val h = (usableH * ratio).coerceAtLeast(12.dp.toPx())
                    val topY = size.height - h
                    val isPeak = i == peakIndex
                    if (isPeak) {
                        drawRoundRect(
                            color = accent.copy(alpha = 0.20f),
                            topLeft = Offset(x - 2.dp.toPx(), topY - 2.dp.toPx()),
                            size = Size(barW + 4.dp.toPx(), h + 2.dp.toPx()),
                            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                        )
                    }
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            if (isPeak) listOf(peakBarColor, accent)
                            else listOf(baseBarColor.copy(alpha = 0.78f), baseBarColor.copy(alpha = 0.46f))
                        ),
                        topLeft = Offset(x, topY),
                        size = Size(barW, h),
                        cornerRadius = corner
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, d ->
                val isPeak = hasAny && (weekdayCounts.getOrElse(i) { 0 } > 0) && i == peakIndex
                Text(
                    text = d,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isPeak) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun DayHourMatrixHeatmap(
    matrix: Array<IntArray>, // 7 rows x 24 cols
    accent: Color
) {
    val maxVal = matrix.maxOfOrNull { row -> row.maxOrNull() ?: 0 }?.coerceAtLeast(1) ?: 1
    val hasAny = (matrix.maxOfOrNull { row -> row.maxOrNull() ?: 0 } ?: 0) > 0
    val emptyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.065f)
    val activeBase = lerp(accent, MaterialTheme.colorScheme.onSurfaceVariant, 0.30f)
    val days = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("listening_clock_heatmap"),
        verticalArrangement = Arrangement.spacedBy(3.5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 34.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("00", "03", "06", "09", "12", "15", "18", "21").forEach { h ->
                Text(
                    text = h,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        days.forEachIndexed { dIdx, dLabel ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.5.dp)
            ) {
                Text(
                    text = dLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(32.dp)
                )
                for (h in 0 until 24) {
                    val v = matrix.getOrNull(dIdx)?.getOrNull(h) ?: 0
                    val norm = if (v <= 0) 0f else (v.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val isPeakCell = hasAny && v == maxVal
                    val cellColor = if (v <= 0) {
                        emptyColor
                    } else {
                        lerp(activeBase.copy(alpha = 0.24f), accent.copy(alpha = 0.98f), norm)
                    }
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = cellColor,
                        border = if (isPeakCell) BorderStroke(1.dp, Color.White.copy(alpha = 0.72f)) else null,
                        modifier = Modifier
                            .weight(1f)
                            .height(14.dp)
                    ) {}
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Less",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(5.dp))
            listOf(0f, 0.28f, 0.54f, 0.78f, 1f).forEach { a ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 1.5.dp)
                        .size(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (a == 0f) emptyColor else lerp(activeBase.copy(alpha = 0.24f), accent, a))
                )
            }
            Spacer(Modifier.width(5.dp))
            Text(
                text = "More",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun MultiSegmentDonutCard(
    title: String,
    subtitle: String,
    centerValue: String,
    centerLabel: String,
    segments: List<DonutSegmentItem>,
    icon: ImageVector,
    progress: Float,
    footerContent: (@Composable () -> Unit)? = null
) {
    val total = segments.sumOf { it.count }.coerceAtLeast(1)
    val accent = segments.firstOrNull()?.color ?: MaterialTheme.colorScheme.primary

    StatsGlassCard(
        title = title,
        subtitle = subtitle,
        icon = icon,
        accent = accent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(106.dp),
                contentAlignment = Alignment.Center
            ) {
                val trackRingColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                    val strokeW = 15.dp.toPx()
                    drawCircle(
                        color = trackRingColor,
                        radius = size.minDimension / 2f,
                        style = Stroke(width = strokeW)
                    )
                    var startAngle = -90f
                    segments.forEach { seg ->
                        val sweep = (seg.count.toFloat() / total.toFloat()) * 360f * progress
                        if (sweep > 1f) {
                            drawArc(
                                color = seg.color,
                                startAngle = startAngle,
                                sweepAngle = (sweep - 3.5f).coerceAtLeast(1f),
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }
                        startAngle += sweep
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = centerValue,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Text(
                        text = centerLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                segments.take(6).forEach { seg ->
                    val pct = ((seg.count.toFloat() / total.toFloat()) * 100f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(seg.color)
                            )
                            Text(
                                text = seg.label,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (seg.detail.isNotBlank()) seg.detail else "${pct.toInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
        footerContent?.invoke()
    }
}

@Composable
fun ListenTimeGaugeCard(
    totalListenText: String,
    libraryDurationText: String,
    ratioPercent: Int,
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val sweepFraction = (ratioPercent.coerceIn(5, 100) / 100f) * progress

    StatsGlassCard(
        title = "Total Listen Time",
        subtitle = "Library duration $libraryDurationText",
        icon = MikaIcons.Clock,
        accent = accent
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(144.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(130.dp)) {
                val strokeW = 15.dp.toPx()
                drawArc(
                    color = trackColor,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                drawArc(
                    brush = Brush.sweepGradient(listOf(accent, secondaryAccent, accent)),
                    startAngle = 135f,
                    sweepAngle = 270f * sweepFraction,
                    useCenter = false,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                // Soft inner guide ring
                drawCircle(
                    color = accent.copy(alpha = 0.14f),
                    radius = (size.minDimension / 2f) - strokeW * 1.15f,
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = totalListenText,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Text(
                    text = "${ratioPercent}% of library",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun YearDistributionChart(
    decadeCounts: List<Pair<String, Int>>,
    accent: Color,
    secondaryAccent: Color,
    progress: Float
) {
    val maxVal = (decadeCounts.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
    val trackBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(78.dp)
        ) {
            val count = decadeCounts.size.coerceAtLeast(1)
            val slotW = size.width / count
            val barW = (slotW * 0.42f).coerceIn(14.dp.toPx(), 34.dp.toPx())
            decadeCounts.forEachIndexed { idx, (_, value) ->
                val x = idx * slotW + (slotW - barW) / 2f
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(x, 2.dp.toPx()),
                    size = Size(barW, size.height - 2.dp.toPx()),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                )
                if (value > 0) {
                    val h = ((size.height - 2.dp.toPx()) * (value.toFloat() / maxVal) * progress).coerceAtLeast(8.dp.toPx())
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(secondaryAccent, accent)),
                        topLeft = Offset(x, size.height - h),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            decadeCounts.forEach { (label, _) ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun StatsSongRankRow(
    rank: Int?,
    song: Song,
    trailingText: String,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (rank != null) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (rank <= 3) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$rank",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (rank <= 3) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(7.dp))
        }
        TrackArtwork(
            song = song,
            cornerRadius = 8.dp,
            bitmapSizePx = 112,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist.ifBlank { "Unknown Artist" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = trailingText,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1
        )
    }
}
