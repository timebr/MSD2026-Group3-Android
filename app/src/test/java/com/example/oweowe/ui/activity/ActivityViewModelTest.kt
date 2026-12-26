package com.example.oweowe.ui.activity

import com.example.oweowe.data.connectivity.AlwaysOfflineObserver
import com.example.oweowe.data.connectivity.AlwaysOnlineObserver
import com.example.oweowe.data.connectivity.ConnectivityObserver
import com.example.oweowe.data.model.Expense
import com.example.oweowe.data.model.Reminder
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.example.oweowe.data.repository.ExpenseRepository
import com.example.oweowe.data.repository.ReminderRepository
import com.example.oweowe.data.repository.fake.FakeBackend
import com.example.oweowe.data.repository.fake.FakeExpenseRepository
import com.example.oweowe.data.repository.fake.FakeGroupRepository
import com.example.oweowe.data.repository.fake.FakeReminderRepository
import com.example.oweowe.data.repository.fake.FakeUserRepository
import com.example.oweowe.data.repository.fake.SeedData
import com.example.oweowe.ui.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ActivityViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun backend(scope: CoroutineScope) =
        FakeBackend(startSignedInAs = SeedData.TIM, scope = scope).apply { delayMs = 0 }

    private fun viewModel(
        db: FakeBackend,
        connectivity: ConnectivityObserver = AlwaysOnlineObserver,
        reminderRepository: ReminderRepository = FakeReminderRepository(db),
    ) = ActivityViewModel(
        userRepository = FakeUserRepository(db),
        groupRepository = FakeGroupRepository(db),
        expenseRepository = FakeExpenseRepository(db),
        reminderRepository = reminderRepository,
        connectivity = connectivity,
    )

    @Test
    fun uiState_exitsLoadingWhenTheReminderListenerIsEmpty() = runTest {
        val db = backend(backgroundScope)
        val viewModel = viewModel(db, reminderRepository = EmptyReminderRepository())

        val state = withTimeout(2_000) { viewModel.uiState.first { !it.loading } }

        assertFalse(state.loadError)
        assertFalse(state.offline)
        assertTrue(state.transactions.isNotEmpty())
    }

    @Test
    fun uiState_exitsLoadingWhenTheReminderListenerNeverEmits() = runTest {
        val db = backend(backgroundScope)
        val viewModel = viewModel(db, reminderRepository = NeverEmittingReminderRepository())

        val state = withTimeout(2_000) { viewModel.uiState.first { !it.loading } }

        assertFalse(state.loadError)
        assertFalse(state.offline)
        assertTrue(state.transactions.isNotEmpty())
    }

    @Test
    fun uiState_offline_showsSavedDataAndTheBanner() = runTest {
        val db = backend(backgroundScope)
        val viewModel = viewModel(db, connectivity = AlwaysOfflineObserver)

        val state = withTimeout(2_000) { viewModel.uiState.first { !it.loading } }

        assertTrue(state.offline)
        assertTrue(state.transactions.isNotEmpty())
    }

    @Test
    fun uiState_reconnect_clearsTheOfflineBanner() = runTest {
        val db = backend(backgroundScope)
        val connectivity = MutableConnectivityObserver(online = false)
        val viewModel = viewModel(
            db,
            connectivity = connectivity,
            reminderRepository = EmptyReminderRepository(),
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val offline = withTimeout(2_000) { viewModel.uiState.first { !it.loading && it.offline } }
        assertTrue(offline.transactions.isNotEmpty())

        connectivity.online.value = true
        val reconnected = withTimeout(2_000) { viewModel.uiState.first { !it.offline } }

        assertFalse(reconnected.offline)
        assertFalse(reconnected.loading)
        assertTrue(reconnected.transactions.isNotEmpty())
    }

    @Test
    fun readError_isRecoverableWithRetry() = runTest {
        val db = backend(backgroundScope)
        db.failReadsWith = ErrorReason.NETWORK
        val viewModel = viewModel(db)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val error = withTimeout(2_000) { viewModel.uiState.first { it.loadError } }
        assertEquals(false, error.loading)

        db.failReadsWith = null
        viewModel.retry()

        val recovered = withTimeout(2_000) { viewModel.uiState.first { !it.loading && !it.loadError } }
        assertTrue(recovered.transactions.isNotEmpty())
    }

    @Test
    fun singleInnerReadFailure_showsLoadErrorAndRetryWithoutWipingLoadedData() = runTest {
        val db = backend(backgroundScope)
        val failingExpenses = FailingOnSecondEmissionExpenseRepository(FakeExpenseRepository(db))
        val viewModel = ActivityViewModel(
            userRepository = FakeUserRepository(db),
            groupRepository = FakeGroupRepository(db),
            expenseRepository = failingExpenses,
            reminderRepository = FakeReminderRepository(db),
            connectivity = AlwaysOnlineObserver,
        )
        val states = mutableListOf<ActivityUiState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { states += it }
        }

        val loaded = withTimeout(2_000) { viewModel.uiState.first { !it.loading && !it.loadError } }
        assertTrue(loaded.transactions.isNotEmpty())

        // Only the expense read fails, after content was already loaded.
        FakeExpenseRepository(db).addExpense(
            groupId = SeedData.FLAT, description = "Dinner", category = "Food",
            amountOre = 3_000, paidBy = SeedData.TIM,
            splitAmong = listOf(SeedData.TIM, SeedData.ANNA, SeedData.JONAS),
        )
        val error = withTimeout(2_000) { viewModel.uiState.first { it.loadError } }
        assertTrue(error.loadError)

        states.clear()
        viewModel.retry()

        val recovered = withTimeout(2_000) { viewModel.uiState.first { !it.loading && !it.loadError } }
        assertTrue(recovered.transactions.isNotEmpty())
        assertTrue(
            "Loaded data was wiped during retry: $states",
            states.none { !it.loadError && it.transactions.isEmpty() },
        )
    }

    /** Simulates a Firestore listener whose first snapshot is an empty list. */
    private class EmptyReminderRepository : ReminderRepository {
        override fun observeRemindersForMe(): Flow<List<Reminder>> = flowOf(emptyList())

        override suspend fun sendReminder(
            groupId: String,
            toUserId: String,
            amountOre: Long,
        ): AppResult<Unit> = AppResult.Error(ErrorReason.NOT_ALLOWED)
    }

    /** Simulates a Firestore listener that has not produced an initial snapshot yet. */
    private class NeverEmittingReminderRepository : ReminderRepository {
        override fun observeRemindersForMe(): Flow<List<Reminder>> = emptyFlow()

        override suspend fun sendReminder(
            groupId: String,
            toUserId: String,
            amountOre: Long,
        ): AppResult<Unit> = AppResult.Error(ErrorReason.NOT_ALLOWED)
    }

    /** One inner read throws on its second emission, like a transient listener error. */
    private class FailingOnSecondEmissionExpenseRepository(
        private val delegate: ExpenseRepository,
    ) : ExpenseRepository by delegate {
        override fun observeExpenses(groupId: String): Flow<List<Expense>> = flow {
            var emissions = 0
            delegate.observeExpenses(groupId).collect { expenses ->
                if (++emissions == 2) throw IOException("boom")
                emit(expenses)
            }
        }
    }

    private class MutableConnectivityObserver(online: Boolean) : ConnectivityObserver {
        val online = MutableStateFlow(online)
        override val isOnline: Flow<Boolean> = this.online
    }
}
