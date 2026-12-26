package com.hongguo.android

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** rebrand1：红果 → 叠幕 记录迁移的编码 / 写入规则。 */
class DiemuMigrationTest {
    @Test
    fun roundTripKeepsEveryTypeAndValue() {
        val source = MigrationPreferences()
        source.edit().putString("snapshot", "{\"favorites\":[1]}").putBoolean("auto_play_next", false)
            .putInt("danmaku_font", 7).putLong("drama.ep.position", 123_456_789_000L).putFloat("playback_speed", 1.5f)
            .putStringSet("tags", mutableSetOf("b", "a")).commit()
        val rows = LibraryExport.encode(LibraryStore.PREFERENCES, source.all)
        val target = MigrationPreferences()
        val written = LibraryExport.apply(rows) { target }
        assertEquals(6, written)
        assertEquals(source.all, target.all)
    }

    @Test
    fun neverOverwritesWhatTheNewAppAlreadyHas() {
        val rows = listOf(
            LibraryExport.Row(ThemePreferences.FILE, ThemePreferences.MODE, "s", "dark"),
            LibraryExport.Row(ThemePreferences.FILE, "auto_play_next", "b", "false"),
        )
        val target = MigrationPreferences().apply { edit().putString(ThemePreferences.MODE, "light").commit() }
        assertEquals(1, LibraryExport.apply(rows) { target })
        assertEquals("light", target.getString(ThemePreferences.MODE, null))
        assertFalse(target.getBoolean("auto_play_next", true))
    }

    @Test
    fun ignoresFilesOutsideTheExportListAndBadRows() {
        val rows = listOf(
            LibraryExport.Row("installation", "device_id", "s", "1"),
            LibraryExport.Row("hongguo-account", "cookie", "s", "secret"),
            LibraryExport.Row(LibraryStore.PREFERENCES, "x", "i", "not-a-number"),
            LibraryExport.Row(LibraryStore.PREFERENCES, "y", "zz", "1"),
        )
        val files = mutableSetOf<String>()
        val target = MigrationPreferences()
        assertEquals(0, LibraryExport.apply(rows) { files += it; target })
        assertTrue(target.all.isEmpty())
        assertFalse("installation" in files || "hongguo-account" in files)
    }

    @Test
    fun exportListHasNoAccountOrDeviceStores() {
        assertEquals(listOf("hongguo_library", "hongguo_watch_stats", "hongguo_local"), LibraryExport.FILES)
    }

    @Test
    fun previewLooksForPreviewHongguoFirst() {
        assertEquals(listOf("com.hongguo.android.uipreview", "com.hongguo.android"),
            LibraryExport.candidatePackages("com.diemu.android.uipreview", arrayOf("com.hongguo.android")))
        assertEquals(listOf("com.hongguo.android", "com.hongguo.android.uipreview"),
            LibraryExport.candidatePackages("com.diemu.android", arrayOf("com.hongguo.android")))
        assertTrue(LibraryExport.candidatePackages("com.hongguo.android", emptyArray()).isEmpty())
    }
}

private class MigrationPreferences : SharedPreferences {
        private val values = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private var clearFirst = false
            private fun put(key: String?, value: Any?): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putString(key: String?, value: String?) = put(key, value)
            override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values?.toSet())
            override fun putBoolean(key: String?, value: Boolean) = put(key, value)
            override fun putInt(key: String?, value: Int) = put(key, value)
            override fun putLong(key: String?, value: Long) = put(key, value)
            override fun putFloat(key: String?, value: Float) = put(key, value)
            override fun remove(key: String?) = put(key, null)
            override fun clear(): SharedPreferences.Editor = apply { clearFirst = true }
            override fun commit(): Boolean {
                if (clearFirst) values.clear()
                pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                return true
            }
            override fun apply() { commit() }
        }
    }

