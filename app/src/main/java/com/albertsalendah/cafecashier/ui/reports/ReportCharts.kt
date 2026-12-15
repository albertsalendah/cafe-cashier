package com.albertsalendah.cafecashier.ui.reports

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// A plain bar chart drawn with Compose (no chart library). Bars start at zero, so a bar's height is honest.
// A bar of 0 is drawn as a thin line so quiet days and hours still show. [barLabels], when given, go under
// each bar (the weekdays); otherwise [startLabel] and [endLabel] mark the two ends.
@Composable
fun BarChart(
    values: List<Long>,
    description: String,
    modifier: Modifier = Modifier,
    startLabel: String = "",
    endLabel: String = "",
    barLabels: List<String> = emptyList()
) {
    val barColor = MaterialTheme.colorScheme.primary
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
            val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
            val slot = size.width / values.size.coerceAtLeast(1)
            val gap = if (slot > 6f) 2.dp.toPx() else 0.5f
            val minHeight = 1.5.dp.toPx()
            values.forEachIndexed { i, v ->
                val h = if (v <= 0L) minHeight else (size.height * v / max).toFloat().coerceAtLeast(minHeight)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(i * slot + gap / 2, size.height - h),
                    size = Size((slot - gap).coerceAtLeast(1f), h),
                    cornerRadius = CornerRadius(1.5.dp.toPx())
                )
            }
            drawLine(lineColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        }
        if (barLabels.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                barLabels.forEach {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        } else if (startLabel.isNotEmpty() || endLabel.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(startLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(endLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
