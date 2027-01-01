package dev.shinano.launcher.minisaki.ui

import android.app.Activity
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import dev.shinano.launcher.AppContainer
import dev.shinano.launcher.minisaki.domain.NfcPhaseRules

/**
 * NFC フェーズ切替の受け口(ENG-16)。
 * 登録済みタグ UID または NDEF(`shinano:phase:<focus|home|sleep|commute|normal>`)を読み取り、
 * ミニ咲季のフェーズを即時切り替えて完了する。
 */
class NfcPhaseActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNfcIntent(intent)
        finish()
    }

    private fun handleNfcIntent(intent: Intent?) {
        if (intent == null) return
        val tag: Tag? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        val uidHex = tag?.id?.joinToString("") { "%02X".format(it) }
        val rawMsgs = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
        }
        val ndefPayloads = rawMsgs.orEmpty().filterIsInstance<NdefMessage>().flatMap { msg ->
            msg.records.mapNotNull { rec ->
                runCatching {
                    val bytes = rec.payload
                    if (bytes.isEmpty()) return@runCatching null
                    // NDEF Text Record は先頭バイトの下位 6 bit が言語コード長。URI Record は先頭 1 byte が識別子コード。
                    when {
                        rec.tnf == android.nfc.NdefRecord.TNF_WELL_KNOWN && rec.type.contentEquals(android.nfc.NdefRecord.RTD_TEXT) -> {
                            val langLen = bytes[0].toInt() and 0x3F
                            if (bytes.size > 1 + langLen) String(bytes, 1 + langLen, bytes.size - 1 - langLen, Charsets.UTF_8) else null
                        }
                        rec.tnf == android.nfc.NdefRecord.TNF_WELL_KNOWN && rec.type.contentEquals(android.nfc.NdefRecord.RTD_URI) -> {
                            if (bytes.size > 1) String(bytes, 1, bytes.size - 1, Charsets.UTF_8) else null
                        }
                        else -> String(bytes, Charsets.UTF_8)
                    }
                }.getOrNull()
            }
        }
        val payloads = listOfNotNull(intent.dataString) + ndefPayloads
        val configured = AppContainer.miniSakiConfig.config.value.nfcTagPhases
        val phase = NfcPhaseRules.resolve(uidHex, payloads, configured)
        if (phase != null) {
            AppContainer.miniSaki.setPhase(phase)
            Toast.makeText(applicationContext, "ミニ咲季: ${phase.label}フェーズに切り替えました", Toast.LENGTH_SHORT).show()
        } else if (uidHex != null) {
            AppContainer.miniSaki.rememberLastScannedNfcTag(uidHex)
            Toast.makeText(applicationContext, "未登録のNFCタグ($uidHex)です。ミニ咲季の設定で割り当てられます", Toast.LENGTH_LONG).show()
        }
    }
}
