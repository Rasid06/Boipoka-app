package com.example.data.cloud

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = safeCurrentFirebaseUser()

    val authInfoJson = if (BuildConfig.DEBUG) {
        val providerInfoList = currentUser?.providerData?.map { provider ->
            JSONObject().apply {
                put("providerId", provider.providerId)
            }
        } ?: emptyList()
        JSONObject().apply {
            put("signedIn", currentUser != null)
            put("uidPrefix", currentUser?.uid?.take(6))
            put("emailVerified", currentUser?.isEmailVerified)
            put("providerInfo", JSONArray(providerInfoList))
        }
    } else {
        JSONObject().apply {
            put("signedIn", currentUser != null)
        }
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.javaClass.simpleName)
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}
