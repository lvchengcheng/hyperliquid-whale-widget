package com.hyperliquid.whalewidget

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

object HyperliquidApi {
    private const val INFO_URL = "https://api.hyperliquid.xyz/info"
    private const val TIMEOUT_MS = 10_000
    private const val WINDOW_24H_MS = 24L * 60L * 60L * 1000L

    private fun postInfo(payload: JSONObject): String {
        val conn = (URL(INFO_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    /** 读取主仓位信息（多空、名义价值、浮盈亏、强平距离%） */
    fun fetchClearinghouseState(address: String): ClearinghouseResult {
        val body = JSONObject()
            .put("type", "clearinghouseState")
            .put("user", address)
        val root = JSONObject(postInfo(body))
        val positions = root.optJSONArray("assetPositions") ?: JSONArray()

        var bestNotional = 0.0
        var bestSideText = "空仓"
        var bestCoin = ""
        var bestSignedSize = 0.0
        var totalNotional = 0.0
        var totalPnl = 0.0
        var minLiqPct: Double? = null

        for (i in 0 until positions.length()) {
            val wrapper = positions.optJSONObject(i) ?: continue
            val pos = wrapper.optJSONObject("position") ?: continue
            val szi = pos.optString("szi", "0").toDoubleOrNull() ?: 0.0
            if (szi == 0.0) continue

            val coin = pos.optString("coin", "")
            val posValue = abs(pos.optString("positionValue", "0").toDoubleOrNull() ?: 0.0)
            val pnl = pos.optString("unrealizedPnl", "0").toDoubleOrNull() ?: 0.0
            val entryPx = pos.optString("entryPx", "0").toDoubleOrNull() ?: 0.0
            val liqPxStr = if (pos.isNull("liquidationPx")) "" else pos.optString("liquidationPx", "")
            val liqPx = liqPxStr.toDoubleOrNull()

            totalNotional += posValue
            totalPnl += pnl

            // 用仓位名义价值 / 数量估算当前标记价，用于计算离强平百分比
            val estMarkPx = if (abs(szi) > 0.0 && posValue > 0.0) posValue / abs(szi) else entryPx
            if (liqPx != null && liqPx > 0.0 && estMarkPx > 0.0) {
                val distPct = abs(estMarkPx - liqPx) / estMarkPx * 100.0
                if (minLiqPct == null || distPct < minLiqPct!!) {
                    minLiqPct = distPct
                }
            }

            if (posValue >= bestNotional) {
                bestNotional = posValue
                bestCoin = coin
                bestSignedSize = szi
                bestSideText = if (szi > 0) "多 $coin" else "空 $coin"
            }
        }

        val isEmpty = totalNotional <= 0.0
        val snapshot = if (isEmpty) {
            PositionSnapshot(coin = "", signedSize = 0.0, notionalUsd = 0.0)
        } else {
            PositionSnapshot(coin = bestCoin, signedSize = bestSignedSize, notionalUsd = totalNotional)
        }
        return ClearinghouseResult(
            isEmpty = isEmpty,
            sideText = if (isEmpty) "空仓" else bestSideText,
            totalNotionalUsd = totalNotional,
            totalUnrealizedPnlUsd = totalPnl,
            minLiqDistancePct = minLiqPct,
            snapshot = snapshot
        )
    }

    /** 读取近 7 天盈亏曲线（portfolio -> week.pnlHistory） */
    fun fetchPnlCurve7d(address: String): List<Double> {
        val body = JSONObject()
            .put("type", "portfolio")
            .put("user", address)
        val arr = JSONArray(postInfo(body))
        for (i in 0 until arr.length()) {
            val pair = arr.optJSONArray(i) ?: continue
            val period = pair.optString(0, "")
            if (period == "week") {
                val obj = pair.optJSONObject(1) ?: continue
                val hist = obj.optJSONArray("pnlHistory") ?: return emptyList()
                val raw = ArrayList<Double>(hist.length())
                for (j in 0 until hist.length()) {
                    val point = hist.optJSONArray(j) ?: continue
                    val value = point.optString(1, "0").toDoubleOrNull() ?: continue
                    raw.add(value)
                }
                return downsample(raw, maxPoints = 48)
            }
        }
        return emptyList()
    }

    /** 抽样至最多 48 个点，确保小组件轻量绘线不占内存 */
    private fun downsample(values: List<Double>, maxPoints: Int): List<Double> {
        if (values.size <= maxPoints) return values
        val step = (values.size - 1).toDouble() / (maxPoints - 1).toDouble()
        val result = ArrayList<Double>(maxPoints)
        for (i in 0 until maxPoints) {
            val idx = Math.round(i * step).toInt().coerceIn(0, values.lastIndex)
            result.add(values[idx])
        }
        return result
    }

    /**
     * 读取近 24 小时资金变动：
     * - deposit -> 补钱+$金额
     * - withdraw -> 抽钱-$金额
     * - send / spotTransfer -> 出去算转出、进来算转入，自己转给自己忽略不算
     */
    fun fetchLedgerEvents24h(address: String, nowMs: Long = System.currentTimeMillis()): List<WhaleEvent> {
        val startMs = nowMs - WINDOW_24H_MS
        val body = JSONObject()
            .put("type", "userNonFundingLedgerUpdates")
            .put("user", address)
            .put("startTime", startMs)
        val arr = JSONArray(postInfo(body))
        val target = address.lowercase()
        val events = mutableListOf<WhaleEvent>()

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val ts = item.optLong("time", 0L)
            if (ts < startMs) continue
            val delta = item.optJSONObject("delta") ?: continue
            when (val type = delta.optString("type", "")) {
                "deposit" -> {
                    val usd = parseAmount(delta, "usdc", "usdcValue", "amount")
                    if (usd > 0.0) {
                        events.add(WhaleEvent("补钱+${Formatters.formatUsdShort(usd)}", ts, true))
                    }
                }
                "withdraw" -> {
                    val usd = parseAmount(delta, "usdc", "usdcValue", "amount")
                    if (usd > 0.0) {
                        events.add(WhaleEvent("抽钱-${Formatters.formatUsdShort(usd)}", ts, false))
                    }
                }
                "send", "spotTransfer" -> {
                    val sender = delta.optString("user", "").lowercase()
                    val dest = delta.optString("destination", "").lowercase()
                    // 自己转给自己的不算
                    if (sender.isNotEmpty() && sender == dest) continue
                    val usd = parseAmount(delta, "usdcValue", "usdc", "amount")
                    if (usd <= 0.0) continue
                    when {
                        sender == target && dest != target -> {
                            events.add(WhaleEvent("转出-${Formatters.formatUsdShort(usd)}", ts, false))
                        }
                        dest == target && sender != target -> {
                            events.add(WhaleEvent("转入+${Formatters.formatUsdShort(usd)}", ts, true))
                        }
                    }
                }
                else -> Unit
            }
        }
        return events.sortedByDescending { it.timestampMs }
    }

    private fun parseAmount(delta: JSONObject, vararg keys: String): Double {
        for (k in keys) {
            if (delta.has(k) && !delta.isNull(k)) {
                val v = delta.optString(k, "").toDoubleOrNull()
                if (v != null && abs(v) > 0.0) return abs(v)
            }
        }
        return 0.0
    }

    data class ClearinghouseResult(
        val isEmpty: Boolean,
        val sideText: String,
        val totalNotionalUsd: Double,
        val totalUnrealizedPnlUsd: Double,
        val minLiqDistancePct: Double?,
        val snapshot: PositionSnapshot
    )
}
