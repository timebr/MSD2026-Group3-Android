package com.example.oweowe.ui.activity

import com.example.oweowe.data.connectivity.AlwaysOfflineObserver
import com.example.oweowe.data.connectivity.AlwaysOnlineObserver
import com.example.oweowe.data.connectivity.ConnectivityObserver
import com.example.oweowe.data.model.Reminder
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.example.oweowe.data.repository.ReminderRepository
import com.example.oweowe.data.repository.fake.FakeBackend
import com.example.oweowe.data.repository.fake.FakeExpenseRepository
import com.example.oweowe.data.repository.fake.FakeGroupRepository
import com.example.oweowe.data.repository.fake.FakeReminderRepository
import com.example.oweowe.data.repository.fake.FakeUserRepository
import com.example.oweowe.data.repository.fake.SeedData
import com.example.oweowe.ui.MainDispatcherRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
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
            reminderRepository = NeverEmittingReminderRepository(),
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

    /** Simulates a Firestore listener that has not produced an initial snapshot yet. */
    private class NeverEmittingReminderRepository : ReminderRepository {
        override fun observeRemindersForMe(): Flow<List<Reminder>> = emptyFlow()

        override suspend fun sendReminder(
            groupId: String,
            toUserId: String,
            amountOre: Long,
        ): AppResult<Unit> = AppResult.Error(ErrorReason.NOT_ALLOWED)
    }

    private class MutableConnectivityObserver(online: Boolean) : ConnectivityObserver {
        val online = MutableStateFlow(online)
        override val isOnline: Flow<Boolean> = this.online
    }
}
