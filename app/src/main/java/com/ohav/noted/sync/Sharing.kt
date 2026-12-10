package com.ohav.noted.sync

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.ohav.noted.data.CategoryEntity
import com.ohav.noted.data.NotesRepository
import com.ohav.noted.data.Share
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom

/**
 * Sharing a note: invite links, joining, roles, leaving. Membership lives on the note
 * document itself (memberIds / members / people); invites are `invites/{token}` documents
 * the owner creates and anyone signed in can read by their (unguessable) token.
 */
class Sharing(private val account: Account, private val sync: Sync, private val notes: NotesRepository) {
    data class Invite(
        val token: String,
        val note: String,
        val role: String,
        val from: String,
        val fromPhoto: String?,
        val title: String,
        val color: String,
        val expired: Boolean,
        /** A shared folder (category) instead of a single note: its id, and its icon. */
        val folder: String = "",
        val icon: String = "folder",
    ) {
        val isFolder: Boolean get() = folder.isNotEmpty()
    }

    sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Failed(val message: String) : Result<Nothing>
    }

    private val fs get() = FirebaseFirestore.getInstance()

    private fun reason(e: Throwable): String = when ((e as? FirebaseFirestoreException)?.code) {
        FirebaseFirestoreException.Code.UNAVAILABLE -> "צריך חיבור לרשת"
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> "אין הרשאה לפעולה הזו"
        FirebaseFirestoreException.Code.NOT_FOUND -> "הפתק לא נמצא בענן"
        else -> if (e is java.io.IOException) "צריך חיבור לרשת" else "משהו השתבש — נסו שוב"
    }

    /** Waits (briefly) until a fresh note has reached the cloud. */
    private suspend fun awaitCloud(id: String): Boolean =
        withTimeoutOrNull(12_000) { while (!sync.inCloud(id)) delay(250); true } ?: false

    /** A new invite link for [noteId] with [role]. */
    suspend fun invite(noteId: String, role: String): Result<String> {
        val u = account.user.value ?: return Result.Failed("צריך להתחבר קודם")
        if (!awaitCloud(noteId)) return Result.Failed("הפתק עוד לא הגיע לענן — בדקו חיבור ונסו שוב")
        val n = notes.get(noteId) ?: return Result.Failed("הפתק לא נמצא")
        return runCatching {
            // make sure the others will see who I am
            fs.collection("notes").document(noteId)
                .update("people.${u.uid}", mapOf("n" to u.name.ifBlank { u.email.substringBefore('@') }, "p" to u.photoUrl))
                .await()
            val token = token()
            fs.collection("invites").document(token).set(
                mapOf(
                    "note" to noteId, "role" to role, "by" to u.uid,
                    "from" to u.first, "fromPhoto" to u.photoUrl,
                    "title" to n.title, "color" to n.color,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "exp" to Timestamp(java.util.Date(System.currentTimeMillis() + INVITE_DAYS * 86_400_000L)),
                ),
            ).await()
            link(token)
        }.fold({ Result.Ok(it) }, { Result.Failed(reason(it)) })
    }

    /** What became of an invite by email. */
    sealed interface Mailed {
        /** They have noted: on it now, and told on their phone. */
        data class Added(val name: String) : Mailed
        /** No noted account with that address yet: they come in when they sign up; [link] works meanwhile. */
        data class Waiting(val link: String) : Mailed
    }

    /** Someone invited by email who hasn't signed up yet. */
    data class Pending(val token: String, val email: String, val role: String)

    /**
     * Invites [email] to note [noteId] (or, with [folder], to my shared folder [folder]). The
     * server adds them directly when the address has a noted account; otherwise the invite waits
     * for their sign-up.
     */
    suspend fun inviteByEmail(email: String, role: String, noteId: String = "", folder: CategoryEntity? = null): Result<Mailed> {
        val u = account.user.value ?: return Result.Failed("צריך להתחבר קודם")
        val to = email.trim().lowercase()
        if (!EMAIL.matches(to)) return Result.Failed("כתובת המייל לא נראית תקינה")
        if (to == u.email.lowercase()) return Result.Failed("זו הכתובת שלך 🙂")
        if (folder == null) {
            if (!awaitCloud(noteId)) return Result.Failed("הפתק עוד לא הגיע לענן — בדקו חיבור ונסו שוב")
        }
        val n = if (folder == null) notes.get(noteId) ?: return Result.Failed("הפתק לא נמצא") else null
        return runCatching {
            if (folder == null) fs.collection("notes").document(noteId)
                .update("people.${u.uid}", mapOf("n" to u.name.ifBlank { u.email.substringBefore('@') }, "p" to u.photoUrl)).await()
            val token = token()
            val doc = HashMap<String, Any?>(
                mapOf(
                    "to" to to, "role" to role, "by" to u.uid, "from" to u.first, "fromPhoto" to u.photoUrl,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "exp" to Timestamp(java.util.Date(System.currentTimeMillis() + MAIL_DAYS * 86_400_000L)),
                ),
            )
            if (folder != null) doc += mapOf("folder" to folder.id, "title" to folder.name, "icon" to folder.icon)
            else doc += mapOf("note" to noteId, "title" to n!!.title, "color" to n.color)
            val ref = fs.collection("invites").document(token)
            ref.set(doc).await()
            // the server answers on the invite itself (a cold start can take a few seconds)
            val state = withTimeoutOrNull(20_000) {
                var st: com.google.firebase.firestore.DocumentSnapshot
                while (true) {
                    st = ref.get(com.google.firebase.firestore.Source.SERVER).await()
                    if (st.getString("state") != null) break
                    delay(900)
                }
                st
            }
            when (state?.getString("state")) {
                "added" -> Mailed.Added(state!!.getString("name").orEmpty().ifBlank { to.substringBefore('@') })
                "self" -> { ref.delete(); throw IllegalStateException("self") }
                "gone" -> throw IllegalStateException("gone")
                // waiting, or the server is slow: either way the invite stands
                else -> Mailed.Waiting(link(token))
            }
        }.fold({ Result.Ok(it) }, {
            Result.Failed(when (it.message) { "self" -> "זו הכתובת שלך 🙂"; "gone" -> "הפתק כבר לא בענן"; else -> reason(it) })
        })
    }

    /** Email invites to [noteId] (or folder [folder]) still waiting for a sign-up. */
    suspend fun pending(noteId: String = "", folder: String = ""): List<Pending> {
        val u = account.user.value ?: return emptyList()
        return runCatching {
            val q = fs.collection("invites").whereEqualTo("by", u.uid)
                .let { if (folder.isNotEmpty()) it.whereEqualTo("folder", folder) else it.whereEqualTo("note", noteId) }
                .whereEqualTo("state", "waiting").get().await()
            q.documents.map { Pending(it.id, it.getString("to").orEmpty(), it.getString("role") ?: Share.ROLE_EDITOR) }
                .distinctBy { it.email }
        }.getOrDefault(emptyList())
    }

    /** Takes back an email invite that hasn't been used. */
    suspend fun cancel(token: String): Result<Unit> = runCatching {
        fs.collection("invites").document(token).delete().await(); Unit
    }.fold({ Result.Ok(it) }, { Result.Failed(reason(it)) })

    suspend fun read(token: String): Result<Invite> = runCatching {
        val d = fs.collection("invites").document(token).get().await()
        if (!d.exists()) return Result.Failed("הקישור לא תקין או שבוטל")
        Invite(
            token, d.getString("note").orEmpty(), d.getString("role") ?: Share.ROLE_VIEWER,
            d.getString("from").orEmpty(), d.getString("fromPhoto"), d.getString("title").orEmpty(),
            d.getString("color") ?: "Butter",
            (d.getTimestamp("exp")?.toDate()?.time ?: Long.MAX_VALUE) < System.currentTimeMillis(),
            folder = d.getString("folder").orEmpty(),
            icon = d.getString("icon") ?: "folder",
        )
    }.fold({ Result.Ok(it) }, { Result.Failed(reason(it)) })

    /** Joins the invite's note (or folder); Ok(true) = joined now, Ok(false) = was already on it. */
    suspend fun join(inv: Invite): Result<Boolean> {
        val u = account.user.value ?: return Result.Failed("צריך להתחבר קודם")
        val ref = if (inv.isFolder) fs.collection("folders").document(inv.folder) else fs.collection("notes").document(inv.note)
        // already a member (or the owner): reading works only then
        val already = runCatching { ref.get().await().let { it.exists() && (it.get("memberIds") as? List<*>)?.contains(u.uid) == true } }.getOrDefault(false)
        if (already) return Result.Ok(false)
        if (inv.expired) return Result.Failed("הקישור פג תוקף — בקשו קישור חדש")
        return runCatching {
            ref.update(
                mapOf(
                    "memberIds" to FieldValue.arrayUnion(u.uid),
                    "members.${u.uid}" to inv.role,
                    "people.${u.uid}" to mapOf("n" to u.name.ifBlank { u.email.substringBefore('@') }, "p" to u.photoUrl),
                    "inv" to inv.token,
                ),
            ).await()
            true
        }.fold({ Result.Ok(it) }, { Result.Failed(if ((it as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) "הקישור כבר לא בתוקף" else reason(it)) })
    }

    /** Owner: change someone's role (on a note, or with [folder] on a shared folder). */
    suspend fun setRole(noteId: String, uid: String, role: String, folder: Boolean = false): Result<Unit> = runCatching {
        fs.collection(if (folder) "folders" else "notes").document(noteId).update("members.$uid", role).await()
        Unit
    }.fold({ Result.Ok(it) }, { Result.Failed(reason(it)) })

    /** Owner: take someone off the note or folder (or anyone: take myself off). */
    suspend fun remove(noteId: String, uid: String, folder: Boolean = false): Result<Unit> = runCatching {
        val upd = mutableMapOf<String, Any>(
            "memberIds" to FieldValue.arrayRemove(uid),
            "members.$uid" to FieldValue.delete(),
            "people.$uid" to FieldValue.delete(),
        )
        if (!folder) upd["u.$uid"] = FieldValue.delete()
        fs.collection(if (folder) "folders" else "notes").document(noteId).update(upd).await()
        Unit
    }.fold({ Result.Ok(it) }, { Result.Failed(reason(it)) })

    // ------------------------------------------------------------------ shared folders

    /** Starts sharing my top-level category [k] (needs the network once). */
    suspend fun shareFolder(k: CategoryEntity): Result<Unit> {
        val u = account.user.value ?: return Result.Failed("צריך להתחבר קודם")
        return runCatching { sync.shareFolder(u, k) }.fold({ Result.Ok(Unit) }, { Result.Failed(reason(it)) })
    }

    /** A new invite link to my shared folder [k]. */
    suspend fun folderInvite(k: CategoryEntity, role: String): Result<String> {
        val u = account.user.value ?: return Result.Failed("צריך להתחבר קודם")
        return runCatching {
            val token = token()
            fs.collection("invites").document(token).set(
                mapOf(
                    "folder" to k.id, "role" to role, "by" to u.uid,
                    "from" to u.first, "fromPhoto" to u.photoUrl,
                    "title" to k.name, "icon" to k.icon,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "exp" to Timestamp(java.util.Date(System.currentTimeMillis() + INVITE_DAYS * 86_400_000L)),
                ),
            ).await()
            link(token)
        }.fold({ Result.Ok(it) }, { Result.Failed(reason(it)) })
    }

    /** Owner: nobody else sees the folder any more; the category and its notes stay mine. */
    suspend fun unshareFolder(id: String): Result<Unit> =
        runCatching { sync.unshareFolder(id) }.fold({ Result.Ok(Unit) }, { Result.Failed(reason(it)) })

    /** Leaves someone else's folder: its notes go, mine from it move to my own category. */
    suspend fun leaveFolder(id: String): Result<Unit> {
        val u = account.user.value ?: return Result.Failed("צריך להתחבר קודם")
        return when (val r = remove(id, u.uid, folder = true)) {
            is Result.Ok -> { sync.leftFolder(id, u.uid); r }
            is Result.Failed -> r
        }
    }

    suspend fun leave(noteId: String): Result<Unit> {
        val u = account.user.value ?: return Result.Failed("צריך להתחבר קודם")
        return remove(noteId, u.uid)
    }

    companion object {
        const val HOST = "noted-ce451.web.app"
        const val INVITE_DAYS = 14
        /** An email invite waits this long for a sign-up. */
        const val MAIL_DAYS = 60
        private val EMAIL = Regex("""[^\s@]+@[^\s@]+\.[^\s@]{2,}""")
        fun link(token: String) = "https://$HOST/i/$token"

        /** The token in an invite link, or null. */
        fun tokenOf(url: String?): String? {
            val u = url ?: return null
            val m = Regex("""https?://$HOST/i/([A-Za-z0-9]{12,40})""").find(u) ?: return null
            return m.groupValues[1]
        }

        private const val ABC = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        private fun token(): String {
            val r = SecureRandom()
            return (1..22).map { ABC[r.nextInt(ABC.length)] }.joinToString("")
        }
    }
}
