package com.weighpoint.core.sync

import com.weighpoint.core.model.Calories
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.Synced
import com.weighpoint.core.model.WeighIn

data class Changes(val weighIns: List<WeighIn> = emptyList(), val calories: List<Calories> = emptyList(), val profile: Profile? = null) {
    val isEmpty get() = weighIns.isEmpty() && calories.isEmpty() && profile == null
}

/** The latest edit wins; the server's copy wins ties. */
fun <T : Synced> newest(local: T?, remote: T): T = if (local != null && local.updatedAt > remote.updatedAt) local else remote

/** The device's own database. */
interface SyncStore {
    suspend fun pending(): Changes

    /** Merges rows from the server, in one transaction. Local rows that win stay pending. */
    suspend fun merge(remote: Changes)

    /** Marks rows as uploaded, unless they changed again since [sent] was read. */
    suspend fun markSent(sent: Changes)

    suspend fun cursor(): String?
    suspend fun setCursor(cursor: String)
}

interface SyncRemote {
    /** Rows stored on the server since [cursor], and the cursor for next time. */
    suspend fun pull(cursor: String?): Pair<Changes, String?>
    suspend fun push(changes: Changes)
}

class SyncEngine(private val store: SyncStore, private val remote: SyncRemote) {
    /** Pulls before pushing, so conflicts are settled on this device with full information. */
    suspend fun sync() {
        val (incoming, cursor) = remote.pull(store.cursor())
        if (!incoming.isEmpty) store.merge(incoming)
        if (cursor != null) store.setCursor(cursor)
        // Edits can land while a push is in flight, so go around again a few times.
        repeat(3) {
            val outgoing = store.pending()
            if (outgoing.isEmpty) return
            remote.push(outgoing)
            store.markSent(outgoing)
        }
    }
}
