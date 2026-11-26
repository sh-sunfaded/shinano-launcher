package dev.shinano.launcher.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.shinano.launcher.domain.MediaRules
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.service.LauncherNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** プレイヤーに出す 1 つのセッション(MD1)。[controller] で 3 つのボタン(前へ・再生/一時停止・次へ)を操作する。 */
class MediaState(
    val title: String?,
    val artist: String?,
    val art: Bitmap?,
    val playing: Boolean,
    val controller: MediaController,
)

/**
 * メディアプレイヤー用のセッションの監視(SPEC-v0.2 MD1、根拠 F-04)。`MediaSessionManager.getActiveSessions` は、通知アクセスの許可を
 * 持つリスナーを渡す(権限の追加なし)。設定 `Media Player` が ON で、通知アクセスが許可されている間だけ監視する。
 * 出す条件: 再生中、または一時停止から 5 分以内([MediaRules])。
 */
class MediaMonitor(
    context: Context,
    private val scope: CoroutineScope,
    settings: StateFlow<Settings>,
    listenerEnabled: StateFlow<Boolean>,
) {
    private class Tracked(
        val controller: MediaController,
        var callback: MediaController.Callback? = null,
        var phase: MediaRules.Phase = MediaRules.Phase.OTHER,
        var pausedSince: Long? = null,
        var changedAt: Long = 0L,
    )

    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val component = ComponentName(context, LauncherNotificationListener::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val tracked = LinkedHashMap<MediaSession.Token, Tracked>()
    private var listening = false
    private var expiry: Runnable? = null

    private val _state = MutableStateFlow<MediaState?>(null)
    val state: StateFlow<MediaState?> = _state

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers -> main.post { onSessions(controllers.orEmpty()) } }

    init {
        scope.launch {
            combine(settings.map { it.mediaPlayer }.distinctUntilChanged(), listenerEnabled) { on, granted -> on && granted }
                .distinctUntilChanged()
                .collect { active -> main.post { if (active) start() else stop() } }
        }
    }

    private fun start() {
        if (listening) return
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            listening = true
            onSessions(manager.getActiveSessions(component))
        } catch (e: SecurityException) {
            // 通知アクセスが(まだ)許可されていない。許可されたら listenerEnabled の変化でもう一度ここに来る。
            Log.w(TAG, "media sessions not available", e)
            listening = false
        }
    }

    private fun stop() {
        if (listening) runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
        listening = false
        tracked.values.forEach { t -> t.callback?.let { runCatching { t.controller.unregisterCallback(it) } } }
        tracked.clear()
        expiry?.let(main::removeCallbacks)
        _state.value = null
    }

    /** セッションの一覧が変わった: 消えたものを外し、増えたものに、変化を受ける `Callback` を付ける。 */
    private fun onSessions(controllers: List<MediaController>) {
        val now = System.currentTimeMillis()
        val tokens = controllers.map { it.sessionToken }.toSet()
        tracked.keys.filter { it !in tokens }.forEach { token ->
            tracked.remove(token)?.let { t -> t.callback?.let { runCatching { t.controller.unregisterCallback(it) } } }
        }
        for (c in controllers) {
            if (c.sessionToken in tracked) continue
            val t = Tracked(c)
            applyPlayback(t, c.playbackState, now)
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    applyPlayback(t, state, System.currentTimeMillis())
                    publish()
                }

                override fun onMetadataChanged(metadata: MediaMetadata?) = publish()

                override fun onSessionDestroyed() {
                    tracked.remove(c.sessionToken)
                    publish()
                }
            }
            t.callback = cb
            c.registerCallback(cb, main)
            tracked[c.sessionToken] = t
        }
        publish()
    }

    private fun applyPlayback(t: Tracked, state: PlaybackState?, now: Long) {
        val phase = MediaRules.phaseOf(state?.state ?: PlaybackState.STATE_NONE)
        if (phase != t.phase) {
            t.changedAt = now
            // 一時停止になった時刻を覚える(5 分の起点)。再生中・それ以外に変わったら消す。
            t.pausedSince = if (phase == MediaRules.Phase.PAUSED) now else null
        }
        t.phase = phase
    }

    private fun publish() {
        val now = System.currentTimeMillis()
        val byKey = tracked.entries.associate { (token, t) -> token.toString() to t }
        val picked = MediaRules.pick(byKey.map { (k, t) -> MediaRules.Candidate(k, t.phase, t.pausedSince, t.changedAt) }, now)
        val t = picked?.let { byKey[it.key] }
        _state.value = t?.let { build(it) }
        // 一時停止の表示は、5 分たったら引っ込める(イベントが来ないので、時刻を決めて、もう一度判断する)。
        expiry?.let(main::removeCallbacks)
        val pausedSince = if (picked?.phase == MediaRules.Phase.PAUSED) picked.pausedSince else null
        if (pausedSince != null) {
            val r = Runnable { publish() }
            expiry = r
            main.postDelayed(r, (pausedSince + MediaRules.PAUSE_GRACE_MS - now).coerceAtLeast(1L))
        }
    }

    private fun build(t: Tracked): MediaState {
        val m = t.controller.metadata
        val art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        return MediaState(
            title = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            // 大きい画像のまま持たない(プレイヤーの画像は 88 dp。余裕をみて 256 px 角に縮める)。
            art = art?.let { runCatching { Bitmap.createScaledBitmap(it, ART_PX, ART_PX, true) }.getOrNull() },
            playing = t.phase == MediaRules.Phase.PLAYING,
            controller = t.controller,
        )
    }

    private companion object {
        const val TAG = "MediaMonitor"
        const val ART_PX = 256
    }
}
