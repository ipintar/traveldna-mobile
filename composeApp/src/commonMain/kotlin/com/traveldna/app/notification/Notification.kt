package com.traveldna.app.notification

import kotlinx.serialization.Serializable

@Serializable
data class TripNotification(val id: Long, val tripId: String, val tripName: String, val activityId: String?,
    val targetDate: String, val title: String, val message: String, val createdAt: String, val read: Boolean)

@Serializable
data class NotificationPage(val items: List<TripNotification>, val page: Int, val size: Int, val hasNext: Boolean,
    val totalElements: Long, val totalPages: Int, val unreadCount: Long)

@Serializable
data class UnreadNotifications(val unreadCount: Long)

data class NotificationDestination(val notificationId: Long, val tripId: String, val date: String, val activityId: String?)
