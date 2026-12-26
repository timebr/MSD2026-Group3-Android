package com.example.oweowe

import android.app.Application
import com.example.oweowe.data.connectivity.ConnectivityManagerConnectivityObserver
import com.example.oweowe.data.session.SharedPreferencesSessionStore
import com.example.oweowe.notifications.AndroidNotificationPresenter
import com.example.oweowe.notifications.NotificationCoordinator
import com.example.oweowe.sync.pending.SharedPreferencesPendingCommandStore
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Owns the [AppContainer] so every Activity and ViewModel shares one wiring. */
class OweOweApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var notifications: NotificationCoordinator

    override fun onCreate() {
        super.onCreate()
        // google-services.json is git-ignored. A checkout without it has no
        // default FirebaseApp, so the app still runs on the in-memory backend.
        val useFirebase = FirebaseApp.getApps(this).isNotEmpty()
        val sessionStore = SharedPreferencesSessionStore(this)
        container = AppContainer(
            useFirebase = useFirebase,
            connectivityObserver = ConnectivityManagerConnectivityObserver(this),
            pendingCommandStore = SharedPreferencesPendingCommandStore(this),
            appScope = applicationScope,
            sessionStore = sessionStore,
        )
        container.start()

        // Everything below needs the Firebase clients, so wait until the
        // background startup finished instead of initializing them on main.
        applicationScope.launch {
            container.startupState.filterIsInstance<StartupState.Ready>().first()

            if (useFirebase) {
                launch {
                    container.authRepository.currentUserId.collect { uid ->
                        sessionStore.writeUserId(uid)
                    }
                }
            }

            container.pendingCommandProcessor.start()
            notifications = NotificationCoordinator(
                authRepository = container.authRepository,
                userRepository = container.userRepository,
                groupRepository = container.groupRepository,
                expenseRepository = container.expenseRepository,
                reminderRepository = container.reminderRepository,
                syncStatusStore = container.syncStatusStore,
                presenter = AndroidNotificationPresenter(this@OweOweApplication),
                scope = applicationScope,
            ).also { it.start() }
        }
    }
}
