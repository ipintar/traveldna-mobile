package com.traveldna.app.trip

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

internal fun tripPageJson(items: String, page: Int = 0, more: Boolean = false): String =
    """{"items":$items,"page":$page,"size":20,"hasNext":$more,"totalElements":${Json.parseToJsonElement(items).jsonArray.size},"totalPages":1}"""
