package com.example.timecaptule

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.util.Date

data class SharedCapsule(
    val id: String,
    val ownerUid: String,
    val ownerNickname: String,
    val title: String,
    val place: String,
    val content: String,
    val opensAtMillis: Long,
    val sharedWith: List<String>,
    val lat: Double,
    val lng: Double
)

/** Firestore-backed capsules. Shared reads are limited to owner-added friends and unlocked capsules. */
class CapsuleRepository {
    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    fun create(
        title: String,
        place: String,
        content: String,
        opensAtMillis: Long,
        sharedWith: List<String>,
        lat: Double,
        lng: Double

    ): Task<Void> {
        val user = auth.currentUser ?: return Tasks.forException(IllegalStateException("로그인이 필요해요."))
        if (sharedWith.distinct().size > 8) return Tasks.forException(IllegalArgumentException("캡슐 하나는 최대 8명과 공유할 수 있어요."))
        val capsuleRef = db.collection("capsules").document()
        val data = mapOf(
            "ownerUid" to user.uid,
            "ownerNickname" to (user.email?.substringBefore('@') ?: "사용자"),
            "title" to title,
            "place" to place,
            "content" to content,
            "opensAt" to Timestamp(Date(opensAtMillis)),
            "sharedWith" to sharedWith.distinct(),
            "lat" to lat,
            "lng" to lng,
            "createdAt" to FieldValue.serverTimestamp()
        )
        val batch = db.batch().set(capsuleRef, data)
        sharedWith.distinct().forEach { friendUid ->
            val shareRef = db.collection("users").document(friendUid)
                .collection("sharedCapsules").document(capsuleRef.id)
            batch.set(shareRef, mapOf(
                "capsuleId" to capsuleRef.id,
                "ownerUid" to user.uid,
                "opensAt" to Timestamp(Date(opensAtMillis)),
                "createdAt" to FieldValue.serverTimestamp()
            ))
        }
        return batch.commit()
    }

    fun listVisible(): Task<List<SharedCapsule>> {
        val uid = auth.currentUser?.uid ?: return Tasks.forException(IllegalStateException("로그인이 필요해요."))
        val mine = db.collection("capsules").whereEqualTo("ownerUid", uid).get(Source.SERVER)
        val sharedRefs = db.collection("users").document(uid).collection("sharedCapsules")
            .get(Source.SERVER)

        return Tasks.whenAll(mine, sharedRefs).continueWithTask { loaded ->
            if (!loaded.isSuccessful) return@continueWithTask Tasks.forException(loaded.exception ?: IllegalStateException("캡슐을 불러오지 못했어요."))
            val ownCapsules = mine.result.documents.mapNotNull { it.toCapsule() }
            val now = System.currentTimeMillis()
            val sharedReads: List<Task<SharedCapsule?>> = sharedRefs.result.documents.map { reference ->
                val opensAt = reference.getTimestamp("opensAt")?.toDate()?.time ?: Long.MAX_VALUE
                val ownerUid = reference.getString("ownerUid")
                if (opensAt > now && ownerUid != null) {
                    // Locked: the capsule itself is unreadable until it opens, so list it
                    // from the share reference only (owner + opening time, no content).
                    return@map db.collection("users").document(ownerUid).get(Source.SERVER).continueWith { profile ->
                        SharedCapsule(
                            id = reference.id,
                            ownerUid = ownerUid,
                            ownerNickname = (if (profile.isSuccessful) profile.result.getString("nickname") else null) ?: "친구",
                            title = "아직 열 수 없는 캡슐",
                            place = "",
                            content = "",
                            opensAtMillis = opensAt,
                            sharedWith = emptyList(),
                            lat = 0.0, // 0 = unknown; the map skips it
                            lng = 0.0
                        )
                    }
                }
                db.collection("capsules").document(reference.id).get(Source.SERVER).continueWith { read ->
                    // A removed friendship makes a stale share reference unreadable; skip it safely.
                    if (!read.isSuccessful) null else read.result.toCapsule()
                }
            }
            if (sharedReads.isEmpty()) {
                return@continueWithTask Tasks.forResult(ownCapsules.sortedByDescending { it.opensAtMillis })
            }
            Tasks.whenAllSuccess<SharedCapsule?>(*sharedReads.toTypedArray()).continueWith { read ->
                if (!read.isSuccessful) throw read.exception ?: IllegalStateException("공유 캡슐을 불러오지 못했어요.")
                (ownCapsules + read.result.filterNotNull()).distinctBy { it.id }
                    .sortedByDescending { it.opensAtMillis }
            }
        }
    }

    /**
     * Deletes a capsule once it can be opened.
     * Own capsule: removes the capsule and the friends' share references.
     * Friend's capsule: removes it from my list only.
     */
    fun delete(capsule: SharedCapsule): Task<Void> {
        val uid = auth.currentUser?.uid ?: return Tasks.forException(IllegalStateException("로그인이 필요해요."))
        if (capsule.opensAtMillis > System.currentTimeMillis()) {
            return Tasks.forException(IllegalStateException("열람 시간이 지난 캡슐만 삭제할 수 있어요."))
        }
        if (capsule.ownerUid != uid) {
            return db.collection("users").document(uid)
                .collection("sharedCapsules").document(capsule.id).delete()
        }
        return db.collection("capsules").document(capsule.id).delete().continueWithTask { removed ->
            if (!removed.isSuccessful) {
                return@continueWithTask Tasks.forException<Void>(removed.exception ?: IllegalStateException("캡슐을 삭제하지 못했어요."))
            }
            // Best effort: a friend may already have removed their reference.
            val refs = capsule.sharedWith.distinct().map { friendUid ->
                db.collection("users").document(friendUid)
                    .collection("sharedCapsules").document(capsule.id).delete()
                    .continueWith { null }
            }
            Tasks.whenAll(refs)
        }
    }

    private fun DocumentSnapshot.toCapsule(): SharedCapsule? {
        val opensAt = getTimestamp("opensAt") ?: return null
        return SharedCapsule(
            id = id,
            ownerUid = getString("ownerUid") ?: return null,
            ownerNickname = getString("ownerNickname") ?: "사용자",
            title = getString("title") ?: return null,
            place = getString("place") ?: "",
            content = getString("content") ?: "",
            opensAtMillis = opensAt.toDate().time,
            sharedWith = get("sharedWith") as? List<String> ?: emptyList(),
            lat = getDouble("lat") ?: 37.5,
            lng = getDouble("lng") ?: 126.9
        )
    }
}
