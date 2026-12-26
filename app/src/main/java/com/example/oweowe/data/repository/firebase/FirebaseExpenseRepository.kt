package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.model.Expense
import com.example.oweowe.data.model.ExpenseType
import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.example.oweowe.data.repository.ExpenseRepository
import com.example.oweowe.domain.BalanceCalculator
import com.example.oweowe.domain.canSettleUp
import com.example.oweowe.domain.canWriteExpense
import com.example.oweowe.sync.SyncStatusStore
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class FirebaseExpenseRepository(
    private val syncStatusStore: SyncStatusStore = SyncStatusStore(),
    private val auth: FirebaseAuth = Firebase.auth,
    private val db: FirebaseFirestore = Firebase.firestore,
) : ExpenseRepository {

    private fun expenses(groupId: String) =
        db.collection("groups").document(groupId).collection("expenses")

    override fun observeExpenses(groupId: String): Flow<List<Expense>> =
        combine(
            expenses(groupId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots(),
            syncStatusStore.statuses,
        ) { snapshot, statuses ->
            snapshot.documents.map { doc ->
                val status = statuses[doc.id]
                    ?: if (doc.metadata.hasPendingWrites()) SyncStatus.PENDING else SyncStatus.SYNCED
                doc.toExpense(groupId, status)
            }
        }

    override suspend fun addExpense(
        groupId: String,
        description: String,
        category: String,
        amountOre: Long,
        paidBy: String,
        splitAmong: List<String>,
        receiptUri: String?,
    ): AppResult<Unit> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        if (amountOre <= 0) return AppResult.Error(ErrorReason.INVALID_AMOUNT)
        val selectedMembers = splitAmong.distinct()
        if (selectedMembers.isEmpty()) return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val ref = expenses(groupId).document()
        val label = description.trim().ifBlank { category.trim() }
        val data = mutableMapOf<String, Any>(
            "id" to ref.id,
            "groupId" to groupId,
            "type" to ExpenseType.EXPENSE.name,
            "description" to description.trim(),
            "category" to category.trim(),
            "amountOre" to amountOre,
            "paidBy" to paidBy,
            "splitAmong" to selectedMembers,
            "createdBy" to uid,
            "createdAt" to System.currentTimeMillis(),
        )
        if (receiptUri != null) data["receiptUri"] = receiptUri
        // NFR4: expose the PENDING state as soon as the write is accepted, and
        // validate membership from cache first so the status is visible quickly.
        syncStatusStore.markPending(ref.id, label)
        val memberIds = when (val members = db.groupMemberIds(groupId)) {
            is AppResult.Success -> members.value
            is AppResult.Error -> {
                syncStatusStore.markFailed(ref.id)
                return AppResult.Error(members.reason)
            }
        }
        if (!canWriteExpense(uid, memberIds, paidBy, selectedMembers)) {
            syncStatusStore.markFailed(ref.id)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        syncStatusStore.trackWrite(ref.id, label, ref.set(data))
        return AppResult.Success(Unit)
    }

    override suspend fun updateExpense(
        groupId: String,
        expenseId: String,
        description: String,
        category: String,
        amountOre: Long,
        paidBy: String,
        splitAmong: List<String>,
        receiptUri: String?,
    ): AppResult<Unit> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        if (amountOre <= 0) return AppResult.Error(ErrorReason.INVALID_AMOUNT)
        val selectedMembers = splitAmong.distinct()
        if (selectedMembers.isEmpty()) return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val label = description.trim().ifBlank { category.trim() }
        syncStatusStore.markPending(expenseId, label)

        val memberIds = when (val members = db.groupMemberIds(groupId)) {
            is AppResult.Success -> members.value
            is AppResult.Error -> {
                syncStatusStore.markFailed(expenseId)
                return AppResult.Error(members.reason)
            }
        }
        if (!canWriteExpense(uid, memberIds, paidBy, selectedMembers)) {
            syncStatusStore.markFailed(expenseId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }

        val ref = expenses(groupId).document(expenseId)
        val existing = try {
            ref.get().awaitWithTimeout()
        } catch (e: Exception) {
            syncStatusStore.markFailed(expenseId)
            return AppResult.Error(e.toErrorReason())
        }
        if (!existing.exists() || existing.getString("type") != ExpenseType.EXPENSE.name) {
            syncStatusStore.markFailed(expenseId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }

        val updates = mutableMapOf<String, Any>(
            "description" to description.trim(),
            "category" to category.trim(),
            "amountOre" to amountOre,
            "paidBy" to paidBy,
            "splitAmong" to selectedMembers,
            "updatedBy" to uid,
            "updatedAt" to System.currentTimeMillis(),
        )
        updates["receiptUri"] = receiptUri ?: FieldValue.delete()
        syncStatusStore.trackWrite(expenseId, label, ref.update(updates))
        return AppResult.Success(Unit)
    }

    override suspend fun deleteExpense(groupId: String, expenseId: String): AppResult<Unit> {
        auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        syncStatusStore.markPending(expenseId, "Expense")
        val ref = expenses(groupId).document(expenseId)
        val existing = try {
            ref.get().awaitWithTimeout()
        } catch (e: Exception) {
            syncStatusStore.markFailed(expenseId)
            return AppResult.Error(e.toErrorReason())
        }
        if (!existing.exists() || existing.getString("type") != ExpenseType.EXPENSE.name) {
            syncStatusStore.markFailed(expenseId)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        val label = existing.getString("description").orEmpty().trim().ifBlank { "Expense" }
        syncStatusStore.markPending(expenseId, label)
        syncStatusStore.trackWrite(expenseId, label, ref.delete())
        return AppResult.Success(Unit)
    }

    override suspend fun settleUp(groupId: String, withUserId: String): AppResult<Unit> {
        val uid = auth.currentUser?.uid ?: return AppResult.Error(ErrorReason.NOT_ALLOWED)
        val ref = expenses(groupId).document()
        val label = "Settlement"
        syncStatusStore.markPending(ref.id, label)
        val memberIds = when (val members = db.groupMemberIds(groupId)) {
            is AppResult.Success -> members.value
            is AppResult.Error -> {
                syncStatusStore.markFailed(ref.id)
                return AppResult.Error(members.reason)
            }
        }
        if (!canSettleUp(uid, memberIds, withUserId)) {
            syncStatusStore.markFailed(ref.id)
            return AppResult.Error(ErrorReason.NOT_ALLOWED)
        }
        val groupExpenses = try {
            expenses(groupId).get().awaitWithTimeout()
                .documents.map { it.toExpense(groupId, SyncStatus.SYNCED) }
        } catch (e: Exception) {
            syncStatusStore.markFailed(ref.id)
            return AppResult.Error(e.toErrorReason())
        }
        val amountOre = BalanceCalculator.amountOwed(groupExpenses, from = uid, to = withUserId)
        if (amountOre <= 0) {
            syncStatusStore.markFailed(ref.id)
            return AppResult.Error(ErrorReason.NOTHING_TO_SETTLE)
        }

        val data = mapOf(
            "id" to ref.id,
            "groupId" to groupId,
            "type" to ExpenseType.SETTLEMENT.name,
            "description" to "",
            "category" to "",
            "amountOre" to amountOre,
            "paidBy" to uid,
            "splitAmong" to listOf(withUserId),
            "createdBy" to uid,
            "createdAt" to System.currentTimeMillis(),
        )
        syncStatusStore.trackWrite(ref.id, label, ref.set(data))
        return AppResult.Success(Unit)
    }
}
