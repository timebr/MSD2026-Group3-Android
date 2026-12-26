package com.example.oweowe

import com.example.oweowe.data.connectivity.AlwaysOnlineObserver
import com.example.oweowe.data.connectivity.ConnectivityObserver
import com.example.oweowe.data.repository.AuthRepository
import com.example.oweowe.data.repository.ExpenseRepository
import com.example.oweowe.data.repository.GroupRepository
import com.example.oweowe.data.repository.ReminderRepository
import com.example.oweowe.data.repository.UserRepository
import com.example.oweowe.data.repository.fake.FakeAuthRepository
import com.example.oweowe.data.repository.fake.FakeBackend
import com.example.oweowe.data.repository.fake.FakeExpenseRepository
import com.example.oweowe.data.repository.fake.FakeGroupRepository
import com.example.oweowe.data.repository.fake.FakeReminderRepository
import com.example.oweowe.data.repository.fake.FakeUserRepository
import com.example.oweowe.data.repository.fake.SeedData
import com.example.oweowe.data.repository.firebase.FirebaseAuthRepository
import com.example.oweowe.data.repository.firebase.FirebaseExpenseRepository
import com.example.oweowe.data.repository.firebase.FirebaseGroupRepository
import com.example.oweowe.data.repository.firebase.FirebaseReminderRepository
import com.example.oweowe.data.repository.firebase.FirebaseUserRepository
import com.example.oweowe.data.session.SessionStore
import com.example.oweowe.sync.SyncStatusStore
import com.example.oweowe.sync.pending.InMemoryPendingCommandStore
import com.example.oweowe.sync.pending.PendingCommandProcessor
import com.example.oweowe.sync.pending.PendingCommandQueue
import com.example.oweowe.sync.pending.PendingCommandStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Whether the cached session has been read and the Firebase clients are ready. */
sealed interface StartupState {
    data object Loading : StartupState
    data class Ready(val userId: String?) : StartupState
}

/**
 * The one place where implementations are wired. The UI only sees the repository
 * interfaces and [ConnectivityObserver]; swapping the Fake… implementations for
 * Firestore ones is a change in this file only.
 *
 * Firebase Auth and Firestore are initialized on [appScope] during [start], not
 * in the constructor: both read disk on their first call and would otherwise
 * block the first frame and trip StrictMode (NFR2, NFR3).
 */
class AppContainer(
    val useFirebase: Boolean = false,
    val connectivityObserver: ConnectivityObserver = AlwaysOnlineObserver,
    pendingCommandStore: PendingCommandStore = InMemoryPendingCommandStore(),
    private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val sessionStore: SessionStore? = null,
) {
    /** Public so a debug menu or a test can turn the knobs (delay, failNextWith). */
    val fakeBackend = FakeBackend(startSignedInAs = if (useFirebase) null else SeedData.TIM)

    /**
     * The signed-in user at process start, known before the first screen is
     * chosen. For Firebase this is filled from [sessionStore] during [start].
     */
    @Volatile
    var initialUserId: String? =
        if (useFirebase) null else fakeBackend.currentUserId.value
        private set

    private val _startupState = MutableStateFlow<StartupState>(
        if (useFirebase) StartupState.Loading else StartupState.Ready(initialUserId),
    )
    val startupState: StateFlow<StartupState> = _startupState.asStateFlow()

    @Volatile
    private var started = false

    /** Shared UI selection: the group picked on S4 drives the current group on S3. */
    val selectedGroupStore = SelectedGroupStore()

    /** PENDING/SYNCED/FAILED for writes made by this process (NFR4, NFR5). */
    val syncStatusStore = SyncStatusStore()

    val authRepository: AuthRepository by lazy {
        if (useFirebase) {
            FirebaseAuthRepository(syncStatusStore = syncStatusStore)
        } else {
            FakeAuthRepository(fakeBackend)
        }
    }
    val userRepository: UserRepository by lazy {
        if (useFirebase) {
            FirebaseUserRepository(syncStatusStore = syncStatusStore)
        } else {
            FakeUserRepository(fakeBackend)
        }
    }
    val groupRepository: GroupRepository by lazy {
        if (useFirebase) {
            FirebaseGroupRepository(syncStatusStore = syncStatusStore)
        } else {
            FakeGroupRepository(fakeBackend)
        }
    }
    val expenseRepository: ExpenseRepository by lazy {
        if (useFirebase) {
            FirebaseExpenseRepository(syncStatusStore = syncStatusStore)
        } else {
            FakeExpenseRepository(fakeBackend)
        }
    }
    val reminderRepository: ReminderRepository by lazy {
        if (useFirebase) {
            FirebaseReminderRepository(syncStatusStore = syncStatusStore)
        } else {
            FakeReminderRepository(fakeBackend)
        }
    }

    private val pendingCommandQueue = PendingCommandQueue(pendingCommandStore)

    /** Replays offline member additions when the connection returns (NFR1). */
    val pendingCommandProcessor: PendingCommandProcessor by lazy {
        PendingCommandProcessor(
            queue = pendingCommandQueue,
            groupRepository = groupRepository,
            syncStatusStore = syncStatusStore,
            connectivity = connectivityObserver,
            scope = appScope,
        )
    }

    /**
     * Reads the cached UID and initializes the Firebase clients on a background
     * thread. The first screen waits for [startupState] to become Ready.
     */
    fun start() {
        if (!useFirebase || started) return
        started = true
        appScope.launch {
            val cachedUserId = runCatching { sessionStore?.readUserId() }.getOrNull()
            initialUserId = cachedUserId
            runCatching { authRepository }
            _startupState.value = StartupState.Ready(cachedUserId)
            // Warm up remaining Firebase clients after the first screen is chosen,
            // on IO to avoid competing with UI rendering.
            appScope.launch(Dispatchers.IO) { runCatching { warmUp() } }
        }
    }

    private fun warmUp(): List<Any> = listOf(
        authRepository,
        userRepository,
        groupRepository,
        expenseRepository,
        reminderRepository,
    )
}
