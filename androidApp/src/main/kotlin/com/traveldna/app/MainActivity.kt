package com.traveldna.app

import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import java.net.URI

class MainActivity : ComponentActivity() {
    private val account by viewModels<AuthViewModel>()
    private val localNetworkPermission = "android.permission.ACCESS_LOCAL_NETWORK"
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        showApp(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receiveAccountLink(intent)
        enableEdgeToEdge()
        val localServer = URI(BuildConfig.API_BASE_URL).host in setOf("10.0.2.2", "localhost", "127.0.0.1")
        if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= 37 && localServer
            && checkSelfPermission(localNetworkPermission) != PackageManager.PERMISSION_GRANTED) {
            showApp(false)
            permissionLauncher.launch(localNetworkPermission)
        } else {
            showApp(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveAccountLink(intent)
    }

    private fun receiveAccountLink(incoming: Intent) {
        val url = incoming.dataString ?: return
        incoming.data = null
        account.auth?.openEmailLink(url)
    }

    private fun showApp(canConnect: Boolean) {
        setContent {
            if (canConnect) {
                App(
                    apiBaseUrl = BuildConfig.API_BASE_URL.takeIf { it.isNotBlank() },
                    backHandler = { enabled, onBack -> BackHandler(enabled, onBack) },
                    authConfiguration = account.configuration,
                    sessionStorage = account.storage,
                    authController = account.auth,
                )
            } else {
                LocalConnectionPermission { permissionLauncher.launch(localNetworkPermission) }
            }
        }
    }
}
