package com.hyperliquid.whalewidget

import kotlin.math.abs

data class WhaleConfig(
    val name: String,
    val address: String
)

object WhaleList {
    val ALL: List<WhaleConfig> = listOf(
        WhaleConfig("HYPE头号", "0x082e843a431aef031264dc232693dd710aedca88"),
        WhaleConfig("BTC空头", "0x218a65e21eddeece7a9df38c6bbdd89f692b7da2"),
        WhaleConfig("BTC抄底", "0x5d2822d7cf7f3aeefa3b92826645b5838b75caca"),
        WhaleConfig("ETH新户", "0xeeade075ad49c18774e0aee2443633389226ec4d"),
        WhaleConfig("BTC反手", "0xf17ee7727b73d356efcca6156f96e0be27de1332"),
        WhaleConfig("麻吉", "0x020ca66c30bec2c4fe3861a94e4db4a498a35872")
    )
}

/** 仓位变动或资金流事件（均保留 24 小时） */
data class WhaleEvent(
    val label: String,
    val timestampMs: Long,
    val isPositive: Boolean? = null // true=偏多/流入, false=偏空/流出, null=中性
)

/** 单个主要持仓快照（用于下次对比加仓/减仓/清仓/反手） */
data class PositionSnapshot(
    val coin: String,
    val signedSize: Double,   // 正数=多，负数=空，0=空仓
    val notionalUsd: Double
)

/** 单行大户展示数据 */
data class WhaleRowData(
    val name: String,
    val address: String,
    val isError: Boolean = false,
    val isEmpty: Boolean = false,
    val sideText: String = "",            // 例：多 BTC / 空 ETH / 空仓 / 读不到
    val positionValueUsd: Double = 0.0,   // 仓位名义价值 USD
    val unrealizedPnlUsd: Double = 0.0,   // 浮盈浮亏 USD
    val liqDistancePct: Double? = null,   // 离强平百分比，越小越危险
    val pnlSeries7d: List<Double> = emptyList(),
    val eventBadges: List<WhaleEvent> = emptyList(),
    val snapshot: PositionSnapshot? = null
) {
    val isProfit: Boolean
        get() = if (pnlSeries7d.isNotEmpty()) pnlSeries7d.last() >= 0.0 else unrealizedPnlUsd >= 0.0
}

/** 刷新统计（最近 24 小时） */
data class RefreshStats(
    val lastUpdatedMs: Long,
    val count24h: Int,
    val maxGapMinutes24h: Int
)

data class WidgetSnapshot(
    val rows: List<WhaleRowData>,
    val stats: RefreshStats,
    val isPreview: Boolean = false
)

object Formatters {
    fun formatUsdShort(value: Double, signed: Boolean = false): String {
        val absVal = abs(value)
        val prefix = when {
            !signed -> ""
            value > 0 -> "+"
            value < 0 -> "-"
            else -> ""
        }
        val body = when {
            absVal >= 100_000_000 -> String.format("%.2f亿", absVal / 100_000_000.0)
            absVal >= 10_000 -> String.format("%.1f万", absVal / 10_000.0)
            absVal >= 1_000 -> String.format("$%.1fK", absVal / 1_000.0)
            else -> String.format("$%.0f", absVal)
        }
        return if (absVal >= 10_000) "$prefix$$body" else "$prefix$body"
    }

    fun formatLiqPct(pct: Double?): String {
        return when {
            pct == null -> "—"
            pct <= 0.0 -> "0.0%"
            pct >= 100.0 -> ">99%"
            else -> String.format("%.1f%%", pct)
        }
    }

    fun formatTimeHm(ms: Long): String {
        if (ms <= 0L) return "--:--"
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        return fmt.format(java.util.Date(ms))
    }

    fun formatGapMinutes(min: Int): String {
        return when {
            min <= 0 -> "—"
            min >= 60 -> String.format("%d时%d分", min / 60, min % 60)
            else -> "${min}分"
        }
    }
}

/** 仅供 App 内预览界面使用；桌面小组件绝不使用此示例数据 */
object SamplePreviewData {
    fun build(): WidgetSnapshot {
        val now = System.currentTimeMillis()
        val rows = listOf(
            WhaleRowData(
                name = "麻吉",
                address = WhaleList.ALL[5].address,
                sideText = "多 ETH",
                positionValueUsd = 4_850_000.0,
                unrealizedPnlUsd = -312_000.0,
                liqDistancePct = 2.4,
                pnlSeries7d = listOf(120_000.0, 80_000.0, 45_000.0, -10_000.0, -140_000.0, -210_000.0, -312_000.0),
                eventBadges = listOf(
                    WhaleEvent("加仓", now - 3600_000L, true),
                    WhaleEvent("补钱+$50.0万", now - 7200_000L, true)
                )
            ),
            WhaleRowData(
                name = "BTC空头",
                address = WhaleList.ALL[1].address,
                sideText = "空 BTC",
                positionValueUsd = 12_400_000.0,
                unrealizedPnlUsd = 685_000.0,
                liqDistancePct = 6.8,
                pnlSeries7d = listOf(-120_000.0, -40_000.0, 90_000.0, 220_000.0, 380_000.0, 510_000.0, 685_000.0),
                eventBadges = listOf(
                    WhaleEvent("减仓", now - 5400_000L, false)
                )
            ),
            WhaleRowData(
                name = "BTC反手",
                address = WhaleList.ALL[4].address,
                sideText = "多 BTC",
                positionValueUsd = 7_120_000.0,
                unrealizedPnlUsd = -94_000.0,
                liqDistancePct = 11.5,
                pnlSeries7d = listOf(40_000.0, 15_000.0, -30_000.0, 20_000.0, -55_000.0, -110_000.0, -94_000.0),
                eventBadges = listOf(
                    WhaleEvent("反手", now - 10_800_000L, null)
                )
            ),
            WhaleRowData(
                name = "HYPE头号",
                address = WhaleList.ALL[0].address,
                sideText = "多 HYPE",
                positionValueUsd = 9_600_000.0,
                unrealizedPnlUsd = 1_240_000.0,
                liqDistancePct = 18.2,
                pnlSeries7d = listOf(100_000.0, 260_000.0, 410_000.0, 590_000.0, 740_000.0, 980_000.0, 1_240_000.0),
                eventBadges = listOf(
                    WhaleEvent("转入+$20.0万", now - 14_400_000L, true)
                )
            ),
            WhaleRowData(
                name = "ETH新户",
                address = WhaleList.ALL[3].address,
                sideText = "空 ETH",
                positionValueUsd = 2_300_000.0,
                unrealizedPnlUsd = 48_000.0,
                liqDistancePct = 29.7,
                pnlSeries7d = listOf(-25_000.0, -12_000.0, 5_000.0, 18_000.0, 9_000.0, 32_000.0, 48_000.0),
                eventBadges = listOf(
                    WhaleEvent("抽钱-$15.0万", now - 20_000_000L, false)
                )
            ),
            WhaleRowData(
                name = "BTC抄底",
                address = WhaleList.ALL[2].address,
                isEmpty = true,
                sideText = "空仓",
                positionValueUsd = 0.0,
                unrealizedPnlUsd = 0.0,
                liqDistancePct = null,
                pnlSeries7d = listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
                eventBadges = listOf(
                    WhaleEvent("清仓", now - 28_000_000L, null)
                )
            )
        )
        return WidgetSnapshot(
            rows = rows,
            stats = RefreshStats(now, count24h = 28, maxGapMinutes24h = 46),
            isPreview = true
        )
    }
}
