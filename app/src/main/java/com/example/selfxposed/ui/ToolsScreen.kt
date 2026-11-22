package com.example.selfxposed.ui

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.example.selfxposed.Features
import com.example.selfxposed.TargetFiles
import com.example.selfxposed.WorkMode

/** 小工具页：按分组摆放的宫格，工具多了往下排。 */
class ToolsScreen(private val host: ScreenHost) {
    private val ui get() = host.ui
    private val repo get() = host.repo

    fun render(into: LinearLayout) {
        into.addView(ui.sectionTitle("小工具"))
        into.addView(ui.hint("这些工具按应用开启；开启后还需要在 LSPosed 作用域里勾选对应应用，模块才会注入。"))

        val targets = repo.targets()
        val canRoot = WorkMode.canUseRoot(ui.activity)

        // 状态只用缓存算；没读到的先在后台补读，读完刷新一次
        val missing = if (canRoot) targets.filter { TargetFiles.peek(it) == null && !TargetFiles.failedRecently(it) } else emptyList()
        if (missing.isNotEmpty()) {
            into.addView(ui.hint("正在读取各应用状态…"))
            Thread {
                missing.forEach { pkg ->
                    try {
                        TargetFiles.load(pkg, force = true)
                    } catch (_: Throwable) {
                    }
                }
                ui.activity.runOnUiThread {
                    if (!ui.activity.isFinishing && !ui.activity.isDestroyed) host.refresh()
                }
            }.start()
        }

        fun statusOf(feature: String): String {
            if (targets.isEmpty()) return "还没有目标应用"
            if (!canRoot) return "需要 Root / Shizuku 模式"
            if (missing.isNotEmpty()) return "读取中…"
            val on = targets.count { TargetFiles.peek(it)?.isOn(feature) == true }
            return if (on > 0) "已开启 $on 个" else "未开启"
        }

        // ---- 文字处理 ----
        group(into, "文字处理")
        grid(into, listOf(
            Tool("自由复制", statusOf(Features.COPY), "⧉") {
                host.openToolTargets(Features.COPY, "自由复制", "勾选后，这些应用里原本不能选中的文字就可以长按选中复制。\n还需要在 LSPosed 作用域里勾选对应应用，模块才会注入。")
            }
        ))

        // ---- 界面与操作 ----
        group(into, "界面与操作")
        grid(into, listOf(
            Tool("滚轮滚动", statusOf(Features.SCROLL), "⇅") {
                host.openToolTargets(Features.SCROLL, "滚轮滚动", "勾选后，鼠标滚轮可以让这些应用的内容上下滚动。\n还需要在 LSPosed 作用域里勾选对应应用，模块才会注入。")
            }
        ))
    }

    private data class Tool(
        val title: String,
        val status: String,
        val symbol: String,
        val onClick: () -> Unit
    )

    private fun group(into: LinearLayout, title: String) {
        into.addView(ui.label(title, 11, Palette.muted, true).apply {
            setPadding(ui.dp(2), ui.dp(6), 0, ui.dp(6))
        })
    }

    /** 两列宫格：奇数个时补一个空白占位，保证最后一行对齐。 */
    private fun grid(into: LinearLayout, tools: List<Tool>) {
        tools.chunked(2).forEach { pair ->
            val row = LinearLayout(ui.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            pair.forEachIndexed { index, tool ->
                row.addView(
                    cell(tool),
                    LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (index == 0) rightMargin = ui.dp(5)
                    }
                )
            }
            if (pair.size == 1) {
                row.addView(View(ui.activity), LinearLayout.LayoutParams(0, 1, 1f).apply {
                    leftMargin = ui.dp(5)
                })
            }
            into.addView(row)
            into.addView(ui.space(10))
        }
    }

    private fun cell(tool: Tool): View {
        val cell = LinearLayout(ui.activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dp(10), ui.dp(14), ui.dp(10), ui.dp(14))
            minimumHeight = ui.dp(92)
            background = ui.rounded(Palette.surface, 16)
            isClickable = true
            setOnClickListener { tool.onClick() }
        }
        val badge = android.widget.TextView(ui.activity).apply {
            text = tool.symbol
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Palette.accent)
            background = ui.rounded(Palette.accentSoft, 12)
        }
        cell.addView(badge, LinearLayout.LayoutParams(ui.dp(32), ui.dp(32)))
        cell.addView(ui.label(tool.title, 12, Palette.ink, true).apply {
            setPadding(0, ui.dp(8), 0, 0)
        })
        cell.addView(ui.label(tool.status, 10, Palette.muted, false).apply {
            setPadding(0, ui.dp(2), 0, 0)
        })
        return cell
    }
}
