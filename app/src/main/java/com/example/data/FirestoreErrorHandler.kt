package com.example.data

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

/**
 * Logs a non-sensitive diagnostic and returns a safe message for UI use.
 *
 * Firestore paths contain user IDs and auth/provider details can contain email
 * addresses. Neither belongs in logcat or in an error shown to another user.
 */
fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    Log.e(
        "FirestoreError",
        "Firestore ${operationType.value} failed (${rootError.javaClass.simpleName})"
    )
    return "Firestore ${operationType.value} failed. Please try again."
}
