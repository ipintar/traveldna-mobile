package com.traveldna.app.trip

import kotlinx.serialization.Serializable

@Serializable
data class TripPage(val items: List<Trip>, val page: Int, val size: Int, val hasNext: Boolean,
    val totalElements: Long, val totalPages: Int)

@Serializable
data class Trip(val id: String, val name: String, val startDate: String, val endDate: String)

@Serializable
data class CreateTripRequest(val name: String, val startDate: String, val endDate: String)

@Serializable
data class DuplicateTripRequest(val name: String, val startDate: String)
