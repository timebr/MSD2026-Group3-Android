package com.example.oweowe.sync.pending

/** The ViewModel's only way to keep an add-member intent for later (NFR1). */
interface PendingMemberAdder {
    suspend fun enqueueAddMember(groupId: String, lookup: MemberLookup, query: String)

    companion object {
        /** For tests that do not exercise offline commands. */
        val Noop: PendingMemberAdder = object : PendingMemberAdder {
            override suspend fun enqueueAddMember(
                groupId: String,
                lookup: MemberLookup,
                query: String,
            ) = Unit
        }
    }
}
