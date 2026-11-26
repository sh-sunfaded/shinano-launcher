package dev.shinano.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.shinano.launcher.domain.ClockFormat
import dev.shinano.launcher.ui.theme.LocalHomeTone
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * ホームの先頭要素の時計ブロック(SPEC-v0.2 HM1・HM3)。高さ 260 dp、中身は下寄せ。
 * リストの先頭要素なので、スクロールで一緒に流れる。ステータスバーの下端からの開始は、呼び出し側の contentPadding で行う。
 *
 * - 時計は約 48 sp(高さ 47.2 dp)、列の左端に置く。日付は約 16 sp(高さ 22.8 dp)で、時計の下 5.6 dp、列の左から 8 dp。
 * - 日付と時刻はロケール・システムの 12/24 時間設定に従う。1 分ごと、分の境目に合わせて更新する(画面が見えている間だけ)。
 * - 時計・日付のタップで `AlarmClock.ACTION_SHOW_ALARMS` を投げる。開けなければ何もしない。
 * - 設定 `Show Battery Percentage`(既定 OFF)が ON のとき、日付の右隣にバッテリー残量(`87%`)を出す(HM3)。
 */
@Composable
fun ClockBlock(modifier: Modifier = Modifier, showBattery: Boolean = false) {
    val context = LocalContext.current
    val tone = LocalHomeTone.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val zone = ZoneId.systemDefault()
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(ClockFormat.millisUntilNextMinute(now, zone))
            }
        }
    }

    // ロケールの変更(設定アプリでの切り替え)に追従する。12/24 時間の設定は、1 分ごとの更新で追従する。
    val locale = LocalConfiguration.current.locales[0]
    val datePattern = remember(locale) { DateFormat.getBestDateTimePattern(locale, ClockFormat.DATE_SKELETON) }
    val is24Hour = DateFormat.is24HourFormat(context)

    val openClock: () -> Unit = {
        try {
            context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.w("ClockBlock", "no activity for ACTION_SHOW_ALARMS", e)
        }
    }
    // バッテリー残量(HM3)。ON のときだけ、残量の変化(`ACTION_BATTERY_CHANGED`)を受ける。
    val battery = if (showBattery) batteryPercent() else null

    // 押下の見た目は付けない(Niagara の時計・日付にも押下表示は見えなかった)。
    val noIndication = remember { MutableInteractionSource() }

    Column(
        modifier
            .fillMaxWidth()
            .height(HomeMetrics.ClockBlockHeight)
            .padding(bottom = HomeMetrics.ClockBlockBottomGap),
        verticalArrangement = Arrangement.Bottom,
    ) {
        // 時計の箱は高さ 47.2 dp(A-01: 216.4〜263.6 dp)。フォントの自然な行の高さは約 61.6 dp あるので、箱の縦中央に
        // はめ込む(はみ出しを許す)。実機の画素で、字面が Niagara の 222.8〜257.2 dp に合うことを確かめた(M6 の N8)。
        Box(
            Modifier
                .height(HomeMetrics.ClockHeight)
                .padding(start = HomeMetrics.ClockGlyphInset)
                .clickable(interactionSource = noIndication, indication = null, onClick = openClock),
        ) {
            BasicText(
                text = ClockFormat.time(now, zone, is24Hour, locale),
                style = TextStyle(color = tone.text, fontSize = 48.sp, shadow = tone.shadow),
                maxLines = 1,
                modifier = Modifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true),
            )
        }
        Spacer(Modifier.height(HomeMetrics.ClockDateGap))
        val dateStyle = TextStyle(
            color = tone.text,
            fontSize = 16.sp,
            lineHeight = 22.8.sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            shadow = tone.shadow,
        )
        Row {
            BasicText(
                text = ClockFormat.date(now, zone, datePattern, locale),
                style = dateStyle,
                maxLines = 1,
                modifier = Modifier
                    .padding(start = HomeMetrics.DateStart)
                    .clickable(interactionSource = noIndication, indication = null, onClick = openClock),
            )
            if (battery != null) {
                Spacer(Modifier.width(12.dp))
                BasicText(text = "$battery%", style = dateStyle, maxLines = 1)
            }
        }
    }
}

/** 電池の残量(%)。`ACTION_BATTERY_CHANGED` は sticky なので、最初の値をすぐ読み、以降は変化を受ける。 */
@Composable
private fun batteryPercent(): Int? {
    val context = LocalContext.current
    var percent by remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    androidx.compose.runtime.DisposableEffect(context) {
        fun read(intent: Intent?) {
            val level = intent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) percent = (level * 100f / scale).toInt()
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: Intent) = read(i)
        }
        read(androidx.core.content.ContextCompat.registerReceiver(context, receiver, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED), androidx.core.content.ContextCompat.RECEIVER_EXPORTED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return percent
}
