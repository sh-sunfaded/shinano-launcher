package dev.shinano.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import android.util.Log
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.shinano.launcher.domain.ClockFormat
import dev.shinano.launcher.ui.theme.LauncherColors
import kotlinx.coroutines.delay
import java.time.ZoneId

/**
 * Home 最上部に固定する時計(S2)。日付は `M/d`、時刻は 24 時間表記 `HH:mm`。
 * 1 分ごと、分の境目に合わせて更新する(画面が見えている間だけ)。
 * タップで `AlarmClock.ACTION_SHOW_ALARMS` を投げる。開けなければ何もしない。
 */
@Composable
fun ClockBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(ClockFormat.millisUntilNextMinute(now, ZoneId.systemDefault()))
            }
        }
    }

    val zone = ZoneId.systemDefault()
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable {
                try {
                    context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: ActivityNotFoundException) {
                    Log.w("ClockBar", "no activity for ACTION_SHOW_ALARMS", e)
                }
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = ClockFormat.date(now, zone),
            style = TextStyle(color = LauncherColors.SubText, fontSize = 18.sp),
        )
        Spacer(Modifier.weight(1f))
        BasicText(
            text = ClockFormat.time(now, zone),
            style = TextStyle(color = LauncherColors.OnBackground, fontSize = 28.sp),
        )
    }
}
