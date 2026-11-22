package com.example.selfxposed.ui

import android.view.Gravity
import android.widget.LinearLayout
import com.example.selfxposed.Features
import com.example.selfxposed.TargetFiles
import com.example.selfxposed.WorkMode

/**
 * 净化页：每个目标应用一页。
 *
 * 三层开关：主页「模块已启用」→ 本页「净化」→ 单条规则。
 * 规则列表在独立页面（[PurifyRulesScreen]），这里只留开关和入口。
 */
class PurifyScreen(
    private val host: ScreenHost,
    private val pkg: String,
    private val name: String
) {
    private val ui get() = host.ui

    fun render(into: LinearLayout) {
        into.addView(ui.backRow("‹  功能") { host.openFeatures() })
        into.addView(ui.sectionTitle("净化 · $name"))
        into.addView(ui.label(pkg, 12, Palette.muted, false).apply { setPadding(ui.dp(2), 0, 0, 0) })

        // 第一次进页面时 Root / Shizuku 可能还没绑定好，先置灰避免显示假的"未启用"
        if (!WorkMode.canUseRoot(ui.activity)) {
            into.addView(ui.lockedCard(
                "净化",
                "点选隐藏或改写界面上的广告位、横幅、牛皮癣按钮",
                tag = "需要 Root / Shizuku 模式"
            ))
            into.addView(ui.hint("净化要读写目标应用自己的数据目录，请先在设置里切到 Root 或 Shizuku 模式。"))
            return
        }

        // 首帧只读缓存，没读到就让后台去读，不在主线程等 root 命令
        val state = TargetFiles.peek(pkg)
        if (state == null) {
            if (TargetFiles.failedRecently(pkg)) {
                into.addView(ui.hint("读取目标应用状态失败，请检查 Root / Shizuku 授权。"))
                into.addView(ui.actionCard("重试", "重新读取目标应用状态") {
                    TargetFiles.invalidate(pkg)
                    host.refresh()
                })
            } else {
                into.addView(ui.hint("正在读取目标应用状态…"))
                TargetFiles.loadAsync(ui.activity, pkg, force = true) { host.refresh() }
            }
            return
        }
        if (!state.isOn(Features.MASTER)) {
            into.addView(ui.card(Palette.hero).apply {
                elevation = 0f
                addView(ui.label("模块未启用，净化不会生效", 15, Palette.ink, true))
                addView(ui.label(
                    "先在主页把该应用的「模块已启用」打开。",
                    12, Palette.muted, false
                ).apply { setPadding(0, ui.dp(8), 0, 0) })
            })
            into.addView(ui.lockedCard("净化", "点选隐藏或改写界面上的广告位、横幅", tag = "模块未启用"))
            into.addView(ui.actionCard("查看日志", "运行记录与错误信息") { host.openLogs(pkg, name, com.example.selfxposed.ConfigClient.F_PURIFY) })
            return
        }

        // ---- 功能总开关（三层里的第二层）----
        val chip = ui.statusChip(state.isOn(Features.PURIFY)) { checked ->
            host.setFeatureAsync(pkg, Features.PURIFY, checked)
            true
        }
        into.addView(ui.card().apply {
            val row = LinearLayout(ui.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                ui.label("净化", 15, Palette.ink, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(2) })
            addView(row)
            addView(ui.label(
                "点选界面上的控件来隐藏或改写它。规则按应用保存，只影响当前应用。",
                11, Palette.muted, false
            ).apply { setPadding(0, ui.dp(6), 0, 0) })
        })

        // 净化点选需要悬浮球；长按球会关闭它，这里提供开关和恢复入口
        val ballPath = "/data/data/$pkg/files/selfxposed_ball_off"
        val ballChip = ui.statusChip(!state.ballOff) { checked ->
            val command = if (checked) "rm -f $ballPath; echo ok" else "touch $ballPath; echo ok"
            // 先切界面，写入放后台；成功后失效缓存（自增版本），失败刷新回滚
            Thread {
                val out = try {
                    com.example.selfxposed.RootShell.exec(command)
                } catch (_: Throwable) {
                    ""
                }
                val ok = out.contains("ok")
                ui.activity.runOnUiThread {
                    if (ui.activity.isFinishing || ui.activity.isDestroyed) return@runOnUiThread
                    if (ok) {
                        com.example.selfxposed.TargetFiles.invalidate(pkg)
                        host.toast(if (checked) "悬浮球已开启，重启目标应用后显示" else "悬浮球已关闭")
                    } else {
                        host.toast("操作失败，检查 Root / Shizuku 授权")
                        host.refresh()
                    }
                }
            }.start()
            true
        }
        into.addView(ui.card().apply {
            val row = LinearLayout(ui.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(
                ui.label("悬浮球", 15, Palette.ink, true),
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            row.addView(ballChip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = ui.dp(2) })
            addView(row)
            addView(ui.label(
                "点选净化靠它进入；长按悬浮球也会关闭，关闭后在这里重新打开。",
                11, Palette.muted, false
            ).apply { setPadding(0, ui.dp(6), 0, 0) })
        })

        // ---- 规则入口 ----
        into.addView(ui.actionCard(
            "净化规则（${state.purifyRules.size} 条）",
            "查看已屏蔽的控件、开关或删除规则"
        ) { host.openPurifyRules(pkg, name) })

        // ---- 用法 ----
        into.addView(ui.card().apply {
            addView(ui.label("怎么用", 14, Palette.ink, true))
            addView(ui.label(
                "1. 打开目标应用，点悬浮球 →「点选净化」\n" +
                    "2. 点界面上要处理的位置，方框会实时贴住控件\n" +
                    "3. 框不准就用「◀ 更小 / 更大 ▶」换候选控件\n" +
                    "4. 「隐藏」先预览效果，再点一次恢复显示\n" +
                    "5. 「详情」看这个控件的信息（类名、ID、尺寸、占屏比例）\n" +
                    "6. 点「✓ 用它」选动作：隐藏 / 移除 / 改文字 / 改尺寸\n" +
                    "7. 底部工具条右侧「⠿」可拖动，放到顺手的位置\n" +
                    "8. 立刻生效；重启目标应用后长期生效",
                12, Palette.muted, false
            ).apply { setPadding(0, ui.dp(8), 0, 0) })
        })

        into.addView(ui.actionCard("查看日志", "运行记录与错误信息") { host.openLogs(pkg, name, com.example.selfxposed.ConfigClient.F_PURIFY) })
    }
}
