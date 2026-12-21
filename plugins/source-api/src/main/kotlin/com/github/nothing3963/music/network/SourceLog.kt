package com.github.nothing3963.music.network

/**
 * Logging facade for source clients (the pure-JVM plugin modules cannot
 * depend on Timber). The host installs [sink] at startup (App routes it to
 * Timber); the default sink drops messages. Format args follow
 * [java.util.Formatter] syntax, matching the old Timber.w call sites.
 */
object SourceLog {
    @Volatile var sink: (Throwable?, String) -> Unit = { _, _ -> }

    fun w(t: Throwable?, fmt: String, vararg args: Any?) {
        val msg = if (args.isEmpty()) fmt else runCatching { String.format(fmt, *args) }.getOrDefault(fmt)
        sink(t, msg)
    }

    fun w(fmt: String, vararg args: Any?) = w(null, fmt, *args)
}
