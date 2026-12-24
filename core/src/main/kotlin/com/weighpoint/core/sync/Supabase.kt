package com.weighpoint.core.sync

import com.weighpoint.core.model.Calories
import com.weighpoint.core.model.Profile
import com.weighpoint.core.model.WeighIn
import com.weighpoint.core.net.HttpResponse
import com.weighpoint.core.net.HttpTransport
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URLEncoder
import java.time.Duration
import java.time.OffsetDateTime

@Serializable
data class Session(val userId: String, val email: String, val accessToken: String, val refreshToken: String, val expiresAt: Long)

class SupabaseException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { Network, WrongCredentials, EmailTaken, WeakPassword, InvalidEmail, ConfirmationRequired, SignedOut, RateLimited, Other }
}

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private suspend fun send(call: suspend () -> HttpResponse): HttpResponse = try {
    call()
} catch (e: IOException) {
    throw SupabaseException(SupabaseException.Kind.Network, "No connection", e)
}

class SupabaseAuth(
    private val http: HttpTransport,
    private val url: String,
    private val key: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Serializable
    private data class User(val id: String, val email: String? = null)

    @Serializable
    private data class TokenResponse(
        @SerialName("access_token") val accessToken: String? = null,
        @SerialName("refresh_token") val refreshToken: String? = null,
        @SerialName("expires_in") val expiresIn: Long = 3600,
        val user: User? = null,
    )

    suspend fun signUp(email: String, password: String) = authenticate("signup", credentials(email, password), email)

    suspend fun signIn(email: String, password: String) =
        authenticate("token?grant_type=password", credentials(email, password), email)

    suspend fun refresh(session: Session): Session =
        authenticate("token?grant_type=refresh_token", buildJsonObject { put("refresh_token", session.refreshToken) }, session.email)

    /** Best effort: the local session is dropped whether or not this reaches the server. */
    suspend fun signOut(session: Session) {
        runCatching { http.post("$url/auth/v1/logout?scope=local", headers() + ("Authorization" to "Bearer ${session.accessToken}"), "{}") }
    }

    private fun credentials(email: String, password: String) = buildJsonObject {
        put("email", email.trim())
        put("password", password)
    }

    private fun headers() = mapOf("apikey" to key, "Content-Type" to "application/json")

    private suspend fun authenticate(path: String, body: JsonObject, email: String): Session {
        val response = send { http.post("$url/auth/v1/$path", headers(), body.toString()) }
        if (response.status !in 200..299) throw error(response, refreshing = "refresh_token" in path)
        val token = json.decodeFromString<TokenResponse>(response.body)
        // Sign-up answers without a session when the project insists on confirming the address.
        val access = token.accessToken
            ?: throw SupabaseException(SupabaseException.Kind.ConfirmationRequired, "Email confirmation is on")
        val user = token.user ?: throw SupabaseException(SupabaseException.Kind.Other, "No user in response")
        return Session(user.id, user.email ?: email.trim(), access, token.refreshToken.orEmpty(), now() + token.expiresIn * 1000)
    }

    private fun error(response: HttpResponse, refreshing: Boolean): SupabaseException {
        val body = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
        fun field(name: String) = (body?.get(name) as? JsonPrimitive)?.contentOrNull
        val code = field("error_code") ?: field("code") ?: ""
        val kind = when {
            response.status == 429 -> SupabaseException.Kind.RateLimited
            response.status >= 500 -> SupabaseException.Kind.Network
            code == "email_not_confirmed" -> SupabaseException.Kind.ConfirmationRequired
            refreshing -> SupabaseException.Kind.SignedOut
            code == "invalid_credentials" -> SupabaseException.Kind.WrongCredentials
            code == "user_already_exists" || code == "email_exists" -> SupabaseException.Kind.EmailTaken
            code == "weak_password" -> SupabaseException.Kind.WeakPassword
            code == "email_address_invalid" || code == "validation_failed" -> SupabaseException.Kind.InvalidEmail
            else -> SupabaseException.Kind.Other
        }
        return SupabaseException(kind, field("msg") ?: field("error_description") ?: "HTTP ${response.status}")
    }
}

