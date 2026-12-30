package com.m8trx.twin.ops

import com.fasterxml.jackson.databind.JsonNode
import com.m8trx.twin.connect.http.ConnectResponse
import com.m8trx.twin.history.HistoryCsv
import org.slf4j.LoggerFactory
import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random

/**
 * Which restock tasks are finished — pure. The platform's rule opens one (`task.remediation.v1`, "Restock — understocked by N") each time a
 * sale takes a plan line under its quantity; the delivery and the top-up fill the line, but nothing ended the task (Denver, 2026-11-22: 962 open).
 *
 * The proof is the PLATFORM's own count of the line (`compliance_target_state`), never the twin's ledger: a task is finished only when its line
 * is `compliant`, holds at least the planned quantity, and was counted no earlier than the task was made. Anything less certain stays open.
 */
object RestockClose {
    const val SCHEMA = "task.remediation.v1"
    const val REASON = "understocked"

    /** Per site and pass, so a big morning is spread over a few hourly passes and the shared lock is never held long. */
    const val MAX_PER_PASS = 60

    data class RestockTask(
        val id: String,
        val createdAt: Instant,
        val assignedTo: String?,
        val reason: String?,
        val targetId: String?,
        val fixtureId: String?,
        val productId: String?,
    )

    /** One plan line as the platform last counted it; [inForce] = its plan is `active`. */
    data class Line(
        val targetId: String,
        val fixtureId: String?,
        val productId: String?,
        val inForce: Boolean,
        val status: String?,
        val actual: Int?,
        val required: Int?,
        val checkedAt: Instant?,
    )

    enum class Verdict { FULL, UNDER, NOT_COUNTED, NOT_IN_PLAN, OTHER_REASON }

    /** After a plan change the task's own line is out of force: the same product on the same FIXTURE in the plan in force decides instead. */
    fun verdict(t: RestockTask, lines: List<Line>): Verdict {
        if (t.reason != REASON) return Verdict.OTHER_REASON
        val inForce = lines.filter { it.inForce }
        val own = inForce.filter { it.targetId == t.targetId }.ifEmpty {
            inForce.filter { t.fixtureId != null && t.productId != null && it.fixtureId == t.fixtureId && it.productId == t.productId }
        }
        return when {
            own.isEmpty() -> Verdict.NOT_IN_PLAN
            own.any { it.actual == null || it.required == null || it.checkedAt == null } -> Verdict.NOT_COUNTED
            own.any { it.status != "compliant" || it.actual!! < it.required!! } -> Verdict.UNDER
            own.any { it.checkedAt!!.isBefore(t.createdAt) } -> Verdict.NOT_COUNTED
            else -> Verdict.FULL
        }
    }

    /** Who does the day's restocking at a site: up to three floor staff, the same ones all day; the manager when there are none. */
    fun crew(people: List<TaskDay.Person>, manager: TaskDay.Person?, seed: Long, slug: String, date: LocalDate): List<TaskDay.Person> =
        people.filter { TaskDay.isFloor(it) && it.userId != manager?.userId }.sortedBy { it.userId }
            .shuffled(Random(HistoryCsv.derive(seed, slug, date, "restock-close"))).take(3)
            .ifEmpty { listOfNotNull(manager) }

    /** One of the [crew] does a whole pass: a login lasts an hour and only six a minute may be made, so a person per task would hold up the pass. */
    fun onShift(crew: List<TaskDay.Person>, now: Instant): List<TaskDay.Person> =
        if (crew.isEmpty()) crew else listOf(crew[(now.epochSecond / 3600 % crew.size).toInt()])

    data class Plan(val close: List<Pair<RestockTask, TaskDay.Person>>, val counts: Map<Verdict, Int>, val leftForNextPass: Int)

    /** Oldest first. A task somebody already has stays theirs when they are still on the site's list. */
    fun plan(
        tasks: List<RestockTask>,
        lines: List<Line>,
        people: List<TaskDay.Person>,
        crew: List<TaskDay.Person>,
        skip: Set<String> = emptySet(),
        max: Int = MAX_PER_PASS,
    ): Plan {
        val judged = tasks.filterNot { it.id in skip }.sortedWith(compareBy({ it.createdAt }, { it.id })).map { it to verdict(it, lines) }
        val full = judged.filter { it.second == Verdict.FULL }.map { it.first }
        val close = full.take(max).mapIndexedNotNull { i, t ->
            val who = people.firstOrNull { it.userId == t.assignedTo } ?: crew.getOrNull(i % crew.size.coerceAtLeast(1))
            who?.let { t to it }
        }
        return Plan(close, judged.groupingBy { it.second }.eachCount(), full.size - close.size)
    }

    const val TASKS_GQL = "query TwinRestockTasks(\$site: uuid!) { task(where: {site_id: {_eq: \$site}, " +
        "status: {_in: [\"open\", \"assigned\", \"overdue\", \"in_progress\"]}, metadata: {_contains: {_schema: \"$SCHEMA\"}}}, " +
        "order_by: {created_at: asc}, limit: 2000) { id created_at assigned_to metadata } }"

    const val LINES_GQL = "query TwinRestockLines(\$site: uuid!, \$products: [uuid!]!) { compliance_target_state(where: {compliance_target: " +
        "{site_id: {_eq: \$site}, product_id: {_in: \$products}, compliance_directive: {status: {_eq: \"active\"}}}}) " +
        "{ target_id actual_quantity compliance_status last_checked_at " +
        "compliance_target { zone_id product_id required_quantity compliance_directive { status } } } }"

    private fun text(n: JsonNode): String? = n.asText("").ifBlank { null }.takeUnless { n.isNull }

