package com.example.oweowe.data.session

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Remembers the last signed-in UID so startup can choose a screen before Firebase Auth loads. */
interface SessionStore {
    suspend fun readUserId(): String?

    suspend fun writeUserId(userId: String?)
}

class SharedPreferencesSessionStore(context: Context) : SessionStore {

    private val appContext = context.applicationContext

    private val preferences by lazy {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    override suspend fun readUserId(): String? = withContext(Dispatchers.IO) {
        preferences.getString(KEY_USER_ID, null)
    }

    override suspend fun writeUserId(userId: String?) = withContext(Dispatchers.IO) {
        preferences.edit().apply {
            if (userId == null) remove(KEY_USER_ID) else putString(KEY_USER_ID, userId)
        }.apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "oweowe_session"
        const val KEY_USER_ID = "signed_in_user_id"
    }
}
