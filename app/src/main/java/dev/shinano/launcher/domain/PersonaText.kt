package dev.shinano.launcher.domain

import java.time.LocalDate

/**
 * 言い換えの結果。
 *
 * @property original 併記する原文。併記しない・[text] がすでに原文を含むときは null
 * @property message 「一言」と元の件名・本文に分けられるときの中身。文の途中に差し込んだものは分けられない(null)
 */
data class Rendered(val text: String, val original: String?, val message: Message? = null) {
    /** 空のものは出さない。[body] は、[title] と同じなら空。 */
    data class Message(val line: String, val title: String, val body: String)

    /** ホームの行とカードに出す文。分けられるときは、一言・件名・本文を 1 行ずつ。 */
    val lines: String get() = message?.run { join("\n", line, title, body) } ?: text

    /** 折りたたんだ通知の 1 行。中身が見えるように、一言は省く。 */
    val summary: String get() = message?.run { join(": ", title, body).ifEmpty { line } } ?: text

    private fun join(separator: String, vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(separator)
}

/** ペルソナの文を作る(要望書 8.1・8.2)。事実が欠ける・増えるときは、原文に一言を添える形に戻す。 */
object PersonaText {
    const val MAX_LENGTH = 240

    private val number = Regex("[0-9０-９]+([.,:/][0-9０-９]+)*")
    private val url = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val slot = Regex("\\{(app|title|text)\\}")
    /** 一言のあとに、件名・本文だけが続く形。 */
    private val lineThenContent = Regex("([^{}]*(?:\\{app\\}[^{}]*)*)(?:\\{(?:title|text)\\}[\\s「」:/]*)+")
    private val urgent = Regex("まもなく|本日|今日|終了間近|(あと|残り)\\s*[0-9０-９]+\\s*(分|時間)|ends (soon|today)", RegexOption.IGNORE_CASE)

    /** @param variants テンプレートの言い回し(空なら、一言を添えるだけ)。[seed] で 1 つを選ぶ */
    fun render(title: String?, text: String?, app: String, persona: PersonaSettings, variants: List<String>, seed: Int): Rendered {
        val t = title.orEmpty().trim()
        val b = text.orEmpty().trim()
        val original = listOf(t, b).filter { it.isNotEmpty() }.joinToString(" / ")
        val variant = variants.takeIf { it.isNotEmpty() }?.let { it[Math.floorMod(seed, it.size)] }
        if (variant != null) {
            val out = fill(variant, app, t, b)
            val titleKept = persona.showOriginal || t.isEmpty() || t in out
            if (out.length <= MAX_LENGTH && titleKept && keepsFacts("$t\n$b", app, out)) {
                val line = lineThenContent.matchEntire(variant)?.groupValues?.get(1)
                return if (line != null) split(out, fill(line.trimEnd(' ', '　', '\n', '「', ':', '/'), app, "", ""), t, b) else Rendered(out, original.takeIf { persona.showOriginal })
            }
        }
        val line = fill(persona.line, app, "", "").trim()
        return split(listOf(line, listOf(t, b).filter { it.isNotEmpty() }.joinToString(": ")).filter { it.isNotEmpty() }.joinToString(" "), line, t, b)
    }

    private fun split(text: String, line: String, title: String, body: String) =
        Rendered(text, null, Rendered.Message(line.trim(), title, body.takeIf { it != title }.orEmpty()))

    /** 1 回だけ置き換える(通知の文に `{text}` と書かれていても、もう一度は置き換えない)。 */
    private fun fill(template: String, app: String, title: String, text: String): String =
        slot.replace(template) {
            when (it.groupValues[1]) {
                "app" -> app
                "title" -> title
                else -> text
            }
        }

    /** 数値・日時・金額・URL が、欠けも増えもしていないか。アプリ名の中の数字は許す。 */
    fun keepsFacts(source: String, app: String, output: String): Boolean {
        fun facts(s: String) = (number.findAll(s) + url.findAll(s)).map { it.value }.toSet()
        val from = facts(source)
        val to = facts(output)
        return to.containsAll(from) && (from + facts(app)).containsAll(to)
    }

    fun isUrgent(title: String?, text: String?): Boolean = urgent.containsMatchIn("${title.orEmpty()}\n${text.orEmpty()}")

    /** ダイジェスト通知の本文。1 行目が見出し、以降はアプリごとに件数と最新の件名。[items] は新しい順。 */
    fun digest(items: List<NotifRecord>, persona: PersonaSettings, label: (String) -> String): List<String> {
        val head = (if (persona.callsUser.isBlank()) "" else "${persona.callsUser}、") + "通知を ${items.size} 件まとめておいたわ。"
        return listOf(head) + items.groupBy { it.packageName }.entries.sortedByDescending { it.value.size }.map { (pkg, list) ->
            "・${label(pkg)}(${list.size}): ${list.first().title ?: list.first().text ?: list.first().sender.orEmpty()}"
        }
    }

    fun greetingsAt(greetings: List<PolicyGreeting>, hour: Int): List<PolicyGreeting> {
        val now = when (hour) {
            in 4..9 -> "morning"
            in 10..17 -> "daytime"
            else -> "night"
        }
        return greetings.filter { it.time == now }
    }

    /** ペルソナカードの一言。同じ日の同じ時間帯は同じものを出す。 */
    fun greeting(greetings: List<PolicyGreeting>, hour: Int, date: LocalDate): String? {
        val list = greetingsAt(greetings, hour)
        return if (list.isEmpty()) null else list[Math.floorMod(date.toEpochDay(), list.size.toLong()).toInt()].text
    }
}
