package com.hyperliquid.whalewidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class WhaleSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val store = WhaleStore(applicationContext)
        val nowMs = System.currentTimeMillis()
        val rows = WhaleList.ALL.map { whale ->
            fetchSingleWhale(whale, store, nowMs)
        }

        // 排序：离强平最近的排第一；空仓与读取失败排在最后
        val sorted = rows.sortedWith(
            compareBy<WhaleRowData> {
                when {
                    it.isError -> 2
                    it.isEmpty || it.liqDistancePct == null -> 1
                    else -> 0
                }
            }.thenBy { it.liqDistancePct ?: Double.MAX_VALUE }
        )

        val stats = store.recordRefresh(nowMs)
        val snapshot = WidgetSnapshot(rows = sorted, stats = stats, isPreview = false)
        store.saveWidgetSnapshot(snapshot)

        val manager = AppWidgetManager.getInstance(applicationContext)
        val ids = manager.getAppWidgetIds(ComponentName(applicationContext, WhaleWidgetProvider::class.java))
        WhaleWidgetProvider.updateWidgets(applicationContext, manager, ids, snapshot)
        Result.success()
    }

    private fun fetchSingleWhale(
        whale: WhaleConfig,
        store: WhaleStore,
        nowMs: Long
    ): WhaleRowData {
        return try {
            val state = HyperliquidApi.fetchClearinghouseState(whale.address)
            val curve7d = runCatching { HyperliquidApi.fetchPnlCurve7d(whale.address) }.getOrDefault(emptyList())
            val posEvents = store.diffAndStorePositionEvent(whale.address, state.snapshot, nowMs)
            val ledgerEvents = runCatching { HyperliquidApi.fetchLedgerEvents24h(whale.address, nowMs) }.getOrDefault(emptyList())
            val mergedEvents = (posEvents + ledgerEvents)
                .sortedByDescending { it.timestampMs }
                .take(3)

            WhaleRowData(
                name = whale.name,
                address = whale.address,
                isError = false,
                isEmpty = state.isEmpty,
                sideText = state.sideText,
                positionValueUsd = state.totalNotionalUsd,
                unrealizedPnlUsd = state.totalUnrealizedPnlUsd,
                liqDistancePct = state.minLiqDistancePct,
                pnlSeries7d = curve7d,
                eventBadges = mergedEvents,
                snapshot = state.snapshot
            )
        } catch (_: Exception) {
            WhaleRowData(
                name = whale.name,
                address = whale.address,
                isError = true,
                isEmpty = false,
                sideText = "读不到",
                eventBadges = store.getPositionEvents24h(whale.address, nowMs)
            )
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "whale_widget_periodic_sync"

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<WhaleSyncWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        fun triggerOnce(context: Context) {
            val req = OneTimeWorkRequestBuilder<WhaleSyncWorker>().build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
