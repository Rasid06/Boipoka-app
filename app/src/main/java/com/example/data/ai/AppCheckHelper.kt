package com.example.data.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

private const val TAG = "AppCheckInit"

// App Check contract keys defined by the Firebase SDK and runtime harness
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private val PLACEHOLDER_FIREBASE_VALUES = setOf(
    "remixed-project-id",
    "your-project-id",
    "missing",
    "dummy",
    "placeholder",
    "none"
)

data class BuiltInAiAvailability(
    val available: Boolean = true,
    val missingFirebaseConfig: Boolean = false,
    val missingAppCheckSiteKey: Boolean = false,
    val reasonBangla: String = ""
)

private val _builtInAiAvailability = MutableStateFlow(BuiltInAiAvailability())
val builtInAiAvailabilityFlow: StateFlow<BuiltInAiAvailability> = _builtInAiAvailability.asStateFlow()

fun isBuiltInAiAvailable(): Boolean = _builtInAiAvailability.value.available

fun builtInAiUnavailableReasonBangla(): String = _builtInAiAvailability.value.reasonBangla

internal fun setBuiltInAiAvailabilityForTesting(availability: BuiltInAiAvailability) {
    _builtInAiAvailability.value = availability
}

internal fun evaluateBuiltInAiAvailability(
    hasValidFirebaseConfig: Boolean,
    isDebugBuild: Boolean,
    hasRecaptchaSiteKey: Boolean
): BuiltInAiAvailability {
    if (!hasValidFirebaseConfig) {
        return BuiltInAiAvailability(
            available = false,
            missingFirebaseConfig = true,
            missingAppCheckSiteKey = false,
            reasonBangla = "এই বিল্ডে Built-in AI সার্ভার কনফিগার করা নেই। আপনার নিজের ফ্রি Google Gemini API Key (BYOK) যোগ করলেই সব AI ফিচার সাথে সাথেই চালু হবে।"
        )
    }
    if (!isDebugBuild && !hasRecaptchaSiteKey) {
        return BuiltInAiAvailability(
            available = false,
            missingFirebaseConfig = false,
            missingAppCheckSiteKey = true,
            reasonBangla = "এই Release বিল্ডে App Check সাইট কী যুক্ত নেই, তাই Built-in AI বন্ধ রাখা হয়েছে। নিচে আপনার ফ্রি Google Gemini API Key বসিয়ে নিন — সম্পূর্ণ ফ্রিতে সব AI ফিচার চলবে।"
        )
    }
    return BuiltInAiAvailability(available = true)
}

private fun hasUsableFirebaseOptions(app: FirebaseApp?): Boolean {
    if (app == null) return false
    val opts = app.options
    val appId = opts.applicationId.trim()
    val apiKey = opts.apiKey.trim()
    val projectId = opts.projectId.orEmpty().trim()
    if (appId.isBlank() || apiKey.isBlank() || projectId.isBlank()) return false
    if (projectId.lowercase() in PLACEHOLDER_FIREBASE_VALUES) return false
    if (apiKey.lowercase() in PLACEHOLDER_FIREBASE_VALUES) return false
    return true
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        // 1. Ensure FirebaseApp is initialized
        val app: FirebaseApp? = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        }

        val firebaseConfigValid = hasUsableFirebaseOptions(app)
        if (!firebaseConfigValid) {
            Log.w(TAG, "Firebase config missing or placeholder; disabling Built-in AI in favor of BYOK.")
            _builtInAiAvailability.value = evaluateBuiltInAiAvailability(
                hasValidFirebaseConfig = false,
                isDebugBuild = BuildConfig.DEBUG,
                hasRecaptchaSiteKey = false
            )
            return
        }

        if (BuildConfig.DEBUG) {
            // 2. Debug: Read debug token from Intent extra (AI Studio emulator/harness)
            val persistenceKey = app!!.persistenceKey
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
                Log.d(TAG, "App Check debug secret configured from launch intent.")
            } else {
                // On a real phone running a sideloaded debug APK, ensure a stable UUID exists
                // so the user can copy & allowlist it directly from inside the app without Logcat.
                val existing = prefs.getString(DEBUG_SECRET_KEY, null)
                if (existing.isNullOrBlank()) {
                    val generated = UUID.randomUUID().toString()
                    prefs.edit()
                        .putString(DEBUG_SECRET_KEY, generated)
                        .commit()
                    Log.d(TAG, "Generated local App Check debug secret for sideloaded debug device.")
                }
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            _builtInAiAvailability.value = evaluateBuiltInAiAvailability(
                hasValidFirebaseConfig = true,
                isDebugBuild = true,
                hasRecaptchaSiteKey = true
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            // 3. Release: Look up recaptcha_site_key safely without throwing Resources.NotFoundException
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            val siteKey = if (resId != 0) context.getString(resId).trim() else ""
            if (siteKey.isNotBlank() && siteKey.lowercase() !in PLACEHOLDER_FIREBASE_VALUES) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                _builtInAiAvailability.value = evaluateBuiltInAiAvailability(
                    hasValidFirebaseConfig = true,
                    isDebugBuild = false,
                    hasRecaptchaSiteKey = true
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                Log.w(TAG, "recaptcha_site_key missing or blank in release build; disabling Built-in AI.")
                _builtInAiAvailability.value = evaluateBuiltInAiAvailability(
                    hasValidFirebaseConfig = true,
                    isDebugBuild = false,
                    hasRecaptchaSiteKey = false
                )
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        _builtInAiAvailability.value = evaluateBuiltInAiAvailability(
            hasValidFirebaseConfig = false,
            isDebugBuild = BuildConfig.DEBUG,
            hasRecaptchaSiteKey = false
        )
    }
}

/**
 * Returns the active Firebase App Check debug token UUID stored on this debug build,
 * allowing users testing a sideloaded debug APK on a real phone to copy and allowlist it
 * in Firebase Console -> App Check -> Manage debug tokens without needing Logcat.
 */
fun getAppCheckDebugToken(context: Context): String? {
    if (!BuildConfig.DEBUG) return null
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
        Log.w(TAG, "Could not read local App Check debug token", e)
        null
    }
}

/**
 * Returns the direct Firebase Console App Check Apps URL for the active Firebase project.
 */
fun getFirebaseAppCheckConsoleUrl(context: Context): String {
    val projectId = try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        FirebaseApp.getInstance().options.projectId
    } catch (_: Exception) {
        null
    }
    return if (!projectId.isNullOrBlank()) {
        "https://console.firebase.google.com/project/$projectId/appcheck/apps"
    } else {
        "https://console.firebase.google.com/"
    }
}
