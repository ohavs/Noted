package com.ohav.noted.sync

import android.net.Uri
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Linked computers (like WhatsApp Web): the noted app for Windows, or a browser, shows a QR code;
 * this phone scans it and approves, and that computer is signed in without typing anything about
 * the account there. Each one is `users/{uid}/linked/{id}`; deleting it signs that computer out at
 * once (the rules stop letting it in). Server side: functions/linked.js.
 */
object Linked {
    data class Device(
        val id: String, val name: String, val platform: String, val host: String, val agent: String,
        val createdAt: Long, val lastSeen: Long, val how: String,
    )

    /** A QR waiting on a computer: what it says about itself. */
    data class Waiting(val id: String, val platform: String, val host: String, val agent: String) {
        val suggested: String
            get() = when (platform) {
                "windows" -> if (host.isNotBlank()) "המחשב · $host" else "המחשב"
                else -> agent.ifBlank { "דפדפן" }
            }
    }

    /** A pairing id opened from outside (the QR scanned with the camera); the UI picks it up. */
    val incoming = MutableStateFlow<String?>(null)

    private const val LINK = "https://noted-ce451.web.app/link#"

    /** The pairing id in a scanned code, or null when it isn't ours. */
    fun idOf(text: String?): String? {
        if (text == null || !text.startsWith(LINK)) return null
        return text.removePrefix(LINK).takeIf { Regex("^[A-Za-z0-9_-]{16,40}$").matches(it) }
    }
    fun idOf(uri: Uri?): String? = uri?.takeIf { it.host == "noted-ce451.web.app" && it.path == "/link" }?.let { idOf(it.toString()) }

    private val db get() = FirebaseFirestore.getInstance()
    private val fns get() = FirebaseFunctions.getInstance("me-west1")
    private fun col(uid: String) = db.collection("users").document(uid).collection("linked")

    fun devices(uid: String): Flow<List<Device>> = callbackFlow {
        val reg = col(uid).addSnapshotListener { s, _ ->
            if (s == null) return@addSnapshotListener
            trySend(
                s.documents.map { d ->
                    Device(
                        id = d.id, name = d.getString("name").orEmpty(), platform = d.getString("platform") ?: "web",
                        host = d.getString("host").orEmpty(), agent = d.getString("agent").orEmpty(),
                        createdAt = d.getLong("createdAt") ?: 0L, lastSeen = d.getLong("lastSeen") ?: 0L, how = d.getString("how").orEmpty(),
                    )
                }.sortedByDescending { it.lastSeen },
            )
        }
        awaitClose { reg.remove() }
    }

    /** The waiting QR, or null when it's gone, used or expired. */
    suspend fun pair(id: String): Waiting? = runCatching {
        val d = db.collection("pairs").document(id).get().await()
        if (!d.exists() || d.getString("status") != "waiting" || (d.getLong("exp") ?: 0L) < System.currentTimeMillis()) null
        else Waiting(id, d.getString("platform") ?: "web", d.getString("host").orEmpty(), d.getString("agent").orEmpty())
    }.getOrNull()

    /** Approves: that computer signs in. Null = done, else what to tell the user. */
    suspend fun approve(id: String, name: String): String? = try {
        fns.getHttpsCallable("pairApprove").call(mapOf("id" to id, "name" to name.trim())).await()
        null
    } catch (e: Exception) {
        val m = e.message.orEmpty()
        when {
            "expired" in m || "used" in m || "gone" in m -> "הקוד כבר לא בתוקף — מרעננים אותו במחשב וסורקים שוב"
            else -> "הקישור לא הצליח — בדקו את החיבור ונסו שוב"
        }
    }

    suspend fun rename(id: String, name: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        col(uid).document(id).update("name", name.trim()).await()
    }

    /** Disconnects: that computer is out right away and wipes its copy. */
    suspend fun remove(id: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        col(uid).document(id).delete().await()
    }
}
