package dev.shinano.launcher.data

import dev.shinano.launcher.domain.BackupCodec
import dev.shinano.launcher.domain.BackupDecoded
import dev.shinano.launcher.domain.BackupOps

/** 復元の結果。 */
sealed interface RestoreResult {
    data class Restored(val favorites: Int) : RestoreResult
    data object NotBackup : RestoreResult
    data object TooNew : RestoreResult
}

/**
 * バックアップの作成と復元(SPEC-v0.2 BK1)。ファイルの読み書き(SAF)は呼び出し側(設定画面)が行い、ここは文字列だけを扱う。
 * 権限もネットワークも使わない。ウィジェットの ID と中身は含めず、復元でも、今置いてあるウィジェットは残す。
 */
class BackupManager(
    private val favorites: FavoritesRepository,
    private val hidden: HiddenAppsRepository,
    private val popups: PopupConfigRepository,
    private val settings: SettingsRepository,
    private val usage: UsageRepository,
    private val apps: AppRepository,
    private val icons: CustomIconStore,
    private val editor: EditorConfigRepository,
) {
    /** 今の状態から、バックアップの JSON を作る。 */
    fun create(): String = BackupCodec.encode(
        BackupOps.create(
            favorites = favorites.favorites.value.orEmpty(),
            hidden = hidden.hidden.value,
            popups = popups.configs.value,
            settings = settings.settings.value,
            usage = usage.usage.value,
            icons = BackupOps.encodeIcons(icons.export()),
            iconShapes = icons.shapes.value,
            editor = editor.config.value,
        ),
    )

    /** JSON から戻す。この端末に無いアプリの記録は捨てる。読めなかった・新しすぎるときは、何も変えない。 */
    suspend fun restore(text: String?): RestoreResult {
        val doc = when (val d = BackupCodec.decode(text)) {
            is BackupDecoded.Ok -> d.doc
            BackupDecoded.NotBackup -> return RestoreResult.NotBackup
            BackupDecoded.TooNew -> return RestoreResult.TooNew
        }
        val installed = apps.apps.value.mapTo(HashSet()) { it.packageName }
        // 列挙が空(一時的な失敗など)のときは、全件捨ててしまわないよう、絞り込まない。
        val d = if (installed.isEmpty()) doc else BackupOps.filterInstalled(doc, installed)
        favorites.setOrder(d.favorites)
        hidden.update { d.hidden.toSet() }
        popups.updateAll { current -> BackupOps.mergePopups(current, d.popups) }
        settings.update { d.settings }
        usage.replace(d.usage)
        // M17 より前のバックアップ(null)は、今の代わりのアイコンをそのままにする。
        d.icons?.let { icons.replaceAll(BackupOps.decodeIcons(it), BackupOps.decodeShapes(d.iconShapes.orEmpty())) }
        d.editor?.let { backup -> editor.update { BackupOps.mergeEditor(it, backup) } }
        return RestoreResult.Restored(d.favorites.size)
    }
}
