package com.traveldna.app.trip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate

@Composable
internal fun TripSummaryCard(trip: Trip, enabled: Boolean, onClick: () -> Unit) {
    val start = remember(trip.startDate) { LocalDate.parse(trip.startDate) }
    val end = remember(trip.endDate) { LocalDate.parse(trip.endDate) }
    val days = remember(start, end) { TripDays(start, end).count }
    val dates = remember(start, end) {
        fun month(date: LocalDate) = date.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
        when {
            start == end -> "${start.day} ${month(start)} ${start.year}"
            start.year != end.year -> "${start.day} ${month(start)} ${start.year} – ${end.day} ${month(end)} ${end.year}"
            start.month == end.month -> "${start.day}–${end.day} ${month(end)} ${end.year}"
            else -> "${start.day} ${month(start)} – ${end.day} ${month(end)} ${end.year}"
        }
    }
    Card(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Box(Modifier.fillMaxWidth().height(112.dp)) {
            TripCoverPlaceholder(Modifier.matchParentSize())
            Surface(modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Text("$days ${if (days == 1) "day" else "days"}", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(trip.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (trip.access != TripRole.OWNER) Text(trip.access.label, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
                Text(dates, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("→", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun TripCoverPlaceholder(modifier: Modifier) {
    val sky = MaterialTheme.colorScheme.secondaryContainer
    val distant = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    val near = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    val sun = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    // Reserve cover space without remote image requests until trip photos are supported.
    Canvas(modifier) {
        drawRect(sky)
        drawCircle(sun, radius = size.height * 0.24f, center = Offset(size.width * 0.24f, size.height * 0.34f))
        drawPath(Path().apply {
            moveTo(0f, size.height * 0.8f)
            cubicTo(size.width * 0.28f, -size.height * 0.2f, size.width * 0.48f, size.height * 1.15f,
                size.width * 0.75f, size.height * 0.48f)
            quadraticTo(size.width * 0.9f, size.height * 0.15f, size.width, size.height * 0.6f)
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }, distant)
        drawPath(Path().apply {
            moveTo(0f, size.height)
            cubicTo(size.width * 0.32f, size.height * 0.3f, size.width * 0.52f, size.height * 1.35f,
                size.width, size.height * 0.5f)
            lineTo(size.width, size.height); close()
        }, near)
    }
}
