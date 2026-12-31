package com.traveldna.app.offline
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.traveldna.app.auth.AndroidSessionStorage
@Composable internal actual fun rememberOfflineVault(scope: String): OfflineVault {
    val context=LocalContext.current
    return remember(context,scope) { OfflineVault(AndroidSessionStorage(context,"offline:$scope"),scope) }
}
