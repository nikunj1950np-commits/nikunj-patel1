package com.example.data.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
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

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerIds = currentUser?.providerData?.map { it.providerId }?.distinct() ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("isSignedIn", currentUser != null)
        put("emailVerified", currentUser?.isEmailVerified ?: false)
        put("hasTenantId", !currentUser?.tenantId.isNullOrBlank())
        put("providerIds", JSONArray(providerIds))
    }

    val sanitizedMessage = (rootError.message ?: rootError::class.java.simpleName)
        .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[redacted-email]")
        .replace(Regex("(?i)(bearer\\s+|token[=:]\\s*)[A-Za-z0-9._-]+"), "$1[redacted]")

    val errorInfoJson = JSONObject().apply {
        put("error", sanitizedMessage)
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}
