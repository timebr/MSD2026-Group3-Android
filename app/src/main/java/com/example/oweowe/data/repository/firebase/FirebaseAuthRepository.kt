package com.example.oweowe.data.repository.firebase

import com.example.oweowe.data.model.User
import com.example.oweowe.data.repository.AppResult
import com.example.oweowe.data.repository.AuthRepository
import com.example.oweowe.domain.normalizePhone
import com.example.oweowe.sync.SyncStatusStore
import com.google.android.gms.tasks.Task
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.flow.Flow

class FirebaseAuthRepository(
    private val auth: FirebaseAuth = Firebase.auth,
    private val db: FirebaseFirestore = Firebase.firestore,
    private val syncStatusStore: SyncStatusStore = SyncStatusStore(),
) : AuthRepository {

    override val currentUserId: Flow<String?> = auth.uidFlow()

    override suspend fun register(
        fullName: String, email: String, password: String, phone: String,
    ): AppResult<Unit> = registerUser(
        fullName = fullName,
        email = email,
        password = password,
        phone = phone,
        syncStatusStore = syncStatusStore,
        createAuthUser = { mail, pass ->
            val result = auth.createUserWithEmailAndPassword(mail, pass).awaitWithTimeout()
            result.user?.uid ?: error("Firebase returned no user after registration")
        },
        writeProfile = { uid, profile -> db.collection("users").document(uid).set(profile) },
    )

    override suspend fun signIn(email: String, password: String): AppResult<Unit> = firebaseCall {
        auth.signInWithEmailAndPassword(email.trim().lowercase(), password).awaitWithTimeout()
        Unit
    }

    override suspend fun signOut() {
        auth.signOut()
    }
}

/**
 * FR1 / NFR2 / NFR4: registration succeeds as soon as Auth creates the account.
 * The profile document write is tracked in the background (PENDING/SYNCED/FAILED)
 * instead of blocking the form, so a slow or offline Firestore write never turns
 * a created account into a false registration failure.
 */
internal suspend fun registerUser(
    fullName: String,
    email: String,
    password: String,
    phone: String,
    syncStatusStore: SyncStatusStore,
    createAuthUser: suspend (String, String) -> String,
    writeProfile: (String, User) -> Task<Void>,
): AppResult<Unit> = firebaseCall {
    val mail = email.trim().lowercase()

    // 1. Firebase Auth creates the account (and signs the user in)
    val uid = createAuthUser(mail, password)

    // 2. our profile document users/{uid}, tracked without waiting for the server
    val trimmedPhone = phone.trim()
    val profile = User(
        uid = uid,
        fullName = fullName.trim(),
        email = mail,
        phone = trimmedPhone,
        phoneNormalized = normalizePhone(trimmedPhone),
        createdAt = System.currentTimeMillis(),
    )
    syncStatusStore.trackWrite(
        "user:$uid:profile",
        "Profile",
        writeProfile(uid, profile),
    )
    Unit
}
