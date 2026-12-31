package dev.shinano.launcher.domain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class EditorActionsTest {
    private fun facts(title: String? = "スタミナ", text: String? = "120 回復", pkg: String = "com.example.game") =
        NotifFacts(pkg, title, text, listOfNotNull(title, text))

    private fun rule(id: String, lane: Lane, channel: String? = null, sender: String? = null, signature: String? = null) =
        EditorRule(id, "com.example.game", lane, channel, sender, signature)

    // ---- ルール ----

    @Test fun userRule_appliesWithItsReason_andTheMostSpecificWins() {
        val rules = listOf(rule("ch", Lane.DIGEST, channel = "c"), rule("sig", Lane.DROP_LOG, signature = "スタミナ\n# 回復"), rule("app", Lane.REPLACE))
        assertEquals("sig", EditorRules.judge(facts(), channel = "c", userRules = rules).rule?.id)
        assertEquals("ch", EditorRules.judge(facts(text = "別の文"), channel = "c", userRules = rules).rule?.id)
        val v = EditorRules.judge(facts(text = "別の文"), channel = "x", userRules = rules)
        assertEquals(Lane.REPLACE to Reason.RULE, v.lane to v.reason)
        assertEquals(Reason.DEFAULT, EditorRules.judge(facts("a", "b", "com.other"), userRules = rules).reason)
    }

    @Test fun hardRules_beatEveryRule() {
        val rules = listOf(rule("app", Lane.DROP_LOG))
        assertEquals(Lane.PASS, EditorRules.judge(facts(text = "認証コード 123456"), userRules = rules, policyRules = rules).lane)
        listOf("call", "alarm", "reminder", "event").forEach {
            assertEquals(Lane.PASS, EditorRules.judge(facts().copy(category = it), userRules = rules, policyRules = rules).lane)
        }
    }

    @Test fun conversations_passUnlessTheUserMadeARule() {
        val f = facts("Alice", "hi").copy(isConversation = true)
        assertEquals(Reason.CONVERSATION, EditorRules.judge(f, policyRules = listOf(rule("p", Lane.DROP_LOG))).reason)
        assertEquals(Lane.DIGEST, EditorRules.judge(f, userRules = listOf(rule("u", Lane.DIGEST, sender = "Alice"))).lane)
        assertEquals(Lane.PASS, EditorRules.judge(f, userRules = listOf(rule("u", Lane.DIGEST, sender = "Bob"))).lane)
        // 消す会話だけ本文を残す。素通しなら残さない。
        val digest = Records.create(f, Verdict(Lane.DIGEST, Reason.RULE), "k", null, 0)
        assertEquals("hi" to "Alice", digest.text to digest.sender)
        assertNull(Records.create(f, Verdict(Lane.PASS, Reason.RULE), "k", null, 0).text)
    }

    @Test fun policyRules_usePriority_andLoseToUserRules() {
        val low = rule("low", Lane.DIGEST).copy(priority = 1)
        val high = rule("high", Lane.DROP_LOG).copy(priority = 9, titleContains = "スタミナ", textContains = "# 回復")
        assertEquals("high", EditorRules.judge(facts(), policyRules = listOf(low, high)).rule?.id)
        assertEquals("low", EditorRules.judge(facts(text = "満タン"), policyRules = listOf(low, high)).rule?.id)
        assertEquals("mine", EditorRules.judge(facts(), userRules = listOf(rule("mine", Lane.PASS)), policyRules = listOf(high)).rule?.id)
    }

    @Test fun modes_executeOnlyTheirLanes() {
        assertEquals(emptyList<Lane>(), Lane.entries.filter(NotifMode.OFF::executes))
        assertEquals(emptyList<Lane>(), Lane.entries.filter(NotifMode.WATCH::executes))
        assertEquals(listOf(Lane.REPLACE), Lane.entries.filter(NotifMode.REWRITE::executes))
        assertEquals(listOf(Lane.REPLACE, Lane.DIGEST, Lane.DROP_LOG), Lane.entries.filter(NotifMode.FULL::executes))
    }

    @Test fun withRule_replacesTheSameScope() {
        val c = EditorConfig().withRule(rule("a", Lane.PASS)).withRule(rule("b", Lane.DIGEST, channel = "c")).withRule(rule("d", Lane.REPLACE))
        assertEquals(listOf("b", "d"), c.rules.map { it.id })
        assertEquals(c, EditorConfigCodec.decode(EditorConfigCodec.encode(c)))
        assertEquals(EditorConfig(), EditorConfigCodec.decode("{broken"))
    }

    @Test fun suggestions_skipWhatARuleAlreadyCovers() {
        fun r(id: Long, sig: String) = Records.create(facts(sig, ""), Verdict(Lane.PASS, Reason.PROMOTION, Lane.DIGEST), "k$id", "c", 0).copy(id = id)
        val records = listOf(r(3, "x"), r(2, "y"), r(1, "x"))
        assertEquals(listOf(2, 1), RuleSuggestion.from(records, emptyList()).map { it.count })
        assertEquals(1, RuleSuggestion.from(records, listOf(rule("s", Lane.PASS, signature = "x"))).size)
        assertTrue(RuleSuggestion.from(records, listOf(rule("s", Lane.PASS))).isEmpty())
    }

    @Test fun historyFilter_searchesAndFilters() {
        val r = Records.create(facts(), Verdict(Lane.DIGEST, Reason.RULE), "k", null, 0)
        assertTrue(HistoryFilter("回復").accepts(r, "Game"))
        assertTrue(HistoryFilter("game", Lane.DIGEST).accepts(r, "Game"))
        assertFalse(HistoryFilter(lane = Lane.PASS).accepts(r, "Game"))
        assertFalse(HistoryFilter(wrongOnly = true).accepts(r, "Game"))
    }

    // ---- 言い換え ----

    private val persona = PersonaSettings(line = "{app}からよ。")

    @Test fun template_keepsFacts_andShowsTheOriginal() {
        val r = PersonaText.render("スタミナ", "120 回復", "Game", persona, listOf("{app}よ。{text}ですって。"), 0)
        assertEquals("Gameよ。120 回復ですって。", r.text)
        assertEquals("スタミナ / 120 回復", r.original)
        assertEquals(r.text, r.summary)
        assertNull(r.message)
    }

    /** 件名と本文をそのまま並べる文は、一言と中身に分ける。同じ内容を「元の通知」で繰り返さない。 */
    @Test fun lineFollowedByTheContent_isSplit_withoutRepeatingTheOriginal() {
        listOf("{app}よ。{title} {text}", "{app}よ。「{text}」", "{app}よ。\n{title}: {text}").forEach {
            val r = PersonaText.render("部屋 #一般", "ya", "Chat", persona, listOf(it), 0)
            assertEquals(it, Rendered.Message("Chatよ。", "部屋 #一般", "ya"), r.message)
            assertNull(r.original)
            assertEquals("Chatよ。\n部屋 #一般\nya", r.lines)
            assertEquals("部屋 #一般: ya", r.summary)
        }
        listOf("{app}よ。{text}ですって。", "{title}よ。{text}").forEach {
            assertNull(it, PersonaText.render("部屋", "ya", "Chat", persona, listOf(it), 0).message)
        }
        // 文がないとき・本文がないとき・件名と本文が同じとき。
        assertEquals("Chatからよ。\n部屋\nya", PersonaText.render("部屋", "ya", "Chat", persona, emptyList(), 0).lines)
        assertEquals("Chatからよ。\n部屋", PersonaText.render("部屋", null, "Chat", persona, emptyList(), 0).lines)
        assertEquals("Chatからよ。\nya", PersonaText.render("ya", "ya", "Chat", persona, emptyList(), 0).lines)
        assertEquals("Chatからよ。", PersonaText.render(null, null, "Chat", persona, emptyList(), 0).summary)
    }

    @Test fun template_thatLosesOrInventsFacts_fallsBackToTheOriginalText() {
        listOf("{app}よ。お知らせがあるわ。", "{text}、あと 5 分よ。", "{text}{text}".repeat(40)).forEach {
            assertEquals("Gameからよ。 スタミナ: 120 回復", PersonaText.render("スタミナ", "120 回復", "Game", persona, listOf(it), 0).text)
        }
        // 原文を併記しないときは、件名を落とすテンプレートも使わない。
        val hidden = PersonaText.render("件名", "120 回復", "Game", persona.copy(showOriginal = false), listOf("{text}よ"), 0)
        assertTrue("件名" in hidden.text)
    }

    @Test fun slotsInsideTheNotification_areNotExpanded() {
        assertEquals("{title}よ", PersonaText.render("T", "{title}", "A", persona, listOf("{text}よ"), 0).text)
    }

    @Test fun digest_groupsByApp() {
        val records = listOf("a" to "t1", "b" to "t2", "a" to "t3").map { (p, title) -> Records.create(facts(title, null, p), Verdict(Lane.DIGEST, Reason.RULE), "k", null, 0) }
        assertEquals(listOf("P、通知を 3 件まとめておいたわ。", "・A(2): t1", "・B(1): t2"), PersonaText.digest(records, persona.copy(callsUser = "P")) { it.uppercase() })
    }

    @Test fun greeting_followsTheHour() {
        val g = listOf(PolicyGreeting("morning", "m"), PolicyGreeting("night", "n"))
        val day = LocalDate.of(2026, 1, 1)
        assertEquals(listOf("m", null, "n", "n"), listOf(4, 12, 20, 2).map { PersonaText.greeting(g, it, day) })
    }

    // ---- 時刻 ----

    @Test fun sleep_crossesMidnight() {
        assertEquals(listOf(true, true, false, false), listOf(20 * 60, 3 * 60 + 59, 4 * 60, 12 * 60).map { DigestSchedule.inSleep(it, 20 * 60, 4 * 60) })
        assertFalse(DigestSchedule.isSleeping(21 * 60, EditorConfig()))
        assertTrue(DigestSchedule.isSleeping(21 * 60, EditorConfig(sleepOn = true)))
    }

    /** 初期値がオンだった頃の保存値は、時刻を変えていなければオフにする。 */
    @Test fun sleep_oldDefaultIsTurnedOff_butChosenTimesStay() {
        fun old(on: Boolean, start: Int, end: Int) = """{"sleepOn":$on,"sleepStart":$start,"sleepEnd":$end}"""
        assertFalse(EditorConfigCodec.decode(old(true, 1200, 240)).sleepOn)
        assertTrue(EditorConfigCodec.decode(old(true, 1320, 420)).sleepOn)
        assertFalse(EditorConfigCodec.decode(old(false, 1320, 420)).sleepOn)
        val backup = BackupCodec.decode("""{"app":"shinano-launcher","version":1,"editor":${old(true, 1200, 240)}}""") as BackupDecoded.Ok
        assertFalse(backup.doc.editor!!.sleepOn)
        // 更新したあとに自分でオンにしたものは、初期値の時刻のままでも残る。
        val chosen = EditorConfigCodec.decode(old(true, 1200, 240)).copy(sleepOn = true)
        assertEquals(chosen, EditorConfigCodec.decode(EditorConfigCodec.encode(chosen)))
    }

    @Test fun digestSlots_nextAndLast() {
        val times = EditorConfig().digestTimes
        val now = ZonedDateTime.of(2026, 1, 1, 19, 30, 0, 0, ZoneId.of("Asia/Tokyo"))
        assertEquals(now.plusHours(9), DigestSchedule.next(now, times))
        assertEquals(now, DigestSchedule.last(now, times))
        assertNull(DigestSchedule.next(now, emptyList()))
    }

    @Test fun times_parse() {
        assertEquals(listOf(270, 720), DigestSchedule.parse("12:00, 4:30"))
        listOf("25:00", "4:30, x", "430").forEach { assertNull(DigestSchedule.parse(it)) }
        assertEquals("04:30", DigestSchedule.format(270))
    }

    // ---- 置き換え・接続先 ----

    @Test fun swap_keepsTheOriginalUnlessTheMirrorIsShown() = runBlocking {
        val log = mutableListOf<String>()
        suspend fun run(post: () -> Boolean, remove: () -> Boolean): Pair<Boolean, List<String>> {
            log.clear()
            val ok = SafeSwap.run({ log += "post"; post() }, { log += "remove"; remove() }, { log += "withdraw" })
            return ok to log.toList()
        }
        assertEquals(true to listOf("post", "remove"), run({ true }, { true }))
        assertEquals(false to listOf("post", "withdraw"), run({ error("render") }, { true }))
        assertEquals(false to listOf("post", "withdraw"), run({ false }, { true }))
        assertEquals(false to listOf("post", "remove", "withdraw"), run({ true }, { false }))
        // 消えたか分からないときは、代わりを残す。
        assertEquals(true to listOf("post", "remove"), run({ true }, { error("binder") }))
    }

    @Test fun mirrors_knowTheirOrigin() {
        assertEquals("com.a", Mirrors.originPackage("own", Mirrors.ID, "0|com.a|7|null|10123", "own"))
        assertNull(Mirrors.originPackage("own", 2, "0|com.a|7|null|10123", "own"))
        assertNull(Mirrors.originPackage("com.b", Mirrors.ID, "0|com.a|7|null|10123", "own"))
    }

    @Test fun serverUrl_isHttpsOnly() {
        assertEquals("https://a.example/x", ServerUrl.normalize(" https://a.example/x/ "))
        assertEquals("https://a.example", ServerUrl.normalize("https://a.example/mcp"))
        assertEquals("https://a.example/x", ServerUrl.normalize("https://a.example/x/mcp/"))
        assertEquals("https://a.example:8443", ServerUrl.normalize("https://a.example:8443"))
        listOf("http://a.example", "https://u:p@a.example", "https://a.example?k=1", "a.example", "https://", "").forEach { assertNull(it, ServerUrl.normalize(it)) }
        assertFalse(ServerUrl.isValidKey("abcdefgh\r\nX: 1"))
        assertTrue(ServerUrl.isValidKey("abcdefgh123"))
    }

    // ---- 方針 ----

    /** Node の `JSON.stringify` と SHA-256 で作った、サーバと同じ形の方針。 */
    private val json = javaClass.getResource("/policy.json")!!.readText().trim()

    private fun code(text: String, applied: Int? = null) = (PolicyCheck.check(text, applied, emptySet()) as PolicyResult.Rejected).code

    private fun rehash(text: String): String {
        val old = Regex("\"content_hash\":\"([0-9a-f]+)\"").find(text)!!.groupValues[1]
        val content = text.substring(text.indexOf("\"content\":") + 10, text.length - 1)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(content.toByteArray()).joinToString("") { "%02x".format(it) }
        return text.replace(old, hash)
    }

    @Test fun policy_fromTheServer_isAccepted() {
        val p = (PolicyCheck.check(json, 2, emptySet()) as PolicyResult.Ok).policy
        assertEquals(3, p.version)
        assertEquals(PolicyResult.Known, PolicyCheck.check(json, 3, emptySet()))
        assertEquals(PolicyResult.Known, PolicyCheck.check(json, 2, setOf(3)))
    }

    @Test fun badPolicies_areRejectedWithACode() {
        assertEquals("OUTDATED", code(json, 4))
        assertEquals("HASH_MISMATCH", code(json.replace("sale", "sail")))
        assertEquals("UNKNOWN_SCHEMA", code(json.replace("\"schema_version\":1", "\"schema_version\":2")))
        assertEquals("HARD_RULE", code(rehash(json.replace("com.example.shop", "com.example.bank"))))
        assertEquals("INVALID", code(rehash(json.replace("DIGEST", "EXPLODE"))))
        assertEquals("INVALID", code(rehash(json.replace("\"reason\":\"sale\"", "\"reason\":\"sale\",\"regex\":\"(a+)+\""))))
        assertEquals("INVALID", code(rehash(json.replace("ですって", "あと 5 分"))))
        assertEquals("INVALID", code(rehash(json.replace("{app}よ", "{secret}よ"))))
        assertEquals("INVALID", code(rehash(json.replace("\"templateId\":\"t1\"", "\"templateId\":\"t2\""))))
        assertEquals("INVALID", code("not json"))
    }

    @Test fun policy_worksOnlyAfterApproval_andCanBeRolledBack() {
        val p = (PolicyCheck.check(json, null, emptySet()) as PolicyResult.Ok).policy
        val pending = EditorConfig(pendingPolicy = p)
        assertTrue(pending.policyRules.isEmpty())
        val used = pending.approve()
        assertEquals(2, used.policyRules.size)
        assertEquals("Producer", used.persona.callsUser)
        assertEquals(p.content.templates[0].variants, used.variantsFor(null, facts("スタミナ 120"), null))
        assertTrue(used.variantsFor(null, facts(), null).isEmpty())
        val back = used.rollback()
        assertNull(back.policy)
        assertEquals(mapOf(3 to "DECLINED"), back.declined)
        assertEquals(PolicyResult.Known, PolicyCheck.check(json, null, back.declined.keys))
        assertEquals(4, PolicyChange.between(PolicyContent(), p.content) { it }.size)
        assertTrue(PolicyChange.between(p.content, p.content) { it }.isEmpty())
    }

    @Test fun backup_leavesPolicyOut() {
        val p = (PolicyCheck.check(json, null, emptySet()) as PolicyResult.Ok).policy
        val current = EditorConfig(policy = p)
        val doc = BackupOps.create(emptyList(), emptySet(), emptyMap(), Settings(), UsageData(), editor = current.withRule(rule("a", Lane.PASS)))
        assertNotNull(doc.editor)
        assertNull(doc.editor!!.policy)
        val merged = BackupOps.mergeEditor(current, doc.editor)
        assertEquals(p to 1, merged.policy to merged.rules.size)
    }

    @Test fun report_hasNoNotificationText_norProtectedApps() {
        val secret = listOf(
            Records.create(facts("秘密の件名", "秘密の本文"), Verdict(Lane.PASS, Reason.PROMOTION, Lane.DIGEST), "k", "秘密の経路", 0),
            Records.create(facts("秘密の相手", "x").copy(isConversation = true), Verdict(Lane.PASS, Reason.CONVERSATION), "k", null, 0),
            Records.create(facts(pkg = "com.example.bank"), Verdict(Lane.PASS, Reason.PROTECTED_APP), "k", null, 0),
        ).map { it.copy(createdAt = 1_000) }
        val text = EditorReport.create(secret, EditorConfig(declined = mapOf(2 to "INVALID")), 1_000).toJson()
        assertFalse("秘密" in text || "bank" in text)
        assertEquals(
            """{"schema_version":1,"generated_at":"1970-01-01T00:00:01Z","period_days":7,"applied_version":null,"rejected":[{"version":2,"code":"INVALID"}],""" +
                """"apps":[{"package":"com.example.game","total":2,"wrong":0,"reasons":{"CONVERSATION":1,"PROMOTION":1},"candidates":{"DIGEST":1}}]}""",
            text,
        )
    }

    @Test
    fun `report leaves out names the server would refuse`() {
        val records = listOf("android", "com.example.game", "jp.co.example_app.v2").map { pkg ->
            Records.create(facts(pkg = pkg), Verdict(Lane.PASS, Reason.DEFAULT), "k", null, 0).copy(createdAt = 1_000)
        }
        assertEquals(listOf("com.example.game", "jp.co.example_app.v2"), EditorReport.create(records, EditorConfig(), 1_000).apps.map { it.packageName })
    }

    @Test
    fun `choosing a lane raises the mode only as far as needed`() {
        NotifMode.entries.forEach { mode ->
            assertEquals(mode, mode.raisedFor(Lane.PASS))
            Lane.entries.filter { it != Lane.PASS }.forEach { lane ->
                val raised = mode.raisedFor(lane)
                assertTrue(raised.executes(lane))
                assertTrue(raised >= mode)
                if (mode.executes(lane)) assertEquals(mode, raised)
            }
        }
        assertEquals(NotifMode.REWRITE, NotifMode.OFF.raisedFor(Lane.REPLACE))
        assertEquals(NotifMode.FULL, NotifMode.REWRITE.raisedFor(Lane.DROP_LOG))
    }
}
