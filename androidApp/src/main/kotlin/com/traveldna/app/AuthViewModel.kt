package com.traveldna.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.traveldna.app.auth.AndroidSessionStorage
import com.traveldna.app.auth.AuthConfiguration
import com.traveldna.app.auth.AuthState

// Keep login/logout and session refresh alive across Activity recreation, including rotation during logout.
class AuthViewModel(application: Application) : AndroidViewModel(application) {
    val configuration = AuthConfiguration(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY)
    val storage = AndroidSessionStorage(application, BuildConfig.SUPABASE_URL)
    val auth = if (configuration.valid) AuthState(configuration, storage) else null
    override fun onCleared() { auth?.close() }
}
