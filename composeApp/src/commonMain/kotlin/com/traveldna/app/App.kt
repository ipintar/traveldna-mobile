package com.traveldna.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.traveldna.app.trip.TripsScreen
import com.traveldna.app.auth.AuthConfiguration
import com.traveldna.app.auth.SessionStorage
import com.traveldna.app.auth.AccountScreen
import com.traveldna.app.auth.AuthState

@Composable
fun App(
    apiBaseUrl: String? = null,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit = { _, _ -> },
    authConfiguration: AuthConfiguration? = null,
    sessionStorage: SessionStorage? = null,
    authController: AuthState? = null,
) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF245338),
            background = Color(0xFFFAF8F5),
            surface = Color.White,
            onBackground = Color(0xFF1B3029),
            onSurface = Color(0xFF1B3029),
            onSurfaceVariant = Color(0xFF52645C),
            secondaryContainer = Color(0xFFDCEDE5),
            onSecondaryContainer = Color(0xFF123F33),
            surfaceContainerHighest = Color(0xFFEDEFEA),
            outline = Color(0xFF77877C),
            outlineVariant = Color(0xFFDCE3DB),
        ),
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp)),
        typography = Typography().let { base -> base.copy(
            headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
            headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
            headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
        ) },
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (apiBaseUrl == null) {
                    AppHeading()
                    Text("My Trips", style = MaterialTheme.typography.headlineSmall)
                    Text("Trip sync is unavailable.")
                } else if (authConfiguration?.valid != true || sessionStorage == null) {
                    AppHeading()
                    Text("Configure the Supabase project URL and publishable key to enable sign in.")
                } else {
                    AccountScreen(apiBaseUrl, authConfiguration, sessionStorage, Modifier.weight(1f), backHandler, authController) { AppHeading() }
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
