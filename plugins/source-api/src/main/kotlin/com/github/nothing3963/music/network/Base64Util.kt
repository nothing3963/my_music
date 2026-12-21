package com.github.nothing3963.music.network
import java.util.Base64

/** Standard Base64 (with padding) for plugin-internal signing (formerly borrowed from KuwoCrypto). */
object Base64Util {
    fun encode(data: ByteArray): String = Base64.getEncoder().encodeToString(data)
}
