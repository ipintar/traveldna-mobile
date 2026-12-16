package com.traveldna.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.traveldna.app.trip.TripsScreen

@Composable
fun App(
    apiBaseUrl: String? = null,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF176B58),
            background = Color(0xFFF7F9F6),
            surface = Color.White,
            onBackground = Color(0xFF1B3029),
            onSurface = Color(0xFF1B3029),
            onSurfaceVariant = Color(0xFF52645C),
            secondaryContainer = Color(0xFFDCEDE5),
            onSecondaryContainer = Color(0xFF123F33),
            surfaceContainerHighest = Color(0xFFEDEFEA),
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (apiBaseUrl == null) {
                    AppHeading()
                    Text("My Trips", style = MaterialTheme.typography.headlineSmall)
                    Text("Trip sync is unavailable.")
                } else {
                    TripsScreen(
                        apiBaseUrl,
                        modifier = Modifier.weight(1f),
                        backHandler = backHandler,
                        listHeader = { AppHeading() },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppHeading() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "TravelDNA",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "Plan smarter. Travel easier.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun LocalConnectionPermission(onRequest: () -> Unit) {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.safeDrawingPadding().padding(24.dp)) {
                Text("Allow local network access to connect to the TravelDNA server.")
                Button(onClick = onRequest) { Text("Allow local connection") }
            }
        }
    }
}
