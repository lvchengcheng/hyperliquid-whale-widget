package com.hyperliquid.whalewidget

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * App 主界面：
 * - 「示例预览」按钮可随时查看有仓位时的苹果「股市」样式
 * - 「立即刷新真实数据」会触发后台 WorkManager 刷新桌面小组件
 * （注：桌面小组件本身永远只显示真实数据，读不到就写「读不到」）
 */
class MainActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var metaView: TextView
    private var showingPreview = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WhaleSyncWorker.schedulePeriodic(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F2F2F7"))
            setPadding(32, 48, 32, 32)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 24)
        }
        val btnPreview = Button(this).apply {
            text = "示例预览"
            setOnClickListener {
                showingPreview = true
                renderSnapshot(SamplePreviewData.build())
            }
        }
        val btnReal = Button(this).apply {
            text = "刷新真实数据"
            setOnClickListener {
                showingPreview = false
                WhaleSyncWorker.triggerOnce(this@MainActivity)
                val cached = WhaleStore(this@MainActivity).loadWidgetSnapshot()
                if (cached != null) renderSnapshot(cached)
            }
        }
        btnRow.addView(btnPreview)
        btnRow.addView(btnReal)
        root.addView(btnRow)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(28, 24, 28, 24)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 12)
        }
        val title = TextView(this).apply {
            text = "Hyperliquid 大户"
            textSize = 15f
            setTextColor(Color.parseColor("#1C1C1E"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        metaView = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#8E8E93"))
        }
        header.addView(title)
        header.addView(metaView)
        card.addView(header)

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        card.addView(listContainer)

        val scroll = ScrollView(this).apply { addView(card) }
        root.addView(scroll)
        setContentView(root)

        renderSnapshot(SamplePreviewData.build())
    }

    private fun renderSnapshot(snapshot: WidgetSnapshot) {
        val tag = if (snapshot.isPreview) "示例预览 · " else ""
        val hm = Formatters.formatTimeHm(snapshot.stats.lastUpdatedMs)
        val gap = Formatters.formatGapMinutes(snapshot.stats.maxGapMinutes24h)
        metaView.text = "${tag}$hm · 24h ${snapshot.stats.count24h}次 最长$gap"

        listContainer.removeAllViews()
        snapshot.rows.forEachIndexed { idx, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 16, 0, 16)
            }

            val left = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.35f)
            }
            val topLine = TextView(this).apply {
                val badges = item.eventBadges.take(2).joinToString(" ") { it.label }
                text = if (badges.isNotEmpty()) "${item.name}  $badges" else item.name
                textSize = 13f
                setTextColor(Color.parseColor("#1C1C1E"))
            }
            val subLine = TextView(this).apply {
                text = when {
                    item.isError -> "读不到"
                    item.isEmpty -> "空仓"
                    else -> "${item.sideText} ${Formatters.formatUsdShort(item.positionValueUsd)}"
                }
                textSize = 11f
                setTextColor(Color.parseColor("#8E8E93"))
            }
            left.addView(topLine)
            left.addView(subLine)

            val chart = ImageView(this).apply {
                val bmp = SparklineRenderer.render(item.pnlSeries7d, item.isProfit)
                setImageBitmap(bmp)
                layoutParams = LinearLayout.LayoutParams(0, 72, 1f).apply {
                    marginStart = 12
                    marginEnd = 12
                }
                scaleType = ImageView.ScaleType.FIT_CENTER
            }

            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
            }
            val liq = TextView(this).apply {
                text = if (item.isError) "读不到" else Formatters.formatLiqPct(item.liqDistancePct)
                textSize = 13f
                setTextColor(if ((item.liqDistancePct ?: 99.0) <= 5.0) Color.parseColor("#FF3B30") else Color.parseColor("#1C1C1E"))
            }
            val pnl = TextView(this).apply {
                text = if (item.isError) "—" else Formatters.formatUsdShort(item.unrealizedPnlUsd, signed = true)
                textSize = 11f
                setTextColor(if (item.unrealizedPnlUsd >= 0) Color.parseColor("#34C759") else Color.parseColor("#FF3B30"))
            }
            right.addView(liq)
            right.addView(pnl)

            row.addView(left)
            row.addView(chart)
            row.addView(right)
            listContainer.addView(row)

            if (idx < snapshot.rows.lastIndex) {
                val div = View(this).apply {
                    setBackgroundColor(Color.parseColor("#E5E5EA"))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                }
                listContainer.addView(div)
            }
        }
    }
}
