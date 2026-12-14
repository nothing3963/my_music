package com.github.nothing3963.music.network

import org.junit.Assert.assertEquals
import org.junit.Test

class KuwoCryptoTest {
    // Expected values for the UTF-8 DES; the 161633 vector is the
    // known-good nmobi convert_url2 query ciphertext.
    @Test fun empty() = assertEquals("amNIiFPkHdE=", KuwoCrypto.encryptParams(""))
    @Test fun singleChar() = assertEquals("Gm3y+RY0NdU=", KuwoCrypto.encryptParams("a"))
    @Test fun word() = assertEquals("re1y9J4c6eM=", KuwoCrypto.encryptParams("test"))

    @Test fun convertUrlQuery161633() {
        val q = "user=0&android_id=0&prod=kwplayerhd_ar_4.3.0.8&corp=kuwo&vipver=4.3.0.8&source=kwplayerhd_ar_4.3.0.8_tianbao_T1A_qirui.apk&notrace=0&type=convert_url2&br=320&format=mp3&sig=0&rid=161633&priority=bitrate&loginUid=0&network=WIFI&loginSid=0&mode=down"
        assertEquals("QTTCEVWADWjGHNKyqOt6peSJECe9IlwYOThEXM42tOPYqExp4opZfbWJ5C0gNFa1OkW4nGMSzsheIv12vGKYxEQJdVWvLULOFLKP5pzBz7HwnFbScG9nzEqYy7ziI0POZX6HtnsjmNyAHKTLkfgT5/wbpgl7Nxa5/IZ+aOO5B24p3UvMNTjIzYKkGkJuUGsCeCIG8+Oaf1aZ+A4aT7or9hsRpGv5EZZnXu7we7ZPNj7PemWZgCPlAVe2PndN2dbeElFu35ET3cErBa4MFDymqjARU5cU9CulGD2cNW7nHDmuytaxnsG+rj748Wa0in+Ndmem9k5ehbw=", KuwoCrypto.encryptParams(q))
    }

    @Test fun base64Padding() {
        assertEquals("Zg==", KuwoCrypto.base64Encode(byteArrayOf(0x66)))
        assertEquals("Zm8=", KuwoCrypto.base64Encode(byteArrayOf(0x66, 0x6f)))
        assertEquals("Zm9v", KuwoCrypto.base64Encode(byteArrayOf(0x66, 0x6f, 0x6f)))
    }
}
