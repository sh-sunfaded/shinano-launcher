package dev.shinano.launcher.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.EditorRule
import dev.shinano.launcher.domain.EditorRules
import dev.shinano.launcher.domain.Lane
import dev.shinano.launcher.domain.NotifRecord
import dev.shinano.launcher.domain.RuleSuggestion
import java.util.UUID

/** ルールの管理(SPEC-M18 M19・M21): 本人のルール、候補の承認、アプリを選んで足す、承認済みの Muse のルール。 */
@Composable
internal fun NotifRulesPage() {
    val context = LocalContext.current
    val editor = AppContainer.notifEditor
    val changes by editor.changes.collectAsStateWithLifecycle()
    val config by AppContainer.editorConfig.config.collectAsStateWithLifecycle()
    val apps by AppContainer.appRepository.apps.collectAsStateWithLifecycle()
    val label = rememberAppLabels()
    var records by remember { mutableStateOf<List<NotifRecord>>(emptyList()) }
    var editing by remember { mutableStateOf<EditorRule?>(null) }
    var approving by remember { mutableStateOf<RuleSuggestion?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(changes) { records = editor.records() }
    val suggestions = remember(records, config.rules) { RuleSuggestion.from(records, config.rules).take(MAX_SUGGESTIONS) }

    fun update(transform: (EditorConfig) -> EditorConfig) = AppContainer.launchInApp { AppContainer.editorConfig.update(transform) }

    Box(Modifier.fillMaxSize()) {
        PageScaffold("Rules") {
            item { SectionTitle("Your rules (${config.rules.size})") }
            if (config.rules.isEmpty()) item { Note("Without a rule, every notification is left alone. Add an app here, or touch and hold an item in History.") }
            items(config.rules.sortedBy { label(it.packageName).lowercase() }, key = { it.id }) { rule ->
                NavRow(label(rule.packageName), "${rule.lane.choice.first} · ${rule.scopeText()}", icon = false) { editing = rule }
            }
            item { NavRow(if (picking) "Close the app list" else "Add an app", null, icon = false) { picking = !picking } }
            if (picking) {
                items(apps.filter { !EditorRules.isProtectedPackage(it.packageName) }.sortedBy { it.label.lowercase() }, key = { "app:${it.packageName}" }) { app ->
                    NavRow(app.label, null, icon = false) { adding = app.packageName }
                }
            }
            if (suggestions.isNotEmpty()) {
                item { SectionTitle("Suggestions (nothing changes until you approve)") }
                items(suggestions, key = { "s:${it.sample.id}" }) { s ->
                    NavRow("${label(s.sample.packageName)}: ${s.lane.label}?", "${s.count}× ${s.sample.title ?: s.sample.text.orEmpty()}", icon = false) { approving = s }
                }
            }
            config.policy?.let { p ->
                item { SectionTitle("From Muse, version ${p.version} (your rules win)") }
                items(p.content.rules, key = { "p:${it.id}" }) { r -> Note("${label(r.packageName)}: ${r.lane.label} — ${r.reason}") }
            }
        }

        editing?.let { rule ->
            EditorSheet(label(rule.packageName), onClose = { editing = null }) {
                Lane.entries.forEach { lane ->
                    SheetCard(lane.choice.first, lane.choice.second, rule.lane == lane) {
                        editing = null
                        update { it.withRule(rule.copy(lane = lane)) }
                    }
                }
                SheetCard("Original notification settings", "Silence its sound here, so only your persona rings", null) { openChannelSettings(context, rule.packageName, rule.channel) }
                SheetCard("Delete this rule", rule.scopeText(), null) {
                    editing = null
                    update { c -> c.copy(rules = c.rules.filterNot { it.id == rule.id }) }
                }
            }
        }
        adding?.let { pkg ->
            EditorSheet(label(pkg), onClose = { adding = null }) {
                Lane.entries.forEach { lane ->
                    SheetCard(lane.choice.first, lane.choice.second, null) {
                        adding = null
                        picking = false
                        update { it.withRule(EditorRule(UUID.randomUUID().toString(), pkg, lane)) }
                    }
                }
            }
        }
        approving?.let { s -> RuleSheet(s.sample, label(s.sample.packageName), s.lane) { approving = null } }
    }
}

private const val MAX_SUGGESTIONS = 20
