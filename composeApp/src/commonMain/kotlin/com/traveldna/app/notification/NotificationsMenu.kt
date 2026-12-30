package com.traveldna.app.notification

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
internal fun NotificationsMenu(store: NotificationsState, expanded: Boolean, onExpanded: (Boolean) -> Unit,
    onNavigate: (NotificationDestination) -> Unit) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(store, expanded) { if (expanded) store.loadPage() }
    Box {
        IconButton(onClick = { onExpanded(!expanded) }, modifier = Modifier.semantics {
            contentDescription = "Notifications, ${state.unreadCount} unread"
        }) {
            BadgedBox(badge = { if (state.unreadCount > 0) Badge { Text(if (state.unreadCount > 99) "99+" else state.unreadCount.toString()) } }) {
                val color = MaterialTheme.colorScheme.primary
                Canvas(Modifier.size(24.dp)) {
                    val sx = size.width / 24f
                    val sy = size.height / 24f
                    val bell = Path().apply {
                        moveTo(5 * sx, 17 * sy); lineTo(7 * sx, 14 * sy); lineTo(7 * sx, 9 * sy)
                        cubicTo(7 * sx, 2 * sy, 17 * sx, 2 * sy, 17 * sx, 9 * sy)
                        lineTo(17 * sx, 14 * sy); lineTo(19 * sx, 17 * sy); close()
                    }
                    drawPath(bell, color, style = Stroke(1.7.dp.toPx()))
                    drawLine(color, Offset(10 * sx, 21 * sy), Offset(14 * sx, 21 * sy), 1.7.dp.toPx())
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpanded(false) },
            containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.width(320.dp).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Notifications", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(enabled = !state.busy, onClick = { scope.launch { store.loadPage() } }) { Text("Refresh") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.unreadOnly, enabled = !state.busy,
                        onClick = { scope.launch { store.selectFilter(true) } }, label = { Text("Unread") })
                    FilterChip(selected = !state.unreadOnly, enabled = !state.busy,
                        onClick = { scope.launch { store.selectFilter(false) } }, label = { Text("All") })
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (state.loaded && state.items.isEmpty()) Text(if (state.unreadOnly) "You're all caught up." else "No notifications yet.", Modifier.padding(vertical = 20.dp))
                // At most 20 rows: use DropdownMenu's scrolling and avoid lazy-layout intrinsic queries.
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (item in state.items) {
                        key(item.id) {
                            Surface(color = if (item.read) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.small) {
                                Row(Modifier.fillMaxWidth().clickable(enabled = !state.busy) {
                                    scope.launch { store.open(item)?.let { onExpanded(false); onNavigate(it) } }
                                }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(item.tripName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.title, style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (item.read) FontWeight.Normal else FontWeight.Bold)
                                        Text(item.message, style = MaterialTheme.typography.bodySmall)
                                        Text(item.createdAt.replace('T', ' ').take(16) + " UTC", style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(enabled = !state.busy, onClick = { scope.launch { store.dismiss(item) } },
                                        modifier = Modifier.semantics { contentDescription = "Dismiss notification" }) { Text("×", fontSize = 22.sp) }
                                }
                            }
                        }
                    }
                }
                if (state.page > 0 || state.hasNext) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(enabled = !state.busy && state.page > 0,
                        onClick = { scope.launch { store.loadPage(state.page - 1) } }) { Text("Previous") }
                    TextButton(enabled = !state.busy && state.hasNext,
                        onClick = { scope.launch { store.loadPage(state.page + 1) } }) { Text("Next") }
                }
            }
        }
    }
}

@Composable
internal fun ProfileAvatar(email: String?, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = "Account" }) {
        Surface(Modifier.size(36.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
            Box(contentAlignment = Alignment.Center) {
                Text(email?.firstOrNull()?.uppercase() ?: "?", fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}
