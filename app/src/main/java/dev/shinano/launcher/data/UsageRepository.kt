package dev.shinano.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.shinano.launcher.domain.UsageChannel
import dev.shinano.launcher.domain.UsageCodec
import dev.shinano.launcher.domain.UsageData
import dev.shinano.launcher.domain.UsageScore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/**
 * 使用頻度(SPEC-v0.2 6.2)。Shinano から起動した回数だけを、経路別(ホーム/検索)・package 別に数える。権限は使わない。
 * DataStore を唯一の正とする(N3)。スコアの計算は [UsageScore](純粋関数)。
 */
class UsageRepository(context: Context, scope: CoroutineScope) {
    private val store = PreferenceDataStoreFactory.create(scope = scope) {
        context.preferencesDataStoreFile("usage")
    }
    private val key = stringPreferencesKey("usage_json")

    /** 読み込み前は空。 */
    val usage: StateFlow<UsageData> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { UsageCodec.decode(it[key]) }
        .stateIn(scope, SharingStarted.Eagerly, UsageData())

    /** 起動を 1 回数える。読み出し→更新→書き込みは DataStore 内で原子的に行う。 */
    suspend fun record(packageName: String, channel: UsageChannel, now: Long = System.currentTimeMillis()) {
        store.edit { prefs ->
            val data = UsageCodec.decode(prefs[key])
            val map = data.of(channel)
            val updated = data.with(channel, map + (packageName to UsageScore.bump(map[packageName], now)))
            prefs[key] = UsageCodec.encode(if (channel == UsageChannel.SEARCH) updated.copy(lastSearch = packageName) else updated)
        }
    }

    /** バックアップから戻す(BK1): 記録をまるごと置き換える。 */
    suspend fun replace(data: UsageData) {
        store.edit { prefs -> prefs[key] = UsageCodec.encode(data) }
    }

    /** アンインストール済みの package の記録を捨てる(記録が増え続けないように)。 */
    suspend fun prune(installed: Set<String>) {
        store.edit { prefs ->
            val data = UsageCodec.decode(prefs[key])
            val pruned = data.copy(
                home = data.home.filterKeys { it in installed },
                search = data.search.filterKeys { it in installed },
                lastSearch = data.lastSearch?.takeIf { it in installed },
            )
            if (pruned != data) prefs[key] = UsageCodec.encode(pruned)
        }
    }
}
