package com.example.oweowe.sync.pending

/** For tests, previews and the fake backend; the app uses SharedPreferences. */
class InMemoryPendingCommandStore(
    initial: List<PendingCommand> = emptyList(),
) : PendingCommandStore {

    private var commands: List<PendingCommand> = initial

    override suspend fun read(): List<PendingCommand> = commands

    override suspend fun write(commands: List<PendingCommand>) {
        this.commands = commands
    }
}
