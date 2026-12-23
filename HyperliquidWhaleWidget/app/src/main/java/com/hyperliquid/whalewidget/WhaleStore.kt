package com.hyperliquid.whalewidget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * 本地持久化（SharedPreferences）：
 * 1. 记住每次读到的仓位快照，判断加仓/减仓/清仓/反手（保留 24 小时）
 * 2. 缓存最近 24 小时内的资金事件与刷新时间戳统计
 */
class WhaleStore(context: Context) {
    private val prefs = context.getSharedPreferences("whale_widget_store", Context.MODE_PRIVATE)
    private val window24hMs = 24L * 60L * 60L * 1000L

    /** 记录一次成功刷新的时间戳，返回最近 24h 统计 */
    fun recordRefresh(nowMs: Long = System.currentTimeMillis()): RefreshStats {
        val raw = prefs.getString(KEY_REFRESH_TIMES, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val times = mutableListOf<Long>()
        val cutoff = nowMs - window24hMs
        for (i in 0 until arr.length()) {
            val t = arr.optLong(i, 0L)
            if (t >= cutoff) times.add(t)
        }
        times.add(nowMs)
        times.sort()

        var maxGapMs = 0L
        for (i in 1 until times.size) {
            val gap = times[i] - times[i - 1]
            if (gap > maxGapMs) maxGapMs = gap
        }

        val out = JSONArray()
        times.forEach { out.put(it) }
        prefs.edit().putString(KEY_REFRESH_TIMES, out.toString()).apply()

        return RefreshStats(
            lastUpdatedMs = nowMs,
            count24h = times.size,
            maxGapMinutes24h = (maxGapMs / 60_000L).toInt()
        )
    }

    fun getLastStats(nowMs: Long = System.currentTimeMillis()): RefreshStats {
        val raw = prefs.getString(KEY_REFRESH_TIMES, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val cutoff = nowMs - window24hMs
        val times = mutableListOf<Long>()
        for (i in 0 until arr.length()) {
            val t = arr.optLong(i, 0L)
            if (t >= cutoff) times.add(t)
        }
        times.sort()
        var maxGapMs = 0L
        for (i in 1 until times.size) {
            val gap = times[i] - times[i - 1]
            if (gap > maxGapMs) maxGapMs = gap
        }
        return RefreshStats(
            lastUpdatedMs = times.lastOrNull() ?: 0L,
            count24h = times.size,
            maxGapMinutes24h = (maxGapMs / 60_000L).toInt()
        )
    }

    /** 对比上次仓位快照，写入新的加仓/减仓/清仓/反手事件，并返回 24h 内有效的仓位事件 */
    fun diffAndStorePositionEvent(
        address: String,
        current: PositionSnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): List<WhaleEvent> {
        val snapKey = "pos_snap_${address.lowercase()}"
        val prevRaw = prefs.getString(snapKey, null)
        val eventKey = "pos_events_${address.lowercase()}"

        val events = loadValidEvents(eventKey, nowMs).toMutableList()
        if (prevRaw != null) {
            val prevObj = JSONObject(prevRaw)
            val prevCoin = prevObj.optString("coin", "")
            val prevSize = prevObj.optDouble("signedSize", 0.0)
            val prevNotional = prevObj.optDouble("notionalUsd", 0.0)

            val detected = detectPositionChange(prevCoin, prevSize, prevNotional, current)
            if (detected != null) {
                events.add(0, WhaleEvent(detected.first, nowMs, detected.second))
            }
        }

        // 保存最新仓位快照
        val newObj = JSONObject()
            .put("coin", current.coin)
            .put("signedSize", current.signedSize)
            .put("notionalUsd", current.notionalUsd)
        prefs.edit().putString(snapKey, newObj.toString()).apply()

        saveEvents(eventKey, events)
        return events
    }

    private fun detectPositionChange(
        prevCoin: String,
        prevSize: Double,
        prevNotional: Double,
        cur: PositionSnapshot
    ): Pair<String, Boolean?>? {
        val wasEmpty = prevSize == 0.0
        val isNowEmpty = cur.signedSize == 0.0

        if (wasEmpty && !isNowEmpty) {
            return "加仓" to (cur.signedSize > 0)
        }
        if (!wasEmpty && isNowEmpty) {
            return "清仓" to null
        }
        if (wasEmpty && isNowEmpty) return null

        // 方向反转（同币种多空切换）
        if (prevCoin == cur.coin && (prevSize > 0 && cur.signedSize < 0 || prevSize < 0 && cur.signedSize > 0)) {
            return "反手" to null
        }

        // 忽略极小价格/仓位抖动（阈值 > 2% 或 > $10,000）
        val sizeDelta = abs(cur.signedSize) - abs(prevSize)
        val sizeRatio = if (abs(prevSize) > 0.0) abs(sizeDelta) / abs(prevSize) else 0.0
        val notionalDelta = abs(cur.notionalUsd - prevNotional)
        if (prevCoin == cur.coin && (sizeRatio >= 0.02 || notionalDelta >= 10_000.0)) {
            return if (sizeDelta > 0) "加仓" to true else "减仓" to false
        }
        return null
    }

    fun getPositionEvents24h(address: String, nowMs: Long = System.currentTimeMillis()): List<WhaleEvent> {
        return loadValidEvents("pos_events_${address.lowercase()}", nowMs)
    }

    /** 缓存最新真实快照供桌面小组件即时重绘（不包含任何示例数据） */
    fun saveWidgetSnapshot(snapshot: WidgetSnapshot) {
        val rowsArr = JSONArray()
        for (r in snapshot.rows) {
            val curveArr = JSONArray()
            r.pnlSeries7d.forEach { curveArr.put(it) }
            val evArr = JSONArray()
            r.eventBadges.forEach { ev ->
                evArr.put(
                    JSONObject()
                        .put("label", ev.label)
                        .put("ts", ev.timestampMs)
                        .put("pos", ev.isPositive?.toString() ?: "")
                )
            }
            rowsArr.put(
                JSONObject()
                    .put("name", r.name)
                    .put("address", r.address)
                    .put("isError", r.isError)
                    .put("isEmpty", r.isEmpty)
                    .put("sideText", r.sideText)
                    .put("positionValueUsd", r.positionValueUsd)
                    .put("unrealizedPnlUsd", r.unrealizedPnlUsd)
                    .put("liqDistancePct", r.liqDistancePct ?: JSONObject.NULL)
                    .put("curve", curveArr)
                    .put("events", evArr)
            )
        }
        val root = JSONObject()
            .put("rows", rowsArr)
            .put("lastUpdatedMs", snapshot.stats.lastUpdatedMs)
            .put("count24h", snapshot.stats.count24h)
            .put("maxGapMinutes24h", snapshot.stats.maxGapMinutes24h)
        prefs.edit().putString(KEY_LAST_SNAPSHOT, root.toString()).apply()
    }

    fun loadWidgetSnapshot(): WidgetSnapshot? {
        val raw = prefs.getString(KEY_LAST_SNAPSHOT, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val rowsArr = root.optJSONArray("rows") ?: JSONArray()
            val rows = mutableListOf<WhaleRowData>()
            for (i in 0 until rowsArr.length()) {
                val o = rowsArr.optJSONObject(i) ?: continue
                val curveArr = o.optJSONArray("curve") ?: JSONArray()
                val curve = List(curveArr.length()) { idx -> curveArr.optDouble(idx, 0.0) }
                val evArr = o.optJSONArray("events") ?: JSONArray()
                val events = mutableListOf<WhaleEvent>()
                for (j in 0 until evArr.length()) {
                    val eo = evArr.optJSONObject(j) ?: continue
                    val posStr = eo.optString("pos", "")
                    val pos = when (posStr) {
                        "true" -> true
                        "false" -> false
                        else -> null
                    }
                    events.add(WhaleEvent(eo.optString("label", ""), eo.optLong("ts", 0L), pos))
                }
                val liq = if (o.isNull("liqDistancePct")) null else o.optDouble("liqDistancePct")
                rows.add(
                    WhaleRowData(
                        name = o.optString("name"),
                        address = o.optString("address"),
                        isError = o.optBoolean("isError"),
                        isEmpty = o.optBoolean("isEmpty"),
                        sideText = o.optString("sideText"),
                        positionValueUsd = o.optDouble("positionValueUsd"),
                        unrealizedPnlUsd = o.optDouble("unrealizedPnlUsd"),
                        liqDistancePct = liq,
                        pnlSeries7d = curve,
                        eventBadges = events
                    )
                )
            }
            WidgetSnapshot(
                rows = rows,
                stats = RefreshStats(
                    lastUpdatedMs = root.optLong("lastUpdatedMs", 0L),
                    count24h = root.optInt("count24h", 0),
                    maxGapMinutes24h = root.optInt("maxGapMinutes24h", 0)
                ),
                isPreview = false
            )
        }.getOrNull()
    }

    private fun loadValidEvents(key: String, nowMs: Long): List<WhaleEvent> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val cutoff = nowMs - window24hMs
        val result = mutableListOf<WhaleEvent>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("ts", 0L)
            if (ts < cutoff) continue
            val posStr = o.optString("pos", "")
            val pos = when (posStr) {
                "true" -> true
                "false" -> false
                else -> null
            }
            result.add(WhaleEvent(o.optString("label", ""), ts, pos))
        }
        return result.sortedByDescending { it.timestampMs }.take(4)
    }

    private fun saveEvents(key: String, events: List<WhaleEvent>) {
        val arr = JSONArray()
        events.take(8).forEach { ev ->
            arr.put(
                JSONObject()
                    .put("label", ev.label)
                    .put("ts", ev.timestampMs)
                    .put("pos", ev.isPositive?.toString() ?: "")
            )
        }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    companion object {
        private const val KEY_REFRESH_TIMES = "refresh_timestamps_24h"
        private const val KEY_LAST_SNAPSHOT = "last_real_snapshot"
    }
}
