package com.hongguo.android

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Process
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray

/**
 * 改名「叠幕」后的记录迁移（rebrand1）。
 *
 * 红果桥接版启用 [LibraryExportProvider]，把下面 [LibraryExport.FILES] 里的 SharedPreferences
 * 原样（键、类型、值）只读地交给**同签名**的叠幕；叠幕首次启动时由 [LegacyLibraryImport] 拉取并写进
 * 自己同名的 SharedPreferences——两边是同一份代码，同名文件同名键，读写格式完全一致，不需要转换。
 *
 * 只搬这三份：
 *  - hongguo_library：本机片单快照（收藏、观看历史与追剧进度、片单）；含按账号 ID 分开的历史快照；
 *  - hongguo_watch_stats：观看统计；
 *  - hongguo_local：外观 / 播放 / 弹幕 / 手势设置、搜索历史、每部剧上次看到的集与位置。
 * 不搬：登录与账号凭据（noBackupFilesDir 里的 hongguo-account.enc / hongguo-sms-device.enc 等，一律不读）、
 * 设备标识（installation）、播放身份存储、离线下载的视频文件、推荐缓存、更新设置。
 */
internal object LibraryExport {
    val FILES = listOf(LibraryStore.PREFERENCES, WatchStatsStore.PREFERENCES, ThemePreferences.FILE)
    val COLUMNS = arrayOf("file", "key", "type", "value")
    const val AUTHORITY_SUFFIX = ".libraryexport"

    data class Row(val file: String, val key: String, val type: String, val value: String)

    fun encode(file: String, all: Map<String, *>): List<Row> = all.mapNotNull { (key, value) ->
        when (value) {
            is String -> Row(file, key, "s", value)
            is Boolean -> Row(file, key, "b", value.toString())
            is Int -> Row(file, key, "i", value.toString())
            is Long -> Row(file, key, "l", value.toString())
            is Float -> Row(file, key, "f", value.toString())
            is Set<*> -> Row(file, key, "ss", JSONArray(value.filterIsInstance<String>().sorted()).toString())
            else -> null
        }
    }

    /** 只写目标里还没有的键：叠幕里已经产生的新记录永远不被旧数据覆盖。返回写入的键数。 */
    fun apply(rows: List<Row>, editorFor: (String) -> SharedPreferences): Int {
        var written = 0
        rows.filter { it.file in FILES }.groupBy { it.file }.forEach { (file, fileRows) ->
            val preferences = editorFor(file)
            val editor = preferences.edit()
            var changed = false
            for (row in fileRows) {
                if (preferences.contains(row.key)) continue
                val ok = runCatching {
                    when (row.type) {
                        "s" -> editor.putString(row.key, row.value)
                        "b" -> editor.putBoolean(row.key, row.value.toBooleanStrict())
                        "i" -> editor.putInt(row.key, row.value.toInt())
                        "l" -> editor.putLong(row.key, row.value.toLong())
                        "f" -> editor.putFloat(row.key, row.value.toFloat())
                        "ss" -> editor.putStringSet(row.key, JSONArray(row.value).let { a -> (0 until a.length()).map(a::getString).toSet() })
                        else -> return@runCatching false
                    }
                    true
                }.getOrDefault(false)
                if (ok) { written++; changed = true }
            }
            if (changed) editor.commit()
        }
        return written
    }

    /** 叠幕要找的旧包：预览版优先找预览版红果，正式版优先找正式版红果。 */
    fun candidatePackages(applicationId: String, legacy: Array<String>): List<String> {
        val preview = applicationId.endsWith(".uipreview")
        return legacy.flatMap { base -> if (preview) listOf("$base.uipreview", base) else listOf(base, "$base.uipreview") }
    }
}

