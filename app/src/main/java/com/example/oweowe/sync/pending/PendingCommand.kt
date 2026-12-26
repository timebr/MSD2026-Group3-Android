package com.example.oweowe.sync.pending

import java.util.UUID

/** How the user identified the person to add (S10). */
enum class MemberLookup { EMAIL, PHONE }

/**
 * A write that could not run offline because it needs a server lookup first.
 * Firestore's own queue only covers writes that are already documents; this
 * queue keeps the user's intent until the lookup can run (NFR1).
 */
sealed interface PendingCommand {
    val id: String
    val groupId: String

    data class AddMember(
        override val id: String = UUID.randomUUID().toString(),
        override val groupId: String,
        val lookup: MemberLookup,
        val query: String,
    ) : PendingCommand
}
