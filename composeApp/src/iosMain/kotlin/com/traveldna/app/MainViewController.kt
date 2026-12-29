package com.traveldna.app

import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.traveldna.app.auth.AuthState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import com.traveldna.app.auth.AuthConfiguration
import com.traveldna.app.auth.IosSessionStorage
import platform.Foundation.NSBundle

private val accountLinks = Channel<String>(capacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

fun handleAuthUrl(url: String) { accountLinks.trySend(url) }

fun MainViewController() = ComposeUIViewController {
    fun setting(name: String) = (NSBundle.mainBundle.objectForInfoDictionaryKey(name) as? String).orEmpty()
    val url = setting("SupabaseUrl")
    val configuration = AuthConfiguration(url, setting("SupabasePublishableKey"))
    val storage = remember(url) { IosSessionStorage(url) }
    val auth = remember(configuration, storage) { if (configuration.valid) AuthState(configuration, storage) else null }
    DisposableEffect(auth) { onDispose { auth?.close() } }
    LaunchedEffect(auth) { for (link in accountLinks) auth?.handleEmailCallback(link) }
    App(apiBaseUrl = setting("TravelDnaApiBaseUrl").takeIf { it.startsWith("https://") },
        authConfiguration = configuration, sessionStorage = storage, authController = auth)
}
