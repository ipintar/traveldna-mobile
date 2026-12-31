package com.traveldna.app.trip

import kotlinx.serialization.Serializable

@Serializable
data class TripPage(val items: List<Trip>, val page: Int, val size: Int, val hasNext: Boolean,
    val totalElements: Long, val totalPages: Int)

@Serializable
data class Trip(val id: String, val name: String, val startDate: String, val endDate: String,
    val access: TripRole = TripRole.OWNER)

@Serializable
enum class TripRole { OWNER, EDITOR, VIEWER }

internal val TripRole.canEditPlan: Boolean get() = this != TripRole.VIEWER
internal val TripRole.label: String get() = when (this) {
    TripRole.OWNER -> "Owner"
    TripRole.EDITOR -> "Editor"
    TripRole.VIEWER -> "Read only"
}

@Serializable
internal data class MemberRoleRequest(val role: TripRole)

enum class TripScope { OWNED, SHARED }

@Serializable
data class TripInvitation(val code: String, val expiresAt: String) {
    override fun toString() = "TripInvitation(expiresAt=$expiresAt)"
}

@Serializable
internal data class JoinTripRequest(val code: String, val displayName: String? = null) {
    override fun toString() = "JoinTripRequest(code=redacted)"
}

@Serializable
data class TripMember(val userId: String, val displayName: String, val role: TripRole, val currentUser: Boolean)

@Serializable
data class TripGroupPage(val owner: TripMember, val self: TripMember, val items: List<TripMember>, val page: Int,
    val size: Int, val hasNext: Boolean, val totalElements: Long, val totalPages: Int)

@Serializable
internal data class MemberNameRequest(val displayName: String)

@Serializable
data class CreateTripRequest(val name: String, val startDate: String, val endDate: String)

@Serializable
data class DuplicateTripRequest(val name: String, val startDate: String)
