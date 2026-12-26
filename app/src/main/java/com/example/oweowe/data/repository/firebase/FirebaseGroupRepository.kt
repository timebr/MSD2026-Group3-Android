package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.model.Group
import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.data.model.User
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.example.oweowe.data.repository.GroupRepository
import com.example.oweowe.domain.BalanceCalculator
import com.example.oweowe.domain.normalizePhone
import com.example.oweowe.sync.SyncStatusStore
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class FirebaseGroupRepository(
    private val auth: FirebaseAuth = Firebase.auth,
    private val db: FirebaseFirestore = Firebase.firestore,
    private val syncStatusStore: SyncStatusStore = SyncStatusStore(),
) : GroupRepository {

    private val groups = db.collection("groups")
    private val users = db.collection("users")

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeMyGroups(): Flow<List<Group>> =
        auth.uidFlow().flatMapLatest { uid ->
            if (uid == null) {
                flowOf(emptyList())
            } else {
                groups.whereArrayContains("memberIds", uid)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.documents
                            .map { it.toGroup() }
                            .sortedBy { it.name }
                    }
            }
        }

    override fun observeGroup(groupId: String): Flow<Group?> =
        groups.document(groupId).snapshots()
            .map { snapshot ->
                if (!snapshot.exists()) null else snapshot.toGroup()
            }

    override suspend fun createGroup(name: String, description: String): AppResult<String> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val label = name.trim()
        if (label.isBlank()) return AppResult.Error(ErrorReason.UNKNOWN)
        val ref = groups.document()
        val statusId = "group:${ref.id}"
        syncStatusStore.markPending(statusId, label)
        val group = Group(
            id = ref.id,
            name = label,
            description = description.trim(),
            createdBy = uid,
            createdAt = System.currentTimeMillis(),
            memberIds = listOf(uid),
        )
        // No await(): the write is in the local cache immediately and syncs later.
        syncStatusStore.trackWrite(statusId, label, ref.set(group))
        return AppResult.Success(ref.id)
    }

    override suspend fun updateDetails(groupId: String, name: String, description: String): AppResult<Unit> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val label = name.trim()
        if (label.isBlank()) return AppResult.Error(ErrorReason.UNKNOWN)
        val statusId = "group:$groupId:details"
        syncStatusStore.markPending(statusId, label)
        if (!isMember(groupId, uid)) {
            syncStatusStore.markFailed(statusId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        syncStatusStore.trackWrite(
            statusId,
            label,
            groups.document(groupId).update(
                mapOf("name" to label, "description" to description.trim()),
            ),
        )
        return AppResult.Success(Unit)
    }

    override suspend fun addMemberByEmail(
        groupId: String,
        email: String,
        statusId: String?,
    ): AppResult<User> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val address = email.trim().lowercase()
        val trackedId = statusId ?: "group:$groupId:member:$address"
        if (statusId == null) {
            // NFR4: the lookup can take a network round trip, so show PENDING before it.
            syncStatusStore.markPending(trackedId, "Member $address")
        }
        if (!isMember(groupId, uid)) {
            if (statusId == null) syncStatusStore.markFailed(trackedId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        val user = try {
            val doc = users.whereEqualTo("email", address).limit(1).get().awaitWithTimeout()
                .documents.firstOrNull()
            doc?.toUser()
        } catch (e: Exception) {
            if (statusId == null) syncStatusStore.markFailed(trackedId)
            return AppResult.Error(e.toErrorReason())
        } ?: run {
            if (statusId == null) syncStatusStore.markFailed(trackedId)
            return AppResult.Error(ErrorReason.NO_ACCOUNT_WITH_EMAIL)
        }
        return addMember(
            groupId = groupId,
            callerId = uid,
            user = user,
            statusId = trackedId,
            awaitCompletion = statusId != null,
        )
    }

    override suspend fun addMemberByPhone(
        groupId: String,
        phone: String,
        statusId: String?,
    ): AppResult<User> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val normalized = normalizePhone(phone)
        if (normalized.isEmpty()) return AppResult.Error(ErrorReason.NO_ACCOUNT_WITH_PHONE)
        val trackedId = statusId ?: "group:$groupId:member:$normalized"
        if (statusId == null) {
            // NFR4: the lookup can take a network round trip, so show PENDING before it.
            syncStatusStore.markPending(trackedId, "Member $normalized")
        }
        if (!isMember(groupId, uid)) {
            if (statusId == null) syncStatusStore.markFailed(trackedId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        val user = try {
            val doc = users.whereEqualTo("phoneNormalized", normalized).limit(1).get().awaitWithTimeout()
                .documents.firstOrNull()
            doc?.toUser()
        } catch (e: Exception) {
            if (statusId == null) syncStatusStore.markFailed(trackedId)
            return AppResult.Error(e.toErrorReason())
        } ?: run {
            if (statusId == null) syncStatusStore.markFailed(trackedId)
            return AppResult.Error(ErrorReason.NO_ACCOUNT_WITH_PHONE)
        }
        return addMember(
            groupId = groupId,
            callerId = uid,
            user = user,
            statusId = trackedId,
            awaitCompletion = statusId != null,
        )
    }

    private suspend fun addMember(
        groupId: String,
        callerId: String,
        user: User,
        statusId: String,
        awaitCompletion: Boolean,
    ): AppResult<User> {
        val label = "Member ${user.fullName}"
        syncStatusStore.markPending(statusId, label)
        val memberIds = currentMemberIds(groupId) ?: run {
            if (!awaitCompletion) syncStatusStore.markFailed(statusId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        if (callerId !in memberIds) {
            if (!awaitCompletion) syncStatusStore.markFailed(statusId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        if (user.uid in memberIds) {
            syncStatusStore.markIdempotent(statusId)
            return AppResult.Error(ErrorReason.ALREADY_MEMBER)
        }
        val task = groups.document(groupId).update("memberIds", FieldValue.arrayUnion(user.uid))
        if (!awaitCompletion) {
            // Direct UI add: never block the form; Firestore's callback settles status.
            syncStatusStore.trackWrite(statusId, label, task)
            return AppResult.Success(user)
        }
        // Queued replay runs in the background: wait for the write task so the
        // processor cannot report SYNCED/NFR5 before Firestore acknowledges it.
        return when (val awaited = firebaseCall { syncStatusStore.trackAwait(statusId, label, task) }) {
            is AppResult.Error -> AppResult.Error(awaited.reason)
            is AppResult.Success -> AppResult.Success(user)
        }
    }

    override suspend fun removeMember(groupId: String, userId: String): AppResult<Unit> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        if (userId == uid) return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val statusId = "group:$groupId:member:$userId"
        syncStatusStore.markPending(statusId, "Member removal")
        val memberIds = currentMemberIds(groupId) ?: run {
            syncStatusStore.markFailed(statusId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        if (uid !in memberIds || userId !in memberIds) {
            syncStatusStore.markFailed(statusId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }

        val expenses = try {
            groups.document(groupId).collection("expenses").get().awaitWithTimeout()
                .documents.map { it.toExpense(groupId, SyncStatus.SYNCED) }
        } catch (e: Exception) {
            syncStatusStore.markFailed(statusId)
            return AppResult.Error(e.toErrorReason())
        }
        if (!BalanceCalculator.isSettled(expenses, userId)) {
            syncStatusStore.markFailed(statusId)
            return AppResult.Error(ErrorReason.BALANCE_NOT_ZERO)
        }
        syncStatusStore.trackWrite(
            statusId,
            "Member removal",
            groups.document(groupId).update("memberIds", FieldValue.arrayRemove(userId)),
        )
        return AppResult.Success(Unit)
    }

    private suspend fun isMember(groupId: String, uid: String): Boolean =
        currentMemberIds(groupId)?.contains(uid) == true

    private suspend fun currentMemberIds(groupId: String): List<String>? =
        when (val members = db.groupMemberIds(groupId)) {
            is AppResult.Success -> members.value
            is AppResult.Error -> null
        }
}
