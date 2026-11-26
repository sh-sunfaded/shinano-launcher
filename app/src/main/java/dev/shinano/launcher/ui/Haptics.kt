package dev.shinano.launcher.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import dev.shinano.launcher.domain.IconShape

/**
 * 設定 `Allow Haptic Feedback`(SPEC-v0.2 ST4)。OFF のとき、Shinano 自身の振動(長押しの確定・索引の文字の切り替わり)を出さない。
 * ON のときは、システムの設定に従う(`Follow system`)。
 */
val LocalHapticsEnabled = compositionLocalOf { true }

/** 何もしない振動(`LocalHapticFeedback` を差し替えて、長押しの確定の振動を止める)。 */
object NoHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

/** 設定 `アイコン形状`(ST3)。[AppIcon] が読む。 */
val LocalIconShape = compositionLocalOf { IconShape.DEFAULT }
