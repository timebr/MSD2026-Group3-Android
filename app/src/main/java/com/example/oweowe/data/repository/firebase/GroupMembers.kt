package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Reads the group's current member IDs. NFR2: a group that was just created can
 * exist only as a local pending write, and an offline group only in the cache,
 * so the server read falls back to [Source.CACHE] in those two cases. Real
 * failures keep their reason (offline is NETWORK, not NOT_ALLOWED) for NFR4.
 */
internal suspend fun FirebaseFirestore.groupMemberIds(groupId: String): AppResult<List<String>> {
    val ref = collection("groups").document(groupId)
    val cached = cachedMembers(ref)
    if (cached != null && cached.exists()) {
        // The local cache (including pending writes) answers immediately so a
        // write can become PENDING without waiting for the network (NFR2, NFR4).
        return AppResult.Success(cached.memberIds())
    }

    val server = try {
        ref.get().awaitWithTimeout()
    } catch (e: TimeoutCancellationException) {
        val lateCached = cachedMembers(ref)
        return if (lateCached != null && lateCached.exists()) {
            AppResult.Success(lateCached.memberIds())
        } else {
            AppResult.Error(e.toErrorReason())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val lateCached = cachedMembers(ref)
        if (lateCached != null && (e.isUnavailable() || lateCached.metadata.hasPendingWrites())) {
            return AppResult.Success(lateCached.memberIds())
        }
        return AppResult.Error(e.toErrorReason())
    }
    if (server.exists()) return AppResult.Success(server.memberIds())

    val pendingCreate = cachedMembers(ref)
    if (pendingCreate != null && pendingCreate.metadata.hasPendingWrites()) {
        return AppResult.Success(pendingCreate.memberIds())
    }
    return AppResult.Error(ErrorReason.NOT_ALLOWED)
}

private suspend fun cachedMembers(ref: DocumentReference): DocumentSnapshot? =
    try {
        ref.get(Source.CACHE).awaitWithTimeout()
    } catch (e: TimeoutCancellationException) {
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

private fun DocumentSnapshot.memberIds(): List<String> =
    (get("memberIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty()

private fun Exception.isUnavailable(): Boolean =
    this is FirebaseFirestoreException &&
        code == FirebaseFirestoreException.Code.UNAVAILABLE
