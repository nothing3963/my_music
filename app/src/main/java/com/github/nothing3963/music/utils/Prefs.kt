package com.github.nothing3963.music.utils

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

object Prefs {
    fun <T> read(context: Context, key: Preferences.Key<T>, default: T): T =
        runBlocking { context.dataStore.data.first()[key] ?: default }

    suspend fun <T> readAsync(context: Context, key: Preferences.Key<T>, default: T): T =
        context.dataStore.data.first()[key] ?: default

    /** Nullable read: absent key -> null instead of a default value. */
    suspend fun <T> readNullableAsync(context: Context, key: Preferences.Key<T>): T? =
        context.dataStore.data.first()[key]

    suspend fun <T> write(context: Context, key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }

    fun <T> flow(context: Context, key: Preferences.Key<T>, default: T): Flow<T> =
        context.dataStore.data.map { it[key] ?: default }

    /** Nullable flow: absent key -> null instead of a default value. */
    fun <T> flowNullable(context: Context, key: Preferences.Key<T>): Flow<T?> =
        context.dataStore.data.map { it[key] }
}
