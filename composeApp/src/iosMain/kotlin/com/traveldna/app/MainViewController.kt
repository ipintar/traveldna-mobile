package com.traveldna.app

import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.runtime.remember
import com.traveldna.app.auth.AuthConfiguration
import com.traveldna.app.auth.IosSessionStorage
import platform.Foundation.NSBundle

fun MainViewController() = ComposeUIViewController {
    fun setting(name: String) = (NSBundle.mainBundle.objectForInfoDictionaryKey(name) as? String).orEmpty()
    val url = setting("SupabaseUrl")
    App(apiBaseUrl = setting("TravelDnaApiBaseUrl").takeIf { it.startsWith("https://") },
        authConfiguration = AuthConfiguration(url, setting("SupabasePublishableKey")),
        sessionStorage = remember(url) { IosSessionStorage(url) })
}
