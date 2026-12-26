package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.model.SyncStatus
import com.example.oweowe.data.model.User
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.example.oweowe.sync.SyncStatusStore
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class FirebaseAuthRepositoryTest {

    @Test
    fun authSucceedsWhileProfileWriteNeverCompletes_registrationSucceedsAndStatusStaysPending() = runTest {
        val store = SyncStatusStore()
        val neverCompletingProfile = TaskCompletionSource<Void>()

        val result = register(
            store = store,
            createAuthUser = { _, _ -> "uid-1" },
            writeProfile = { _, _ -> neverCompletingProfile.task },
        )

        assertEquals(AppResult.Success(Unit), result)
        assertEquals(SyncStatus.PENDING, store.statuses.value["user:uid-1:profile"])
    }

    @Test
    fun profileWriteCompletesLater_statusBecomesSyncedWithoutChangingRegistrationResult() = runTest {
        val store = SyncStatusStore()
        val profile = TaskCompletionSource<Void>()

        val result = register(
            store = store,
            createAuthUser = { _, _ -> "uid-2" },
            writeProfile = { _, _ -> profile.task },
        )

        assertEquals(AppResult.Success(Unit), result)
        assertEquals(SyncStatus.PENDING, store.statuses.value["user:uid-2:profile"])

        profile.setResult(null)

        assertEquals(SyncStatus.SYNCED, store.statuses.value["user:uid-2:profile"])
    }

    @Test
    fun authTimeoutStillFailsRegistration() = runTest {
        val store = SyncStatusStore()

        val result = register(
            store = store,
            createAuthUser = { _, _ -> withTimeout(1) { awaitCancellation() } },
            writeProfile = { _, _ -> TaskCompletionSource<Void>().task },
        )

        assertEquals(AppResult.Error(ErrorReason.NETWORK), result)
    }

    private suspend fun register(
        store: SyncStatusStore,
        createAuthUser: suspend (String, String) -> String,
        writeProfile: (String, User) -> Task<Void>,
    ): AppResult<Unit> = registerUser(
        fullName = "Myrto Florou",
        email = "myrto@test.dk",
        password = "secret123",
        phone = "+45 12345678",
        syncStatusStore = store,
        createAuthUser = createAuthUser,
        writeProfile = writeProfile,
    )
}