    fun readTask(n: JsonNode): RestockTask {
        val m = n.path("metadata")
        return RestockTask(
            n.path("id").asText(),
            TaskDrive.parseTs(n.path("created_at").asText()),
            text(n.path("assigned_to")),
            text(m.path("reason")),
            text(m.path("compliance_target_id")),
            text(m.path("fixture_id")),
            text(m.path("product_id")),
        )
    }

    fun readLine(n: JsonNode): Line {
        val t = n.path("compliance_target")
        return Line(
            n.path("target_id").asText(),
            text(t.path("zone_id")),
            text(t.path("product_id")),
            t.path("compliance_directive").path("status").asText() == "active",
            text(n.path("compliance_status")),
            n.path("actual_quantity").takeIf { it.isNumber }?.asInt(),
            t.path("required_quantity").takeIf { it.isNumber }?.asInt(),
            text(n.path("last_checked_at"))?.let(TaskDrive::parseTs),
        )
    }
}

/** The calls of [RestockClose] at one site: two reads, then per finished task reassign (only when nobody has it), start and complete as that person. */
class RestockCloser(private val cfg: OpsConfig, private val ops: OpsClient) {
    private val log = LoggerFactory.getLogger(RestockCloser::class.java)

    data class Result(val closed: Int, val err: Int, val plan: RestockClose.Plan)

    fun site(
        slug: String,
        jwt: String,
        siteId: String,
        people: List<TaskDay.Person>,
        manager: TaskDay.Person?,
        skip: Set<String>,
        send: Boolean,
        closed: (id: String, by: String) -> Unit,
    ): Result {
        val tasks = ops.query(jwt, RestockClose.TASKS_GQL, mapOf("site" to siteId)).path("task").map(RestockClose::readTask)
        val products = tasks.mapNotNull { it.productId }.distinct()
        val lines = products.chunked(500).flatMap { some ->
            ops.query(jwt, RestockClose.LINES_GQL, mapOf("site" to siteId, "products" to some)).path("compliance_target_state")
                .map(RestockClose::readLine)
        }
        val crew = RestockClose.onShift(RestockClose.crew(people, manager, cfg.seed, slug, cfg.date), cfg.now)
        val p = RestockClose.plan(tasks, lines, people, crew, skip)
        fun n(v: RestockClose.Verdict) = p.counts[v] ?: 0
        log.info(
            "  {} {} restock tasks={} line full={} still under={} not counted since={} not in the plan={} other={} · closing {} by {} · next pass {}",
            if (send) "[LIVE]" else "[DRY]",
            slug,
            tasks.size,
            n(RestockClose.Verdict.FULL),
            n(RestockClose.Verdict.UNDER),
            n(RestockClose.Verdict.NOT_COUNTED),
            n(RestockClose.Verdict.NOT_IN_PLAN),
            n(RestockClose.Verdict.OTHER_REASON),
            p.close.size,
            p.close.map { it.second.name }.distinct(),
            p.leftForNextPass,
        )
        if (!send) return Result(0, 0, p)
        var done = 0
        var err = 0
        for ((t, who) in p.close) {
            if (t.assignedTo != who.userId) {
                val r = ops.send(jwt, "POST", "/tasks/${t.id}/reassign", mapOf("assigned_to" to who.userId))
                if (r !is ConnectResponse.Ok) {
                    err++
                    log.error("    restock {} reassign refused: {}", t.id, ops.describe(r))
                    if (err >= MAX_ERRORS) break else continue
                }
            }
            val email = cfg.staff.emailByName(slug, who.name)
            val asJwt = email?.let { ops.jwt(it) } ?: jwt
            ops.send(asJwt, "POST", "/tasks/${t.id}/start")
            val r = ops.send(asJwt, "POST", "/tasks/${t.id}/complete", emptyMap())
            if (r is ConnectResponse.Ok) {
                done++
                closed(t.id, email ?: "manager")
            } else {
                err++
                log.error("    restock {} complete refused: {}", t.id, ops.describe(r))
                if (err >= MAX_ERRORS) break
            }
        }
        return Result(done, err, p)
    }

    private companion object {
        /** A site that keeps refusing is left for the next pass. */
        const val MAX_ERRORS = 3
    }
}

/**
 * `./gradlew connectRestockClose` — READ-ONLY, always: what the restock part of the `tasks` step would close right now, per site. It signs in as
 * the site managers (kept logins) and reads; the closing itself runs only inside a live `connectTaskDay`.
 */
fun main() {
    val cfg = OpsConfig.fromEnv("M8TRX_TASKS")
    val log = LoggerFactory.getLogger("com.m8trx.twin.ops.RestockClose")
    val ops = OpsClient(cfg.apiBase, cfg.hasuraUrl, cfg::requirePassword, stateDir = cfg.stateDir)
    var full = 0
    var failed = 0
    cfg.stores.forEach { slug ->
        runCatching {
            val email = cfg.actorEmail(slug)
            val jwt = ops.jwt(email) ?: error("login refused")
            val people = TaskDrive.readPeople(ops, jwt, cfg.siteId(slug))
            val name = cfg.staff.rows.firstOrNull { it.email == email }?.name
            val manager = people.firstOrNull { it.name.equals(name, true) }
            val r = RestockCloser(cfg, ops).site(slug, jwt, cfg.siteId(slug), people, manager, emptySet(), send = false) { _, _ -> }
            full += r.plan.counts[RestockClose.Verdict.FULL] ?: 0
        }.onFailure {
            failed++
            log.error("  {} not read: {}", slug, it.message)
        }
    }
    log.info("restock tasks whose line is full: {} · sites not read: {} · nothing sent", full, failed)
    if (failed > 0) kotlin.system.exitProcess(1)
}
