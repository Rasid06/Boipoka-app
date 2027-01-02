package com.example.data.ai

import android.content.Context
import android.content.Intent
import com.google.firebase.FirebaseApp

internal object AppCheckProviderInstaller {
    fun installDebugProvider(context: Context, app: FirebaseApp, intent: Intent?): Boolean = false

    fun getDebugToken(context: Context): String? = null
}
