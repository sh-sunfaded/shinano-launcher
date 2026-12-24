package dev.shinano.launcher.domain

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** 大きさに上限のある読み込み。`InputStream.readNBytes` は API 33 からなので使わない。 */
object LimitedRead {
    /** 最後まで読んで返す。[maxBytes] を超えるときは null(超えた分は読み切らない)。 */
    fun readAtMost(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > maxBytes) return null
            out.write(buffer, 0, n)
        }
    }
}
