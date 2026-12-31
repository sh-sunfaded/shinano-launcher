package dev.shinano.launcher.data

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import dev.shinano.launcher.domain.EditorConfig
import dev.shinano.launcher.domain.Expression
import dev.shinano.launcher.domain.LinePack
import dev.shinano.launcher.domain.LinePacks
import dev.shinano.launcher.domain.Mood
import dev.shinano.launcher.domain.MoodState
import dev.shinano.launcher.domain.PackLine
import dev.shinano.launcher.domain.PackSlot
import dev.shinano.launcher.domain.PersonaText
import dev.shinano.launcher.domain.SafeMode
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import kotlin.random.Random

/**
 * ホームのキャラクターの表情と一言を、時間帯・充電・サイレント モードに合わせて選ぶ(SPEC-M27)。端末の中だけで動き、通信しない。
 *
 * ほかの機能を巻き込まないように分けてある: 専用のスコープ(1 スレッド分)で動き、外へ出すのは [shown] だけ。
 * 失敗したら [shown] を null に戻す(カードは、これまでの画像と一言になる)。起動直後の異常終了が続いたら、自分を止める([SafeMode])。
 */
class MiniPersona(private val context: Context, private val configs: EditorConfigRepository, private val images: ExpressionImages) {
    data class Shown(val text: String, val expression: Expression)

    private val prefs = context.getSharedPreferences("persona_mood", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(1) + CoroutineExceptionHandler { _, e ->
            _shown.value = null
            Log.w(TAG, "stopped: ${e.javaClass.simpleName}")
        },
    )
    private val _shown = MutableStateFlow<Shown?>(null)

    /** 動いていないときは null。 */
    val shown: StateFlow<Shown?> = _shown

    private val _stopped = MutableStateFlow(false)

    /** 起動直後の異常終了が続いて、自動で止めた。 */
    val stopped: StateFlow<Boolean> = _stopped

    /** 選び直すきっかけ。 */
    private val wake = MutableStateFlow(0)

    /** 充電を始めた時刻(`elapsedRealtime`)。動いている間に始めたときだけ分かる。 */
    @Volatile
    private var pluggedAt: Long? = null

    @Volatile
    private var runningSince: Long? = null
    private var job: Job? = null

    /** ホームの最初の描画が済んでから呼ぶ。2 回目からは何もしない。 */
    @Synchronized
    fun start() {
        if (job != null) return
        watchCrashes()
        job = scope.launch {
            _stopped.value = SafeMode.isStopped(prefs.getInt(FAILURES, 0))
            configs.read()
            combine(configs.config, _stopped) { c, stopped -> c.showCard && c.cardMood && !stopped }.distinctUntilChanged().collectLatest { on ->
                if (on) run() else _shown.value = null
            }
        }
    }

    /** 自動で止めたあと、本人がもう一度オンにした。 */
    fun resume() {
        prefs.edit { remove(FAILURES) }
        _stopped.value = false
    }

    /** ホームに戻ったとき(端末が眠っている間は、[delay] が進まないため)。 */
    fun refresh() = wake.update { it + 1 }

    private suspend fun run() {
        runningSince = SystemClock.elapsedRealtime()
        // 無事に動き続けたら、連続回数を 0 に戻す。
        val settled = scope.launch {
            delay(SafeMode.WINDOW_MS)
            prefs.edit { remove(FAILURES) }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_POWER_CONNECTED -> pluggedAt = SystemClock.elapsedRealtime()
                    Intent.ACTION_POWER_DISCONNECTED -> pluggedAt = null
                }
                refresh()
            }
        }
        val filter = IntentFilter(Intent.ACTION_POWER_CONNECTED).apply {
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val pack = checkNotNull(readPack()) { "bad pack" }
            images.load()
            combine(configs.config, wake) { c, _ -> c }.collectLatest { config ->
                while (true) delay(choose(pack, config))
            }
        } finally {
            context.unregisterReceiver(receiver)
            settled.cancel()
            pluggedAt = null
            runningSince = null
        }
    }

    /** 今の台詞を選ぶ。@return 次に選び直すまでの時間 */
    private fun choose(pack: LinePack, config: EditorConfig): Long {
        val time = ZonedDateTime.now()
        val now = System.currentTimeMillis()
        val minute = time.hour * 60 + time.minute
        val pluggedAgo = pluggedAt?.let { SystemClock.elapsedRealtime() - it }
        val slot = Mood.slot(minute, config.sleepStart, config.sleepEnd, inFocus(), pluggedAgo)
        // 適用中の提案にあいさつがあれば、その時間の台詞に混ぜる。
        val greetings = if (slot == PackSlot.CHARGING || slot == PackSlot.FOCUS) emptyList()
        else PersonaText.greetingsAt(config.policy?.content?.persona?.greetings.orEmpty(), time.hour).map { PackLine(it.text) }
        val before = MoodState.decode(prefs.getString(STATE, null))
        val state = before.next(slot, (pack.lines(slot) + greetings).distinctBy { it.text }, now, Random.nextDouble())
        if (state != before) prefs.edit { putString(STATE, MoodState.encode(state)) }
        _shown.value = state.line?.let { Shown(it.text, Expression.fromKey(it.expression) ?: Expression.NORMAL) }

        val nextBand = Mood.minutesToNextBand(minute, config.sleepStart, config.sleepEnd) * 60_000L - time.second * 1000L
        val nextLine = state.shownAt + Mood.KEEP_MS - now
        val chargingEnds = pluggedAgo?.let { Mood.CHARGING_MS - it }?.takeIf { it > 0 }
        return listOfNotNull(nextBand, nextLine, chargingEnds).min().coerceAtLeast(1_000)
    }

    /** 端末のサイレント モード。読むのに権限は要らない。 */
    private fun inFocus(): Boolean = when (context.getSystemService(NotificationManager::class.java).currentInterruptionFilter) {
        NotificationManager.INTERRUPTION_FILTER_PRIORITY, NotificationManager.INTERRUPTION_FILTER_ALARMS, NotificationManager.INTERRUPTION_FILTER_NONE -> true
        else -> false
    }

    private fun readPack(): LinePack? = context.assets.open(PACK).use { it.readBytes() }.decodeToString().let(LinePacks::parse)

    /** 動き始めてすぐの異常終了を数える。端末の処理(終了と記録)は、元のまま続ける。 */
    private fun watchCrashes() {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                runningSince?.let { since ->
                    val failures = SafeMode.afterCrash(prefs.getInt(FAILURES, 0), SystemClock.elapsedRealtime() - since)
                    prefs.edit(commit = true) { putInt(FAILURES, failures) }
                }
            }
            next?.uncaughtException(thread, e)
        }
    }

    private companion object {
        const val TAG = "MiniPersona"
        const val PACK = "persona_lines.json"
        const val STATE = "state"
        const val FAILURES = "failures"
    }
}
