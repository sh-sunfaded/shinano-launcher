package dev.shinano.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp

/** 設定画面(別パッケージ)から使うためのアイコン。形の設定には従う([AppIcon])。 */
@Composable
fun SettingsAppIcon(packageName: String, size: Dp) = AppIcon(packageName, size)
