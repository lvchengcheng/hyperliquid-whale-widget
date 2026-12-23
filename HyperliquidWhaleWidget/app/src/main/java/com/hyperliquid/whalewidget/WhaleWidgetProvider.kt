package com.hyperliquid.whalewidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews

class WhaleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WhaleSyncWorker.schedulePeriodic(context)
        val cached = WhaleStore(context).loadWidgetSnapshot()
        if (cached != null) {
            updateWidgets(context, appWidgetManager, appWidgetIds, cached)
        } else {
            updateWidgets(context, appWidgetManager, appWidgetIds, buildLoadingSnapshot())
        }
        WhaleSyncWorker.triggerOnce(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        val cached = WhaleStore(context).loadWidgetSnapshot() ?: buildLoadingSnapshot()
        updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId), cached)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            WhaleSyncWorker.triggerOnce(context)
        }
    }

    private fun buildLoadingSnapshot(): WidgetSnapshot {
        val rows = WhaleList.ALL.map {
            WhaleRowData(
                name = it.name,
                address = it.address,
                isError = true,
                sideText = "读不到"
            )
        }
        return WidgetSnapshot(rows = rows, stats = RefreshStats(0L, 0, 0), isPreview = false)
    }

    companion object {
        const val ACTION_REFRESH = "com.hyperliquid.whalewidget.ACTION_REFRESH"

        private val ROW_IDS = intArrayOf(
            R.id.row_0, R.id.row_1, R.id.row_2, R.id.row_3, R.id.row_4, R.id.row_5
        )
        private val DIVIDER_IDS = intArrayOf(
            R.id.div_0, R.id.div_1, R.id.div_2, R.id.div_3, R.id.div_4
        )
        private val COLOR_GREEN = Color.parseColor("#34C759")
        private val COLOR_RED = Color.parseColor("#FF3B30")
        private val COLOR_MUTED = Color.parseColor("#8E8E93")
        private val COLOR_PRIMARY = Color.parseColor("#1C1C1E")

        fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            snapshot: WidgetSnapshot
        ) {
            for (id in appWidgetIds) {
                val options = manager.getAppWidgetOptions(id)
                val maxHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
                // 中号显示前 3 行，大号 / 超大号显示全部 6 行
                val maxRows = when {
                    maxHeightDp >= 260 -> 6
                    maxHeightDp >= 180 -> 4
                    else -> 3
                }
                val views = buildRemoteViews(context, snapshot, maxRows)
                manager.updateAppWidget(id, views)
            }
        }

        private fun buildRemoteViews(
            context: Context,
            snapshot: WidgetSnapshot,
            maxRows: Int
        ): RemoteViews {
            val root = RemoteViews(context.packageName, R.layout.widget_whale)

            val statsText = if (snapshot.stats.lastUpdatedMs > 0L) {
                val hm = Formatters.formatTimeHm(snapshot.stats.lastUpdatedMs)
                val gap = Formatters.formatGapMinutes(snapshot.stats.maxGapMinutes24h)
                "$hm · 24h ${snapshot.stats.count24h}次 最长$gap"
            } else {
                "等待读取…"
            }
            root.setTextViewText(R.id.tv_meta, statsText)

            // 点击标题栏可手动刷新
            val refreshIntent = Intent(context, WhaleWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                0,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            root.setOnClickPendingIntent(R.id.header_bar, refreshPi)

            val rowsToShow = snapshot.rows.take(maxRows)
            for (i in 0 until 6) {
                val rowId = ROW_IDS[i]
                if (i >= rowsToShow.size) {
                    root.setViewVisibility(rowId, View.GONE)
                    if (i < DIVIDER_IDS.size) root.setViewVisibility(DIVIDER_IDS[i], View.GONE)
                    continue
                }
                root.setViewVisibility(rowId, View.VISIBLE)
                if (i < DIVIDER_IDS.size) {
                    val showDiv = i < rowsToShow.lastIndex
                    root.setViewVisibility(DIVIDER_IDS[i], if (showDiv) View.VISIBLE else View.GONE)
                }

                val item = rowsToShow[i]
                bindRow(root, context, i, item)
            }
            return root
        }

        private fun bindRow(root: RemoteViews, context: Context, index: Int, item: WhaleRowData) {
            val pkg = context.packageName
            val nameId = context.resources.getIdentifier("tv_name_$index", "id", pkg)
            val badgeId = context.resources.getIdentifier("tv_badge_$index", "id", pkg)
            val subId = context.resources.getIdentifier("tv_sub_$index", "id", pkg)
            val chartId = context.resources.getIdentifier("iv_chart_$index", "id", pkg)
            val liqId = context.resources.getIdentifier("tv_liq_$index", "id", pkg)
            val pnlId = context.resources.getIdentifier("tv_pnl_$index", "id", pkg)

            root.setTextViewText(nameId, item.name)
            root.setTextColor(nameId, COLOR_PRIMARY)

            // 名字旁边显示 24 小时变动（加仓/减仓/清仓/反手、补钱/抽钱、转入/转出）
            val badgeText = item.eventBadges.take(2).joinToString(" ") { it.label }
            if (badgeText.isNotEmpty()) {
                root.setViewVisibility(badgeId, View.VISIBLE)
                root.setTextViewText(badgeId, badgeText)
            } else {
                root.setViewVisibility(badgeId, View.GONE)
            }

            when {
                item.isError -> {
                    root.setTextViewText(subId, "读不到")
                    root.setTextColor(subId, COLOR_MUTED)
                    root.setTextViewText(liqId, "读不到")
                    root.setTextColor(liqId, COLOR_MUTED)
                    root.setTextViewText(pnlId, "—")
                    root.setTextColor(pnlId, COLOR_MUTED)
                }
                item.isEmpty -> {
                    root.setTextViewText(subId, "空仓")
                    root.setTextColor(subId, COLOR_MUTED)
                    root.setTextViewText(liqId, "—")
                    root.setTextColor(liqId, COLOR_MUTED)
                    root.setTextViewText(pnlId, "$0")
                    root.setTextColor(pnlId, COLOR_MUTED)
                }
                else -> {
                    root.setTextViewText(subId, "${item.sideText} ${Formatters.formatUsdShort(item.positionValueUsd)}")
                    root.setTextColor(subId, COLOR_MUTED)

                    root.setTextViewText(liqId, Formatters.formatLiqPct(item.liqDistancePct))
                    val liqColor = if ((item.liqDistancePct ?: 99.0) <= 5.0) COLOR_RED else COLOR_PRIMARY
                    root.setTextColor(liqId, liqColor)

                    val pnlText = Formatters.formatUsdShort(item.unrealizedPnlUsd, signed = true)
                    root.setTextViewText(pnlId, pnlText)
                    root.setTextColor(pnlId, if (item.unrealizedPnlUsd >= 0) COLOR_GREEN else COLOR_RED)
                }
            }

            // 超轻量 Path 折线 Bitmap（赚绿、亏红、跨零保留虚线）
            val spark = SparklineRenderer.render(
                values = item.pnlSeries7d,
                isProfit = item.isProfit,
                widthPx = 168,
                heightPx = 48
            )
            root.setImageViewBitmap(chartId, spark)
        }
    }
}
