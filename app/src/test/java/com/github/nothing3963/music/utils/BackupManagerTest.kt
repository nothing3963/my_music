package com.github.nothing3963.music.utils

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {

    @Test fun prefsRoundTripAllTypes() {
        val prefs: Map<androidx.datastore.preferences.core.Preferences.Key<*>, Any?> = linkedMapOf<androidx.datastore.preferences.core.Preferences.Key<*>, Any?>()
            .apply {
                put(booleanPreferencesKey("b"), true)
                put(intPreferencesKey("i"), 42)
                put(longPreferencesKey("l"), 1234567890123L)
                put(floatPreferencesKey("f"), 1.5f)
                put(doublePreferencesKey("d"), 2.25)
                put(stringPreferencesKey("s"), "héllo 世界")
                put(stringSetPreferencesKey("set"), setOf("KUWO", "QQ"))
            }
        val parsed = BackupManager.parsePrefs(BackupManager.serializePrefs(prefs))
        assertEquals(7, parsed.size)
        assertEquals(true, parsed.getValue("b").value)
        assertEquals(42, parsed.getValue("i").value)
        assertEquals(1234567890123L, parsed.getValue("l").value)
        assertEquals(1.5, parsed.getValue("f").value as Double, 0.0001)
        assertEquals(2.25, parsed.getValue("d").value as Double, 0.0001)
        assertEquals("héllo 世界", parsed.getValue("s").value)
        assertEquals(setOf("KUWO", "QQ"), parsed.getValue("set").value)
        assertEquals("float", parsed.getValue("f").type)
        assertEquals("set", parsed.getValue("set").type)
    }

    @Test fun prefsRoundTripEmpty() {
        assertEquals(0, BackupManager.parsePrefs(BackupManager.serializePrefs(emptyMap())).size)
        assertEquals(0, BackupManager.parsePrefs("{}").size)
    }

    @Test fun parseSkipsMalformedEntries() {
        val json = """{"good":{"t":"int","v":7},"badtype":{"t":"nope","v":1},"novalue":{"t":"int"},"badint":{"t":"int","v":"x"},"notobject":5}"""
        val parsed = BackupManager.parsePrefs(json)
        assertEquals(setOf("good"), parsed.keys)
        assertEquals(7, parsed.getValue("good").value)
        assertTrue(parsed.getValue("good").type == "int")
    }
}
