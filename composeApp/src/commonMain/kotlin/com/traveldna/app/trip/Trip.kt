package com.traveldna.app.trip

import kotlinx.serialization.Serializable

@Serializable
data class Trip(val id: String, val name: String, val startDate: String, val endDate: String)

@Serializable
data class CreateTripRequest(val name: String, val startDate: String, val endDate: String)