/** 红果桥接版的只读导出口。叠幕里这个组件是 disabled 的。 */
class LibraryExportProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val context = context ?: return null
        // 只认与本 App 同一签名的调用方（也就是我们自己签的叠幕）；别的 App 一律拒绝。
        val callingUid = Binder.getCallingUid()
        if (callingUid != Process.myUid() &&
            context.packageManager.checkSignatures(callingUid, Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw SecurityException("caller signature mismatch")
        }
        val cursor = MatrixCursor(LibraryExport.COLUMNS)
        val identity = Binder.clearCallingIdentity()
        try {
            for (file in LibraryExport.FILES) {
                val all = context.getSharedPreferences(file, Context.MODE_PRIVATE).all
                LibraryExport.encode(file, all).forEach { cursor.addRow(arrayOf(it.file, it.key, it.type, it.value)) }
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
        return cursor
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
}

/**
 * 叠幕首次启动的导入。HongguoApplication.onCreate 里 [start] 放到后台线程跑，和开屏动画并行、
 * 不延长开屏；MainActivity 在 [ready] 之前只画开屏，不建 ViewModel、不读任何片单 / 设置，
 * 所以之后加载的就是导入后的数据。成功一次就记下，不再重复；旧红果没装就什么也不做、下次再看；
 * 读取失败不崩，也不记成功，下次启动再试。
 */
internal object LegacyLibraryImport {
    private const val PREFS = "diemu_migration"
    private const val DONE = "done"
    private const val SOURCE = "source_package"
    private const val COUNT = "imported_keys"
    private const val NOTICE_PENDING = "notice_pending"

    /** 本次进程里要给用户看的提示：导入了多少条、来自哪个包。 */
    data class Notice(val sourcePackage: String, val keys: Int)
    val notice = mutableStateOf<Notice?>(null)

    /** 导入结束（或根本不需要导入）后为 true。只在叠幕首次启动、旧红果在场时才会有短暂的 false。 */
    val ready = mutableStateOf(true)
    private val finished = java.util.concurrent.CountDownLatch(1)

    fun start(context: Context) {
        val app = context.applicationContext
        val needed = BuildConfig.LEGACY_PACKAGES.isNotEmpty() &&
            !app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(DONE, false)
        if (!needed) {
            run(app) // 只恢复待显示的提示，不做 IPC
            finished.countDown()
            return
        }
        ready.value = false
        Thread({
            try { runCatching { run(app) } } finally {
                finished.countDown()
                android.os.Handler(android.os.Looper.getMainLooper()).post { ready.value = true }
            }
        }, "diemu-import").apply { isDaemon = true }.start()
    }

    /** 不走开屏的入口（TV）在读存储前等导入结束；最多等 [timeoutMs]，超时照常启动。 */
    fun awaitBlocking(timeoutMs: Long = 3_000L) {
        runCatching { finished.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    fun run(context: Context) {
        if (BuildConfig.LEGACY_PACKAGES.isEmpty()) return
        val state = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (state.getBoolean(DONE, false)) {
            if (state.getBoolean(NOTICE_PENDING, false)) {
                notice.value = Notice(state.getString(SOURCE, null).orEmpty(), state.getInt(COUNT, 0))
            }
            return
        }
        val pm = context.packageManager
        for (pkg in LibraryExport.candidatePackages(BuildConfig.APPLICATION_ID, BuildConfig.LEGACY_PACKAGES)) {
            val installed = runCatching { pm.getPackageInfo(pkg, 0); true }.getOrDefault(false)
            if (!installed) continue
            val rows = runCatching { readFrom(context, pkg) }.getOrNull() ?: continue
            val written = runCatching {
                LibraryExport.apply(rows) { file -> context.getSharedPreferences(file, Context.MODE_PRIVATE) }
            }.getOrNull() ?: continue
            state.edit().putBoolean(DONE, true).putString(SOURCE, pkg).putInt(COUNT, written)
                .putBoolean(NOTICE_PENDING, true).commit()
            android.os.Handler(android.os.Looper.getMainLooper()).post { notice.value = Notice(pkg, written) }
            return
        }
    }

    private fun readFrom(context: Context, pkg: String): List<LibraryExport.Row>? {
        val uri = Uri.parse("content://$pkg${LibraryExport.AUTHORITY_SUFFIX}/all")
        val cursor = context.contentResolver.query(uri, null, null, null, null) ?: return null
        return cursor.use { c ->
            val rows = ArrayList<LibraryExport.Row>(c.count)
            while (c.moveToNext()) rows += LibraryExport.Row(c.getString(0), c.getString(1), c.getString(2), c.getString(3))
            rows
        }
    }

    fun consumeNotice(context: Context) {
        notice.value = null
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(NOTICE_PENDING, false).apply()
    }
}
