package com.example.oweowe.sync.pending

import android.content.Context
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Stores the queue as URL-encoded fields, so a value containing the separator
 * cannot corrupt the next command. SharedPreferences is enough for the small
 * queue and does not add a database dependency.
 */
class SharedPreferencesPendingCommandStore(context: Context) : PendingCommandStore {

    private val appContext = context.applicationContext

    private val preferences by lazy {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    override suspend fun read(): List<PendingCommand> = withContext(Dispatchers.IO) {
        preferences.getStringSet(KEY_COMMANDS, emptySet())
            .orEmpty()
            .mapNotNull(::decode)
    }

    override suspend fun write(commands: List<PendingCommand>) = withContext(Dispatchers.IO) {
        preferences.edit()
            .putStringSet(KEY_COMMANDS, commands.map(::encode).toSet())
            .apply()
    }

    private fun encode(command: PendingCommand): String = when (command) {
        is PendingCommand.AddMember -> listOf(
            TYPE_ADD_MEMBER,
            command.id,
            command.groupId,
            command.lookup.name,
            command.query,
        ).joinToString(SEPARATOR) { encodePart(it) }
    }

    private fun decode(raw: String): PendingCommand? {
        val parts = raw.split(SEPARATOR).map(::decodePart)
        if (parts.size != 5 || parts[0] != TYPE_ADD_MEMBER) return null
        return runCatching {
            PendingCommand.AddMember(
                id = parts[1],
                groupId = parts[2],
                lookup = MemberLookup.valueOf(parts[3]),
                query = parts[4],
            )
        }.getOrNull()
    }

    private fun encodePart(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun decodePart(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())

    private companion object {
        const val PREFERENCES_NAME = "pending_commands"
        const val KEY_COMMANDS = "commands"
        const val TYPE_ADD_MEMBER = "add-member"
        const val SEPARATOR = "\u001F"
    }
}
