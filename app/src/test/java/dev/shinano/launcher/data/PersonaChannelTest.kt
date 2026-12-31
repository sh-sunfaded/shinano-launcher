package dev.shinano.launcher.data

import android.app.NotificationManager
import dev.shinano.launcher.data.PersonaNotifier.ChannelId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaChannelTest {
    /** LOW 以下だと、ほかの通知が多いときに下に埋もれる。元の通知は消えているので、普通の通知と同じ並びに出す。 */
    @Test fun silentChannel_ranksWithNormalNotifications_butIsMuted() {
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, ChannelId.SILENT.importance)
        assertTrue(ChannelId.SILENT.muted)
        assertEquals(listOf(ChannelId.SILENT), ChannelId.entries.filter { it.muted })
    }

    /** ポップアップは HIGH でしか出ない。おやすみ時間とサイレントモードの間・まとめて通知では出さない。 */
    @Test fun popups_onlyOutsideMutedTimeAndDigest() {
        assertEquals(listOf(ChannelId.URGENT, ChannelId.NORMAL), ChannelId.entries.filter { it.importance == NotificationManager.IMPORTANCE_HIGH })
    }

    /** 作成済みのチャンネルの重要度は上げられないので、同じ ID を使い回すと直らない。 */
    @Test fun retiredChannelIds_areNotReused() {
        assertFalse(ChannelId.entries.any { it.id in PersonaNotifier.OLD_CHANNEL_IDS })
        assertEquals(listOf("persona_silent", "persona_quiet", "persona_normal"), PersonaNotifier.OLD_CHANNEL_IDS)
    }
}
