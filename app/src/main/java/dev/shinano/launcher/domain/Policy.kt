package dev.shinano.launcher.domain

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.security.MessageDigest
import java.time.Instant

/** API サーバから届く方針(SPEC-M18 9.2。形は `mcp-server/src/schema.ts` と同じ)。 */
@Serializable
data class PolicyRule(
    val id: String,
    @SerialName("package") val packageName: String,
    val channel: String? = null,
    val titleContains: String? = null,
    val textContains: String? = null,
    val lane: Lane,
    val templateId: String? = null,
    val priority: Int = 100,
    val reason: String,
) {
    fun toRule() = EditorRule("policy:$id", packageName, lane, channel, null, null, titleContains, textContains, templateId, priority, reason)
}

@Serializable
data class PolicyTemplate(val id: String, val variants: List<String>)

@Serializable
data class PolicyGreeting(@SerialName("when") val time: String, val text: String)

@Serializable
data class PolicyPersona(val name: String, val callsUser: String, val greetings: List<PolicyGreeting> = emptyList())

@Serializable
data class PolicyContent(val rules: List<PolicyRule> = emptyList(), val templates: List<PolicyTemplate> = emptyList(), val persona: PolicyPersona? = null)

@Serializable
data class Policy(
    @SerialName("schema_version") val schemaVersion: Int,
    val version: Int,
    @SerialName("generated_at") val generatedAt: String,
    @SerialName("content_hash") val contentHash: String,
    val note: String,
    val content: PolicyContent,
)

sealed interface PolicyResult {
    data class Ok(val policy: Policy) : PolicyResult

    /** 使わない。[version] が読めないときは null。 */
    data class Rejected(val version: Int?, val code: String) : PolicyResult

    /** すでに使っている・断った版。 */
    data object Known : PolicyResult
}

/** 届いた方針の検証(SPEC-M18 9.3)。サーバの検証は当てにせず、端末でもう一度すべて調べる。 */
object PolicyCheck {
    const val SCHEMA_VERSION = 1
    const val DECLINED = "DECLINED"
    const val MAX_BYTES = 1024 * 1024

    private val strict = Json { ignoreUnknownKeys = false }
    private val idForm = Regex("[a-z0-9][a-z0-9._-]{0,63}")
    private val packageForm = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    private val slotForm = Regex("\\{([^{}]*)\\}")
    private val link = Regex("https?:|www\\.", RegexOption.IGNORE_CASE)
    private val digit = Regex("[0-9０-９]")

