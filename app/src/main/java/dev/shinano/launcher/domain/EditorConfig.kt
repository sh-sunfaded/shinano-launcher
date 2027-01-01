package dev.shinano.launcher.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 判定のルール(SPEC-M18 第4節・M21)。指定したもの全部に一致したときだけ効く。
 *
 * @property signature 数字を伏せた形([EditorRules.signature])。「このパターン」のルール
 * @property titleContains ただの文字列(正規表現ではない)。`#` は数字に一致する
 */
@Serializable
data class EditorRule(
    val id: String,
    val packageName: String,
    val lane: Lane,
    val channel: String? = null,
    val sender: String? = null,
    val signature: String? = null,
    val titleContains: String? = null,
    val textContains: String? = null,
    val templateId: String? = null,
    val priority: Int = 100,
    val reason: String = "",
) {
    /** 具体的なルールほど大きい。本人のルールどうしは、これが大きいものを使う。 */
    val specificity: Int get() = (if (signature != null) 4 else 0) + (if (sender != null) 4 else 0) + (if (channel != null) 2 else 0)

    fun matches(f: NotifFacts, ch: String?): Boolean =
        packageName == f.packageName &&
            (channel == null || channel == ch) &&
            (sender == null || (f.isConversation && sender == f.title)) &&
            (signature == null || signature == EditorRules.signature(f.title, f.text)) &&
            contains(f.title, titleContains) &&
            contains(f.text, textContains)

    private fun contains(value: String?, part: String?): Boolean =
        part == null || EditorRules.mask(value.orEmpty()).contains(EditorRules.mask(part), ignoreCase = true)
}

/** ペルソナ。[line] はテンプレートがないときに添える一言(`{app}` はアプリ名)。 */
@Serializable
data class PersonaSettings(
    val name: String = "Shinano",
    val callsUser: String = "",
    val line: String = "{app}からのお知らせよ。",
    val showOriginal: Boolean = true,
)

/** 通知の編集長の設定(SPEC-M18)。時刻は 0 時からの分。 */
@Serializable
data class EditorConfig(
    val rules: List<EditorRule> = emptyList(),
    val persona: PersonaSettings = PersonaSettings(),
    /** おやすみ時間。その間は、キャラクター通知の音とポップアップを出さない。 */
    @SerialName("quietOn") val sleepOn: Boolean = false,
    /** 初期値がオンだった頃の保存値([migrated])。 */
    @SerialName("sleepOn") val oldSleepOn: Boolean? = null,
    val sleepStart: Int = DEFAULT_SLEEP_START,
    val sleepEnd: Int = DEFAULT_SLEEP_END,
    val digestTimes: List<Int> = listOf(4 * 60 + 30, 12 * 60, 19 * 60 + 30),
    /** 承認して使っている方針・その前の方針・承認待ちの方針(第9節)。 */
    val policy: Policy? = null,
    val previousPolicy: Policy? = null,
    val pendingPolicy: Policy? = null,
    /** 断った方針の版 → 理由の符号。 */
    val declined: Map<Int, String> = emptyMap(),
    val showCard: Boolean = false,
    /** カードの表情と一言を、時間帯・充電・サイレント モードに合わせて変える(SPEC-M27)。 */
    val cardMood: Boolean = true,
    /** ペルソナカードを押したときに開くアプリ。 */
    val assistantPackage: String? = null,
) {
    val policyRules: List<EditorRule> get() = policy?.content?.rules.orEmpty().map { it.toRule() }

    /** 言い換えに使う言い回し。ルールの指定 → 同じ通知に合う方針のテンプレート → id が `default` のもの → なし(一言を添えるだけ)。 */
    fun variantsFor(rule: EditorRule?, facts: NotifFacts, channel: String?): List<String> {
        val templates = policy?.content?.templates.orEmpty()
        val id = rule?.templateId
            ?: policyRules.filter { it.templateId != null && it.matches(facts, channel) }.maxByOrNull { it.priority }?.templateId
            ?: DEFAULT_TEMPLATE
        return templates.firstOrNull { it.id == id }?.variants.orEmpty()
    }

    /** 初期値がオンだった頃の設定を直す。時刻を変えてあれば本人が使っているので、オンのまま残す。 */
    fun migrated(): EditorConfig {
        val old = oldSleepOn ?: return this
        return copy(sleepOn = old && (sleepStart != DEFAULT_SLEEP_START || sleepEnd != DEFAULT_SLEEP_END), oldSleepOn = null)
    }

    /** ルールを足す。範囲が同じルールは置き換える。 */
    fun withRule(rule: EditorRule): EditorConfig = copy(
        rules = rules.filterNot {
            it.packageName == rule.packageName && it.channel == rule.channel && it.sender == rule.sender && it.signature == rule.signature
        } + rule,
    )

    fun approve(): EditorConfig {
        val next = pendingPolicy ?: return this
        val p = next.content.persona
        return copy(
            policy = next,
            previousPolicy = policy,
            pendingPolicy = null,
            persona = if (p == null) persona else persona.copy(name = p.name, callsUser = p.callsUser),
        )
    }

    fun decline(): EditorConfig {
        val v = pendingPolicy?.version ?: return this
        return copy(pendingPolicy = null).withDeclined(v, PolicyCheck.DECLINED)
    }

    /** 直前の方針へ戻す。戻した版は、もう一度は提案しない。 */
    fun rollback(): EditorConfig {
        val current = policy ?: return this
        return copy(policy = previousPolicy, previousPolicy = null).withDeclined(current.version, PolicyCheck.DECLINED)
    }

    fun withDeclined(version: Int, code: String): EditorConfig =
        copy(declined = (declined + (version to code)).toSortedMap().entries.toList().takeLast(20).associate { it.key to it.value })

    companion object {
        const val DEFAULT_TEMPLATE = "default"
        private const val DEFAULT_SLEEP_START = 20 * 60
        private const val DEFAULT_SLEEP_END = 4 * 60
    }
}

/** 保存形式。壊れていたら既定値として読む。 */
object EditorConfigCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    fun encode(c: EditorConfig): String = json.encodeToString(EditorConfig.serializer(), c)

    fun decode(text: String?): EditorConfig =
        if (text.isNullOrBlank()) EditorConfig() else runCatching { json.decodeFromString(EditorConfig.serializer(), text).migrated() }.getOrDefault(EditorConfig())
}
