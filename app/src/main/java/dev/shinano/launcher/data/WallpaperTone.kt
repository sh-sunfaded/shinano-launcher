package dev.shinano.launcher.data

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.util.Log
import dev.shinano.launcher.domain.Settings
import dev.shinano.launcher.domain.TextTone
import dev.shinano.launcher.domain.Tone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 壁紙に応じた文字の色調(SPEC-M16 TX2〜TX4)。`WallpaperManager.getWallpaperColors(FLAG_SYSTEM)`(権限不要)の情報を、設定 `Text color` と合わせて
 * [TextTone.decide](純粋関数)で決める。**壁紙のビットマップは読まない**。
 *
 * 判定の材料: API 29 以上では `HINT_SUPPORTS_DARK_TEXT`。それがない場合(API 27〜28。このアプリの minSdk は 29 なので実際には通らない)は、
 * 主な色の相対輝度。取得できない(ライブ壁紙など)ときは Light(v0.2 と同じ)。
 *
 * [refresh] は、`MainActivity` の `onStart`(1 回)と、壁紙が変わったとき(`OnColorsChangedListener`。[start]〜[stop])に呼ぶ。
 */
class WallpaperTone(context: Context, scope: CoroutineScope, settings: StateFlow<Settings>) {
    private data class Info(val hint: Boolean?, val luminance: Float?)

    private val manager: WallpaperManager? = runCatching { WallpaperManager.getInstance(context) }.getOrNull()
    private val info = MutableStateFlow(Info(null, null))
    private val _tone = MutableStateFlow(Tone.Light)

    /** いまの色調。壁紙・設定が変わるたびに更新される。 */
    val tone: StateFlow<Tone> = _tone

    private val listener = WallpaperManager.OnColorsChangedListener { _, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) refresh()
    }

    init {
        scope.launch {
            combine(settings.map { it.textTone }.distinctUntilChanged(), info) { setting, i -> setting to i }
                .collect { (setting, i) ->
                    val next = TextTone.decide(setting, i.hint, i.luminance, _tone.value)
                    // 確認用(`adb logcat -s WallpaperTone`): 色調と、判定の材料だけ。壁紙の中身は読まない・記録しない。
                    if (next != _tone.value) Log.i(TAG, "tone=$next setting=$setting hint=${i.hint} luminance=${i.luminance}")
                    _tone.value = next
                }
        }
        refresh()
    }

    /** 壁紙の色の情報を読み直して、色調を再判定する。 */
    fun refresh() {
        info.value = read()
    }

    fun start(handler: Handler) {
        runCatching { manager?.addOnColorsChangedListener(listener, handler) }.onFailure { Log.w(TAG, "addOnColorsChangedListener failed", it) }
    }

    fun stop() {
        runCatching { manager?.removeOnColorsChangedListener(listener) }
    }

    private fun read(): Info {
        val colors: WallpaperColors = runCatching { manager?.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
            ?: return Info(null, null)
        if (Build.VERSION.SDK_INT >= 29) {
            return Info((colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0, null)
        }
        val c = colors.primaryColor
        return Info(null, TextTone.relativeLuminance(c.red(), c.green(), c.blue()))
    }

    private companion object {
        const val TAG = "WallpaperTone"
    }
}