    /** @param applied 使っている版 @param declined 断った版 */
    fun check(text: String, applied: Int?, declined: Set<Int>): PolicyResult {
        val root = runCatching { strict.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return PolicyResult.Rejected(null, "INVALID")
        val version = (root["version"] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 1 } ?: return PolicyResult.Rejected(null, "INVALID")
        fun reject(code: String) = PolicyResult.Rejected(version, code)
        if (version == applied || version in declined) return PolicyResult.Known
        if ((root["schema_version"] as? JsonPrimitive)?.intOrNull != SCHEMA_VERSION) return reject("UNKNOWN_SCHEMA")
        if (applied != null && version < applied) return reject("OUTDATED")
        val policy = runCatching { strict.decodeFromJsonElement(Policy.serializer(), root) }.getOrNull() ?: return reject("INVALID")
        if (sha256(root.getValue("content").toString()) != policy.contentHash) return reject("HASH_MISMATCH")
        if (policy.content.rules.any { EditorRules.isProtectedPackage(it.packageName) }) return reject("HARD_RULE")
        return if (isValid(policy)) PolicyResult.Ok(policy) else reject("INVALID")
    }

    private fun isValid(p: Policy): Boolean {
        val c = p.content
        val templates = c.templates.map { it.id }
        fun String?.fits(max: Int) = this == null || length in 1..max
        fun line(s: String, max: Int) = s.fits(max) && !link.containsMatchIn(s)
        return p.note.length <= 500 && c.rules.size <= 500 && c.templates.size <= 200 &&
            templates.distinct().size == templates.size && c.rules.map { it.id }.distinct().size == c.rules.size &&
            c.rules.all { r ->
                idForm.matches(r.id) && r.packageName.length <= 200 && packageForm.matches(r.packageName) &&
                    r.channel.fits(200) && r.titleContains.fits(100) && r.textContains.fits(100) && r.reason.fits(200) &&
                    r.priority in 0..1000 && (r.lane == Lane.REPLACE) == (r.templateId != null) &&
                    (r.templateId == null || r.templateId in templates)
            } &&
            c.templates.all { t ->
                idForm.matches(t.id) && t.variants.size in 1..10 && t.variants.all { v ->
                    line(v, 240) && !digit.containsMatchIn(v) && slotForm.findAll(v).all { it.groupValues[1] in setOf("app", "title", "text") }
                }
            } &&
            (c.persona == null || (line(c.persona.name, 40) && line(c.persona.callsUser, 40) && c.persona.greetings.size <= 30 &&
                c.persona.greetings.all { it.time in setOf("morning", "daytime", "night") && line(it.text, 120) }))
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** 今の方針との差(承認の画面に出す)。 */
data class PolicyChange(val kind: Kind, val title: String, val detail: String) {
    enum class Kind(val mark: String) { ADDED("+"), REMOVED("−"), CHANGED("±") }

    companion object {
        fun between(old: PolicyContent, new: PolicyContent, label: (String) -> String): List<PolicyChange> {
            fun rule(r: PolicyRule) = listOfNotNull(
                r.lane.label, r.templateId?.let { "メッセージ: $it" }, r.channel?.let { "通知カテゴリ: $it" }, r.titleContains?.let { "タイトルに「$it」を含む" },
                r.textContains?.let { "本文に「$it」を含む" }, "優先度: ${r.priority}".takeIf { _ -> r.priority != 100 }, r.reason,
            ).joinToString("\n")
            fun <T> diff(a: List<T>, b: List<T>, id: (T) -> String, title: (T) -> String, detail: (T) -> String): List<PolicyChange> {
                val before = a.associateBy(id)
                val after = b.associateBy(id)
                return b.mapNotNull { n ->
                    val o = before[id(n)]
                    when {
                        o == null -> PolicyChange(Kind.ADDED, title(n), detail(n))
                        o != n -> PolicyChange(Kind.CHANGED, title(n), "${detail(o)}\n→ ${detail(n)}")
                        else -> null
                    }
                } + a.filter { id(it) !in after }.map { PolicyChange(Kind.REMOVED, title(it), detail(it)) }
            }
            val times = mapOf("morning" to "朝", "daytime" to "昼", "night" to "夜")
            fun persona(p: PolicyPersona) = "名前: ${p.name}\n呼び方: ${p.callsUser}" + p.greetings.joinToString("") { "\n${times[it.time] ?: it.time}: ${it.text}" }
            return diff(old.rules, new.rules, { it.id }, { label(it.packageName) }, ::rule) +
                diff(old.templates, new.templates, { it.id }, { "メッセージ: ${it.id}" }, { it.variants.joinToString("\n") }) +
                diff(listOfNotNull(old.persona), listOfNotNull(new.persona), { "persona" }, { "キャラクター" }, ::persona)
        }
    }
}

/** API サーバへ送る集計(SPEC-M18 9.3)。件名・本文・送信者を入れる項目がない。 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class EditorReport(
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("generated_at") val generatedAt: String,
    @SerialName("period_days") val periodDays: Int,
    @EncodeDefault @SerialName("applied_version") val appliedVersion: Int? = null,
    val rejected: List<Rejection>,
    val apps: List<App>,
) {
    @Serializable
    data class Rejection(val version: Int, val code: String)

    @Serializable
    data class App(
        @SerialName("package") val packageName: String,
        val total: Int,
        val wrong: Int,
        val reasons: Map<String, Int>,
        val candidates: Map<String, Int>,
    )

    fun toJson(pretty: Boolean = false): String = (if (pretty) prettyJson else Json).encodeToString(serializer(), this)

    companion object {
        const val PERIOD_DAYS = 7
        private val prettyJson = Json { prettyPrint = true }

        /** サーバが受け付ける識別名(`mcp-server/src/schema.ts` と同じ)。端末本体の `android` はドットがなく、1 件でも混ざると集計全体が 422 で断られる。 */
        private val packageFormat = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

        /** 金融・認証のアプリは、名前も送らない。 */
        fun create(records: List<NotifRecord>, config: EditorConfig, now: Long): EditorReport = EditorReport(
            schemaVersion = PolicyCheck.SCHEMA_VERSION,
            generatedAt = Instant.ofEpochMilli(now).toString(),
            periodDays = PERIOD_DAYS,
            appliedVersion = config.policy?.version,
            rejected = config.declined.map { Rejection(it.key, it.value) },
            apps = records
                .filter { it.reason != Reason.PROTECTED_APP && packageFormat.matches(it.packageName) && it.createdAt >= now - PERIOD_DAYS * 24L * 60 * 60 * 1000 }
                .groupBy { it.packageName }.toSortedMap().entries.take(1000).map { (pkg, list) ->
                    App(
                        pkg, list.size, list.count { it.wrong },
                        list.groupingBy { it.reason.name }.eachCount().toSortedMap(),
                        list.mapNotNull { it.candidate?.name }.groupingBy { it }.eachCount().toSortedMap(),
                    )
                },
        )
    }
}
