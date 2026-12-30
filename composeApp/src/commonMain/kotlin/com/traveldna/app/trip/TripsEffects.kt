package com.traveldna.app.trip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect

@Composable
internal fun TripsEffects(api: TripsApi, store: TripsState, ownsApi: Boolean = true, autoLoad: Boolean = true) {
    DisposableEffect(api) {
        onDispose { if (ownsApi) api.close() }
    }
    LaunchedEffect(store) {
        if (autoLoad) store.refresh()
    }
}
