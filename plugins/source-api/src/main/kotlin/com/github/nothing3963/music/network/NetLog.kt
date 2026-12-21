package com.github.nothing3963.music.network

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Append-only diagnostic log in app files dir (pull via run-as cat).
 * The host sets [file] at startup; plugins call [log] in the same package.
 */
object NetLog {
    @Volatile var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val lock = Any()

    fun log(msg: String) {
        val f = file ?: return
        try {
            synchronized(lock) {
                f.appendText(fmt.format(Date()) + " " + msg + "\n")
            }
        } catch (e: Exception) {
            // best effort
        }
    }
}
