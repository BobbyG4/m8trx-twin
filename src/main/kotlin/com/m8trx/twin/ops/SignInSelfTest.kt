package com.m8trx.twin.ops

import com.m8trx.twin.connect.http.ConnectHttp
import com.m8trx.twin.connect.http.ConnectResponse
import com.m8trx.twin.connect.model.ConnectMappers
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.util.Base64

/**
 * Offline (run by `demoStepsSelfTest`): [OpsClient] across hourly passes against a local stub whose JWTs last one hour, as the platform's do.
 * One password login a day per person, renewed in between; a renewal that is refused or names somebody else falls back to a login.
 */
internal fun signInRenewal() {
    val mapper = ConnectMappers.camel
    var nowMs = Instant.parse("2026-12-30T12:00:00Z").toEpochMilli()
    var serial = 0
    var logins = 0
    var renewAs: String? = null // the stub answers a renewal as this person instead
    val refreshOf = HashMap<String, String>() // refresh token -> person
    val dead = HashSet<String>() // JWTs the stub no longer accepts
    fun jwt(who: String): String {
        val claims = mapper.writeValueAsBytes(mapOf("sub" to who, "n" to ++serial, "exp" to nowMs / 1000 + 3600))
        return "h." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims) + ".s"
    }
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { ex ->
        val body = ex.requestBody.readBytes()
        val bearer = ex.requestHeaders.getFirst("Authorization").orEmpty().removePrefix("Bearer ")
        val path = ex.requestURI.path
        val (code, payload) = when {
            path.endsWith("/auth/login") -> {
                logins++
                val who = mapper.readTree(body).path("email").asText()
                val refresh = "refresh-${++serial}".also { refreshOf[it] = who }
                200 to mapOf("accessToken" to jwt(who), "refreshToken" to refresh, "user" to mapOf("email" to who))
            }

            path.endsWith("/auth/me") -> refreshOf[bearer]?.let { who ->
                200 to mapOf("accessToken" to jwt(renewAs ?: who), "user" to mapOf("email" to (renewAs ?: who)))
            } ?: (401 to mapOf("error" to "UNAUTHORIZED"))

            OpsClient.expiry(bearer)?.isAfter(Instant.ofEpochMilli(nowMs)) == true && bearer !in dead -> 200 to mapOf("ok" to true)

            else -> 401 to mapOf("error" to "UNAUTHORIZED")
        }
        val bytes = mapper.writeValueAsBytes(payload)
        ex.sendResponseHeaders(code, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
    server.start()
    val state = Files.createTempDirectory("twin-sign-in")
    try {
        val base = "http://127.0.0.1:${server.address.port}/api/v2"
        fun client() = OpsClient(base, "$base/graphql", { "pw" }, ConnectHttp(), state, { Instant.ofEpochMilli(nowMs) }, { nowMs += it })
        fun OpsClient.works(token: String) = send(token, "GET", "/ping") is ConnectResponse.Ok
        val people = (1..16).map { "p$it@x.test" }

        // twelve hourly passes, a new client each as on the box: everybody signs in once, then is renewed without a login or a wait
        repeat(12) { pass ->
            val c = client()
            val started = nowMs
            check(people.all { p -> c.works(c.jwt(p)!!) }) { "pass $pass: a call was refused" }
            check(c.logins == if (pass == 0) 16 else 0) { "pass $pass made ${c.logins} logins" }
            check(c.renewals == if (pass == 0) 0 else 16) { "pass $pass made ${c.renewals} renewals" }
            if (pass > 0) check(nowMs == started) { "pass $pass waited ${nowMs - started} ms" }
            nowMs = started + 3_600_000L
        }
        check(logins == 16) { "$logins logins over twelve passes" }
        val kept = Files.list(state.resolve("ops/jwt")).use { it.toList() }
        check(kept.size == 32 && kept.all { Files.getPosixFilePermissions(it) == PosixFilePermissions.fromString("rw-------") }) {
            "${kept.size} files kept, or one is readable by others"
        }

        // a second step of the same pass reuses the JWT as it is
        client().let { c -> check(c.jwt(people[0]) != null && c.renewals == 1) { "the first step should renew" } }
        client().let { c -> check(c.jwt(people[0]) != null && c.renewals == 0 && c.logins == 0) { "the second step should reuse" } }

        // a kept JWT refused in mid-step: replaced once, and the caller's old string goes on working
        client().let { c ->
            val old = c.jwt(people[0])!!
            dead += old
            check(c.works(old) && c.works(old) && c.works(old)) { "the old token stopped working after its replacement" }
            check(c.renewals == 1 && c.logins == 0) { "replaced with ${c.renewals} renewals and ${c.logins} logins" }
        }

        // the refresh token is over: one login, and the new pair is kept
        nowMs += 3_600_000L
        refreshOf.clear()
        client().let { c -> check(c.works(c.jwt(people[1])!!) && c.logins == 1 && c.renewals == 0) { "an ended refresh token must lead to a login" } }
        nowMs += 3_600_000L
        client().let { c -> check(c.works(c.jwt(people[1])!!) && c.logins == 0 && c.renewals == 1) { "the new refresh token was not kept" } }

        // a renewal that names somebody else is never used
        nowMs += 3_600_000L
        renewAs = "other@x.test"
        client().let { c -> check(c.jwt(people[1]) != null && c.logins == 1 && c.renewals == 0) { "another person's token was taken" } }
    } finally {
        server.stop(0)
        state.toFile().deleteRecursively()
    }
}
