package com.weighpoint.core

import com.weighpoint.core.model.*
import com.weighpoint.core.model.Unit
import com.weighpoint.core.net.*
import com.weighpoint.core.sync.*
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.*

class FakeHttp(private val reply: (method: String, url: String, body: String) -> HttpResponse) : HttpTransport {
    data class Call(val method: String, val url: String, val headers: Map<String, String>, val body: String)
    val calls = mutableListOf<Call>()
    override suspend fun get(url: String, headers: Map<String, String>) = run("GET", url, headers, "")
    override suspend fun post(url: String, headers: Map<String, String>, body: String) = run("POST", url, headers, body)
    private fun run(m: String, u: String, h: Map<String, String>, b: String): HttpResponse { calls += Call(m, u, h, b); return reply(m, u, b) }
}

private fun weigh(kg: Double, at: Long) = WeighIn("2026-12-23", kg, updatedAt = at)

class SyncEngineTest {
    private class Store(var row: WeighIn?, var dirty: Boolean = row != null) : SyncStore {
        var saved: String? = null
        override suspend fun pending() = Changes(listOfNotNull(row.takeIf { dirty }))
        override suspend fun merge(remote: Changes) = remote.weighIns.forEach { r -> row = newest(row, r); dirty = row != r }
        override suspend fun markSent(sent: Changes) = sent.weighIns.forEach { if (row == it) dirty = false }
        override suspend fun cursor() = saved
        override suspend fun setCursor(cursor: String) { saved = cursor }
    }

    private class Server : SyncRemote {
        var row: WeighIn? = null
        var beforePush: () -> kotlin.Unit = {}
        override suspend fun pull(cursor: String?) = Changes(listOfNotNull(row)) to "c"
        override suspend fun push(changes: Changes) { beforePush(); changes.weighIns.forEach { row = newest(row, it) } }
    }

    @Test fun `two phones agree on the latest weight`() = runTest {
        val server = Server(); val a = Store(weigh(82.0, 10)); val b = Store(weigh(81.5, 20))
        SyncEngine(b, server).sync(); SyncEngine(a, server).sync(); SyncEngine(b, server).sync()
        assertEquals(listOf(81.5, 81.5, 81.5), listOf(a.row, b.row, server.row).map { it!!.kg }); assertFalse(a.dirty || b.dirty)
    }

    @Test fun `an edit made during upload is uploaded too`() = runTest {
        val server = Server(); val store = Store(weigh(82.0, 10))
        server.beforePush = { store.row = weigh(81.0, 11) }
        SyncEngine(store, server).sync()
        assertEquals(81.0, server.row!!.kg); assertFalse(store.dirty)
    }
}

class SupabaseTest {
    private fun auth(status: Int, body: String) = SupabaseAuth(FakeHttp { _, _, _ -> HttpResponse(status, body) }, "https://x", "k") { 1000 }
    private suspend fun kind(block: suspend () -> kotlin.Unit) = assertFailsWith<SupabaseException> { block() }.kind

    @Test fun `signs in and reports each failure`() = runTest {
        val ok = """{"access_token":"a","refresh_token":"r","expires_in":3600,"user":{"id":"u","email":"me@example.com"}}"""
        assertEquals(Session("u", "me@example.com", "a", "r", 3_601_000), auth(200, ok).signIn("me@example.com", "pw"))
        assertEquals(SupabaseException.Kind.WrongCredentials, kind { auth(400, """{"error_code":"invalid_credentials","msg":"x"}""").signIn("e", "p") })
        assertEquals(SupabaseException.Kind.EmailTaken, kind { auth(422, """{"error_code":"user_already_exists"}""").signUp("e", "p") })
        assertEquals(SupabaseException.Kind.SignedOut, kind { auth(400, """{"error_code":"refresh_token_not_found"}""").refresh(Session("u", "e", "a", "r", 0)) })
        assertEquals(SupabaseException.Kind.Network, kind { SupabaseAuth(FakeHttp { _, _, _ -> throw IOException() }, "x", "k").signIn("e", "p") })
    }

    @Test fun `pulls every page of its own schema and overlaps the cursor`() = runTest {
        fun row(i: Int) = """{"user_id":"u","day":"2026-12-23","kg":82.191,"deleted":false,"updated_at":$i,"synced_at":"2026-12-23T10:00:00.${"%06d".format(i)}+00:00"}"""
        val http = FakeHttp { _, url, _ ->
            val offset = Regex("offset=(\\d+)").find(url)!!.groupValues[1].toInt()
            when {
                "/profile" in url -> HttpResponse(200, """[{"user_id":"u","goal_kg":78,"height_cm":null,"unit":"lb","updated_at":5,"synced_at":"2026-12-23T09:30:00+00:00"}]""")
                "/weigh_ins" in url -> HttpResponse(200, (offset until minOf(offset + 500, 501)).joinToString(",", "[", "]") { row(it) })
                else -> HttpResponse(200, "[]")
            }
        }
        val (changes, cursor) = SupabaseRemote(http, "https://x", "k") { "token" }.pull("2026-12-23T09:00:00+00:00")
        assertEquals(501, changes.weighIns.size); assertEquals(82.191, changes.weighIns[0].kg)
        assertEquals(Profile(78.0, null, Unit.Lb, 5), changes.profile)
        assertEquals("2026-12-23T10:00:00.000500+00:00", cursor)
        assertTrue(http.calls.all { "synced_at=gte.2026-12-23T08%3A58Z" in it.url && it.headers["Authorization"] == "Bearer token" && it.headers["Accept-Profile"] == "weighpoint" })
    }

    @Test fun `pushes column names the database knows`() = runTest {
        val http = FakeHttp { _, _, _ -> HttpResponse(201, "") }
        SupabaseRemote(http, "https://x", "k") { "t" }.push(Changes(listOf(weigh(82.0, 1)), listOf(Calories("2026-12-23", 2000, updatedAt = 1)), Profile(updatedAt = 1)))
        assertEquals(listOf("weigh_ins?on_conflict=user_id,day", "calories?on_conflict=user_id,day", "profile?on_conflict=user_id"), http.calls.map { it.url.substringAfter("/rest/v1/") })
        assertTrue(http.calls.all { it.headers["Content-Profile"] == "weighpoint" })
        assertEquals("""[{"goal_kg":null,"height_cm":null,"unit":"kg","updated_at":1}]""", http.calls[2].body)
        assertEquals("""[{"day":"2026-12-23","kg":82.0,"deleted":false,"updated_at":1}]""", http.calls[0].body)
    }
}
