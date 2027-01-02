package com.example.data.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import java.util.UUID

private const val INSTALLER_TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

internal object AppCheckProviderInstaller {
    fun installDebugProvider(context: Context, app: FirebaseApp, intent: Intent?): Boolean {
        val persistenceKey = app.persistenceKey
        val prefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)

        if (!debugToken.isNullOrEmpty()) {
            // CRITICAL: Synchronous commit() before DebugAppCheckProviderFactory reads it
            prefs.edit()
                .putString(DEBUG_SECRET_KEY, debugToken)
                .commit()
            Log.d(INSTALLER_TAG, "App Check debug secret configured from launch intent.")
        } else {
            // On a real phone running a sideloaded debug APK, ensure a stable UUID exists
            // so the user can copy & allowlist it directly from inside the app without Logcat.
            val existing = prefs.getString(DEBUG_SECRET_KEY, null)
            if (existing.isNullOrBlank()) {
                val generated = UUID.randomUUID().toString()
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, generated)
                    .commit()
                Log.d(INSTALLER_TAG, "Generated local App Check debug secret for sideloaded debug device.")
            }
        }

        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance()
        )
        Log.d(INSTALLER_TAG, "DebugAppCheckProviderFactory installed.")
        return true
    }

    fun getDebugToken(context: Context): String? {
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            prefs.getString(DEBUG_SECRET_KEY, null)?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(INSTALLER_TAG, "Could not read local App Check debug token", e)
            null
        }
    }
}
