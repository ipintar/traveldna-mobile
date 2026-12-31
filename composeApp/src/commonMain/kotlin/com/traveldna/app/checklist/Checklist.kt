package com.traveldna.app.checklist

import kotlinx.serialization.Serializable

@Serializable
data class ChecklistItem(val id: String, val text: String, val completed: Boolean)

@Serializable
data class ChecklistPage(val items: List<ChecklistItem>, val page: Int, val size: Int, val hasNext: Boolean,
    val totalElements: Long, val totalPages: Int)

@Serializable
internal data class ChecklistTextRequest(val text: String)

@Serializable
internal data class ChecklistCompletionRequest(val completed: Boolean)

internal fun validChecklistText(text: String) = text.trim().length in 1..200 && text.none { it.code < 32 || it.code == 127 }
