package com.traveldna.app.trip

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect

@Composable
internal fun TripsEffects(api: TripsApi, store: TripsState) {
    DisposableEffect(api) {
        onDispose { api.close() }
    }
    LaunchedEffect(store) {
        store.refresh()
    }
}
