// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.hongguo.android.plugin.KazumiRuleEngine
import com.hongguo.android.plugin.PluginDetailPrefs
import com.hongguo.android.plugin.PluginRepository
import com.hongguo.android.plugin.VodItem
import com.hongguo.android.plugin.VodParser
import com.hongguo.android.plugin.VodRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 追更提醒：后台每 12 小时对比已收藏作品的最新集数，有新集时发一条系统通知，点通知直达作品详情页。
 * 用系统 JobScheduler（不引入 WorkManager 等重型依赖）；Android 13+ 通知权限由设置页开关时申请。
 */
internal data class ChaseTarget(
    val key: String,
    val kind: String,
    val title: String,
    val cover: String = "",
    val siteId: String = "",
    val vodId: String = "",
    val ruleName: String = "",
    val src: String = "",
    val knownEpisodes: Int = 0,
)

internal data class ChaseUpdate(val target: ChaseTarget, val latest: Int)

internal object ChaseReminder {
    private const val PREFS = "diemu_chase"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_KNOWN = "known_episodes"
    const val JOB_ID = 0x0C4A
    const val PERIOD_MS = 12L * 60L * 60L * 1000L
    const val CHANNEL_ID = "diemu_chase_updates"
    const val EXTRA_KIND = "chase_kind"
    const val EXTRA_KEY = "chase_key"
    const val EXTRA_TITLE = "chase_title"
    const val EXTRA_COVER = "chase_cover"
    const val EXTRA_SITE = "chase_site"
    const val EXTRA_VOD = "chase_vod"
    const val EXTRA_RULE = "chase_rule"
    const val EXTRA_SRC = "chase_src"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = runCatching { prefs(context).getBoolean(KEY_ENABLED, false) }.getOrDefault(false)

    fun known(context: Context): Map<String, Int> {
        val raw = runCatching { prefs(context).getString(KEY_KNOWN, null) }.getOrNull() ?: return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            o.keys().asSequence().associateWith { o.optInt(it, 0) }
        }.getOrDefault(emptyMap())
    }

    private fun saveKnown(context: Context, map: Map<String, Int>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        runCatching { prefs(context).edit().putString(KEY_KNOWN, o.toString()).apply() }
    }

    /** 纯逻辑：最新集数比已知集数大的条目（首次见到的条目只在调用方记为基线，不通知）。 */
    fun newEpisodes(known: Map<String, Int>, latest: Map<String, Int>): List<Pair<String, Int>> =
        latest.entries.filter { (key, count) -> known[key] != null && count > (known[key] ?: 0) }
            .map { it.key to it.value }

    /** 开关：开 = 立刻排一个 12h 周期任务（系统允许 15 分钟弹性）；关 = 取消任务。 */
    fun setEnabled(context: Context, enabled: Boolean) {
        runCatching { prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply() }
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) { scheduler.cancel(JOB_ID); return }
        val component = ComponentName(context.applicationContext, ChaseCheckJobService::class.java)
        val job = JobInfo.Builder(JOB_ID, component)
            .setPeriodic(PERIOD_MS)
            .setPersisted(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .build()
        runCatching { scheduler.schedule(job) }
    }

    /** 把收藏（短剧 + 插件收藏）转成追更目标。 */
    fun targets(context: Context): List<ChaseTarget> {
        val out = LinkedHashMap<String, ChaseTarget>()
        runCatching {
            val favs = LibraryStore(context).state.value.favorites
            favs.forEach { e ->
                val card = e.card
                val key = "drama:${card.id}"
                if (card.title.isNotBlank() && card.episodeCount > 0) {
                    out[key] = ChaseTarget(key, "drama", card.title, card.cover, knownEpisodes = card.episodeCount)
                }
            }
        }
        PluginDetailPrefs.favorites(context).forEach { f ->
            if (f.kind == "vod" && f.siteId.isNotBlank() && f.vodId.isNotBlank()) {
                out[f.key] = ChaseTarget(f.key, "vod", f.title, f.cover, siteId = f.siteId, vodId = f.vodId)
            } else if (f.kind == "anime" && f.ruleName.isNotBlank() && f.src.isNotBlank()) {
                out[f.key] = ChaseTarget(f.key, "anime", f.title, f.cover, ruleName = f.ruleName, src = f.src)
            }
        }
        return out.values.toList()
    }

    private fun latestFor(context: Context, target: ChaseTarget, vodSites: List<com.hongguo.android.plugin.VodSite>): Int? = when (target.kind) {
        "drama" -> target.knownEpisodes.takeIf { it > 0 }
        "vod" -> {
            val site = vodSites.firstOrNull { it.id == target.siteId } ?: return null
            runCatching {
                val text = PluginRepository.get(context).fetchText(VodParser.detailUrl(site.api, target.vodId), emptyMap())
                val page = VodParser.parsePage(text, site.id)
                page.items.firstOrNull()?.roads?.maxOfOrNull { it.episodes.size }
            }.getOrNull()?.takeIf { it > 0 }
        }
        "anime" -> {
            val plugin = PluginRepository.get(context)
            val rule = plugin.ruleOf(target.ruleName) ?: return null
            runCatching {
                val html = plugin.fetchText(KazumiRuleEngine.chapterUrl(rule, target.src), KazumiRuleEngine.headers(rule), direct = rule.directConnection)
                KazumiRuleEngine.parseChapters(html, rule, target.src).maxOfOrNull { it.episodes.size }
            }.getOrNull()?.takeIf { it > 0 }
        }
        else -> null
    }

    /** 后台检查一次；返回是否有新集。 */
    fun checkAndNotify(context: Context): Boolean {
        if (!enabled(context)) return false
        val targets = targets(context)
        if (targets.isEmpty()) return false
        val stored = known(context).toMutableMap()
        val vodSites = runCatching { VodRepository.get(context).sites.value }.getOrDefault(emptyList())
        val latest = LinkedHashMap<String, Int>()
        targets.forEach { t ->
            latestFor(context, t, vodSites)?.let { latest[t.key] = it }
        }
        val updates = newEpisodes(stored, latest).mapNotNull { (key, count) -> targets.firstOrNull { it.key == key }?.let { ChaseUpdate(it, count) } }
        // 第一次见到的条目只记基线不通知；已通知过的更新到最新值。
        latest.forEach { (key, count) -> if (stored[key] == null || count > (stored[key] ?: 0)) stored[key] = count }
        saveKnown(context, stored)
        updates.forEach { notifyUpdate(context, it) }
        return updates.isNotEmpty()
    }

    private fun notifyUpdate(context: Context, update: ChaseUpdate) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "追更提醒", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
        val t = update.target
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_KIND, t.kind).putExtra(EXTRA_KEY, t.key).putExtra(EXTRA_TITLE, t.title)
            putExtra(EXTRA_COVER, t.cover).putExtra(EXTRA_SITE, t.siteId).putExtra(EXTRA_VOD, t.vodId)
            putExtra(EXTRA_RULE, t.ruleName).putExtra(EXTRA_SRC, t.src)
        }
        val pending = PendingIntent.getActivity(context, t.key.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = if (update.latest > 0) "更新至第 ${update.latest} 集" else "有新集更新"
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle("《${t.title}》$text")
            .setContentText("点击查看详情")
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { manager.notify(t.key.hashCode(), notification) }
    }
}

class ChaseCheckJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try { ChaseReminder.checkAndNotify(applicationContext) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            finally { jobFinished(params, false) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean = true
}
