package dev.shinano.launcher.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KanaRomajiTest {
    @Test fun initial_ofKanaNamesObservedOnTheReferenceDevice() {
        // SPEC-v0.2 IX2・N9: ホ→H、ビ→B、プ→P、シ→S、タ→T、ア→A
        assertEquals('H', KanaRomaji.initial("ホロドリ"))
        assertEquals('B', KanaRomaji.initial("ビッグエコー"))
        assertEquals('P', KanaRomaji.initial("プロセカ"))
        assertEquals('S', KanaRomaji.initial("シャニマス"))
        assertEquals('T', KanaRomaji.initial("タウンWiFi"))
        assertEquals('A', KanaRomaji.initial("アイナナ"))
    }

    @Test fun initial_hepburnIrregulars() {
        // ち=C、つ=T、ふ=F、じ=J、ヴ=V、を=O
        assertEquals('C', KanaRomaji.initial("ちず"))
        assertEquals('T', KanaRomaji.initial("つば"))
        assertEquals('F', KanaRomaji.initial("ふくろう"))
        assertEquals('J', KanaRomaji.initial("じかん"))
        assertEquals('V', KanaRomaji.initial("ヴァイオリン"))
        assertEquals('O', KanaRomaji.initial("をかし"))
    }

    @Test fun initial_notKana_isNull() {
        assertNull(KanaRomaji.initial("Gmail"))
        assertNull(KanaRomaji.initial("学マス")) // 漢字は読めない
        assertNull(KanaRomaji.initial("1Password"))
        assertNull(KanaRomaji.initial(""))
        assertNull(KanaRomaji.initial("ーあ")) // 長音で始まるものは読みにしない
    }

    @Test fun initial_halfWidthKatakana_isNormalized() {
        assertEquals('K', KanaRomaji.initial("ｶﾒﾗ"))
    }

    @Test fun romanize_basicSyllables() {
        assertEquals("horodori", KanaRomaji.romanizeKana("ホロドリ"))
        assertEquals("shanimasu", KanaRomaji.romanizeKana("シャニマス"))
        assertEquals("puroseka", KanaRomaji.romanizeKana("プロセカ"))
        assertEquals("ainana", KanaRomaji.romanizeKana("アイナナ"))
        assertEquals("konnichiha", KanaRomaji.romanizeKana("こんにちは"))
    }

    @Test fun romanize_youon() {
        assertEquals("kyou", KanaRomaji.romanizeKana("きょう"))
        assertEquals("hyaku", KanaRomaji.romanizeKana("ひゃく"))
        assertEquals("sha", KanaRomaji.romanizeKana("しゃ"))
        assertEquals("cha", KanaRomaji.romanizeKana("ちゃ"))
        assertEquals("juu", KanaRomaji.romanizeKana("じゅう"))
        assertEquals("ja", KanaRomaji.romanizeKana("ぢゃ"))
        assertEquals("ryo", KanaRomaji.romanizeKana("りょ"))
    }

    @Test fun romanize_sokuon() {
        assertEquals("kappa", KanaRomaji.romanizeKana("かっぱ"))
        assertEquals("matcha", KanaRomaji.romanizeKana("まっちゃ")) // ch の前は t
        assertEquals("biggueko", KanaRomaji.romanizeKana("ビッグエコー"))
        assertEquals("zasshi", KanaRomaji.romanizeKana("ざっし"))
    }

    @Test fun romanize_foreignSounds() {
        assertEquals("fa", KanaRomaji.romanizeKana("ふぁ"))
        assertEquals("ti", KanaRomaji.romanizeKana("ティ"))
        assertEquals("di", KanaRomaji.romanizeKana("ディ"))
        assertEquals("wi", KanaRomaji.romanizeKana("ウィ"))
        assertEquals("va", KanaRomaji.romanizeKana("ヴァ"))
        assertEquals("she", KanaRomaji.romanizeKana("シェ"))
        assertEquals("je", KanaRomaji.romanizeKana("ジェ"))
        assertEquals("tsa", KanaRomaji.romanizeKana("ツァ"))
    }

    @Test fun romanize_longMarkIsSkipped_andNIsAlwaysN() {
        assertEquals("kamera", KanaRomaji.romanizeKana("カメラー"))
        assertEquals("taun", KanaRomaji.romanizeKana("タウン"))
        assertEquals("shinbun", KanaRomaji.romanizeKana("しんぶん")) // m にしない
    }

    @Test fun words_splitAtScriptBoundaries() {
        // SPEC-v0.2 SR3・N9: `taun` と `wifi` の両方で一致する
        assertEquals(listOf("taun", "wifi"), KanaRomaji.words("タウンWiFi"))
        assertEquals(listOf("shanimasu"), KanaRomaji.words("シャニマス"))
        assertEquals(listOf("proton", "mail"), KanaRomaji.words("Proton Mail"))
        assertEquals(listOf("smart", "connect"), KanaRomaji.words("Smart Connect"))
        assertEquals(listOf("moto", "secure"), KanaRomaji.words("Moto-Secure"))
    }

    @Test fun words_kanjiStaysAsIs_andAccentsAreStripped() {
        // 漢字を含む語は、かなの部分も読まない(Niagara で `ma` が `学マス` に一致しない)
        assertEquals(listOf("学マス"), KanaRomaji.words("学マス"))
        assertEquals(listOf("日本通信アプリ"), KanaRomaji.words("日本通信アプリ"))
        assertEquals(listOf("学マス", "pro"), KanaRomaji.words("学マス Pro"))
        assertEquals(listOf("ecole"), KanaRomaji.words("École"))
        assertEquals(listOf("wifi"), KanaRomaji.words("ＷｉＦｉ")) // 全角英数
    }

    @Test fun words_prefixMatchingIsPossibleOnEveryWord() {
        // 語頭一致の検索(M8)で使う形: どの語の先頭でも一致できる
        val w = KanaRomaji.words("タウンWiFi")
        assertTrue(w.any { it.startsWith("taun") })
        assertTrue(w.any { it.startsWith("wifi") })
        assertTrue(w.none { it.startsWith("ifi") }) // 語の途中は一致しない
    }
}
