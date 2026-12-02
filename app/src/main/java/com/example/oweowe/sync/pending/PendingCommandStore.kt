package com.example.oweowe.sync.pending

/** Persistence for commands that must survive a process restart (NFR1). */
interface PendingCommandStore {
    suspend fun read(): List<PendingCommand>
    suspend fun write(commands: List<PendingCommand>)
}