/**
 * Talks to the synced tables, which live in a schema of their own because the project is shared with
 * other apps. Row level security limits every request to the user's own rows.
 */
class SupabaseRemote(
    private val http: HttpTransport,
    private val url: String,
    private val key: String,
    private val accessToken: suspend () -> String,
) : SyncRemote {
    /** [id] tells the rows of one user apart; a profile has only one. */
    private class Table<T>(val name: String, val serializer: KSerializer<T>, val id: String?)

    private val weighIns = Table("weigh_ins", WeighIn.serializer(), "day")
    private val calories = Table("calories", Calories.serializer(), "day")
    private val profile = Table("profile", Profile.serializer(), null)

    override suspend fun pull(cursor: String?): Pair<Changes, String?> {
        // Transactions can commit slightly out of order, so re-read a little. Merging twice is harmless.
        val since = cursor?.let { OffsetDateTime.parse(it).minus(OVERLAP).toString() }
        val w = pull(weighIns, since)
        val c = pull(calories, since)
        val p = pull(profile, since)
        val newest = listOfNotNull(cursor, w.second, c.second, p.second).maxByOrNull { OffsetDateTime.parse(it).toInstant() }
        return Changes(w.first, c.first, p.first.firstOrNull()) to newest
    }

    private suspend fun <T> pull(table: Table<T>, since: String?): Pair<List<T>, String?> {
        val rows = mutableListOf<T>()
        var newest: String? = null
        val filter = since?.let { "&synced_at=gte." + URLEncoder.encode(it, "UTF-8") }.orEmpty()
        val order = listOfNotNull("synced_at", table.id).joinToString(",")
        while (true) {
            val response = request { auth ->
                http.get("$url/rest/v1/${table.name}?select=*&order=$order&limit=$PAGE&offset=${rows.size}$filter", auth + ("Accept-Profile" to SCHEMA))
            }
            val page = json.parseToJsonElement(response.body).jsonArray
            page.mapTo(rows) { json.decodeFromJsonElement(table.serializer, it) }
            page.lastOrNull()?.jsonObject?.get("synced_at")?.jsonPrimitive?.contentOrNull?.let { newest = it }
            if (page.size < PAGE) return rows to newest
        }
    }

    override suspend fun push(changes: Changes) {
        push(weighIns, changes.weighIns)
        push(calories, changes.calories)
        push(profile, listOfNotNull(changes.profile))
    }

    private suspend fun <T> push(table: Table<T>, rows: List<T>) {
        for (chunk in rows.chunked(PAGE)) {
            val body = json.encodeToString(ListSerializer(table.serializer), chunk)
            val key = listOfNotNull("user_id", table.id).joinToString(",")
            request { auth ->
                http.post(
                    "$url/rest/v1/${table.name}?on_conflict=$key",
                    auth + ("Content-Profile" to SCHEMA) + ("Prefer" to "resolution=merge-duplicates,return=minimal"),
                    body,
                )
            }
        }
    }

    private suspend fun request(call: suspend (Map<String, String>) -> HttpResponse): HttpResponse {
        val headers = mapOf("apikey" to key, "Authorization" to "Bearer ${accessToken()}", "Content-Type" to "application/json")
        val response = send { call(headers) }
        if (response.status in 200..299) return response
        val kind = when {
            response.status == 401 -> SupabaseException.Kind.SignedOut
            response.status == 429 -> SupabaseException.Kind.RateLimited
            response.status >= 500 -> SupabaseException.Kind.Network
            else -> SupabaseException.Kind.Other
        }
        throw SupabaseException(kind, "HTTP ${response.status}: ${response.body.take(300)}")
    }

    private companion object {
        const val SCHEMA = "weighpoint"
        const val PAGE = 500
        val OVERLAP: Duration = Duration.ofMinutes(2)
    }
}
