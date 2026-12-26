package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.ErrorReason
import com.google.android.gms.tasks.TaskCompletionSource
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FirebaseTimeoutTest {

    @Test
    fun awaitedTask_timesOutAtTheConfiguredDeadline() = runTest {
        val never = TaskCompletionSource<String>().task

        val error = runCatching {
            never.awaitWithTimeout(timeoutMs = 1)
        }.exceptionOrNull()

        assertTrue(error is TimeoutCancellationException)
        assertEquals(ErrorReason.NETWORK, error?.toErrorReason())
    }

    @Test
    fun firebaseCall_turnsATimeoutIntoANetworkError() = runTest {
        val never = TaskCompletionSource<String>().task

        val result = firebaseCall { never.awaitWithTimeout(timeoutMs = 1) }

        assertEquals(AppResult.Error(ErrorReason.NETWORK), result)
    }

    @Test
    fun productionDeadline_is15Seconds() {
        assertEquals(15_000L, AWAIT_TIMEOUT_MS)
    }
}
