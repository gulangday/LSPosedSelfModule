package com.example.selfxposed.ui

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.example.selfxposed.PurifyRules
import com.example.selfxposed.TargetFiles
import com.example.selfxposed.WorkMode

/**
 * 净化规则页：从净化页进入，列出这个应用的全部规则。
 *
 * 每张卡片带控件小图（被屏蔽的控件长什么样），点卡片进规则详情，长按删除。
 */
class PurifyRulesScreen(
    private val host: ScreenHost,
    private val pkg: String,
    private val name: String
) {
    private val ui get() = host.ui

    fun render(into: LinearLayout) {
        into.addView(ui.backRow("‹  净化") { host.openPurify(pkg, name) })
        into.addView(ui.sectionTitle("净化规则 · $name"))
        into.addView(ui.label(pkg, 12, Palette.muted, false).apply { setPadding(ui.dp(2), 0, 0, 0) })

        if (!WorkMode.canUseRoot(ui.activity)) {
            into.addView(ui.lockedCard("净化规则", "读写规则需要 Root / Shizuku 模式"))
            return
        }

        val state = TargetFiles.peek(pkg)
        if (state == null) {
            if (TargetFiles.failedRecently(pkg)) {
                into.addView(ui.hint("读取规则失败，请检查 Root / Shizuku 授权。"))
                into.addView(ui.actionCard("重试", "重新读取规则") {
                    TargetFiles.invalidate(pkg)
                    host.refresh()
                })
            } else {
                into.addView(ui.hint("正在读取规则…"))
                TargetFiles.loadAsync(ui.activity, pkg, force = true) { host.refresh() }
            }
            return
        }

        val rules = state.purifyRules.toMutableList()

        val rulesTitle = ui.sectionTitle("规则（${rules.size}）")
        into.addView(rulesTitle)
        val shotSlots = ArrayList<Pair<android.widget.ImageView, String>>()
        val shotTitles = HashMap<String, String>()
        if (rules.isEmpty()) {
            into.addView(ui.hint("还没有规则。回净化页用悬浮球的「点选净化」添加，或从下面导入规则文件。"))
        } else {
            rules.forEach { rule ->
                shotTitles[rule.id] = rule.summary()
                into.addView(ruleCard(rule, rules, shotSlots) { count ->
                    rulesTitle.text = "规则（$count）"
                })
            }
        }
        if (shotSlots.isNotEmpty()) loadShots(shotSlots, shotTitles)

        if (rules.any { it.hits > 0 }) {
            into.addView(ui.actionCard("清空命中数", "只清计数，规则保留") {
                Thread {
                    val ok = PurifyRules.clearHitsRemote(pkg)
                    TargetFiles.invalidate(pkg)
                    ui.activity.runOnUiThread {
                        host.toast(if (ok) "命中数已清空" else "操作失败，检查 Root / Shizuku 授权")
                        if (ok) host.refresh()
                    }
                }.start()
            })
        }

        into.addView(ui.actionCard("导出规则", "导出成文本文件，可备份或分享") {
            host.exportPurifyRules(pkg, name, PurifyRules.exportText(rules))
        })
        into.addView(ui.actionCard("导入规则", "从文本文件追加规则，不覆盖现有的") {
            host.importPurifyRules(pkg, name)
        })

        into.addView(ui.hint(
            "限制：只能处理当前界面里的普通控件。\n" +
                "悬浮窗、WebView 内部、Flutter / Unity 自绘界面里的元素拦不到；\n" +
                "Jetpack Compose 界面整屏其实只有一个控件，也会选到整个屏幕；\n" +
                "点「详情」后最下面一行「候选」只有 1 个，就说明遇到了上面这几种情况；\n" +
                "列表滚动后新加载的控件会在下一次布局变化时重新匹配。"
        ))
    }

    private fun ruleCard(
        rule: PurifyRules.Rule,
        rules: MutableList<PurifyRules.Rule>,
        shotSlots: MutableList<Pair<android.widget.ImageView, String>>,
        onCountChanged: (Int) -> Unit
    ): View {
        val container = ui.card()
        container.addView(ui.label(rule.summary(), 13, Palette.ink, true))

        // 控件小图：先占位，读到图之后再显示；点一下放大
        val shot = android.widget.ImageView(ui.activity).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_START
            adjustViewBounds = true
            visibility = View.GONE
            setBackgroundColor(Palette.surfaceMuted)
            setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2))
            setOnClickListener {
                val image = tag as? android.graphics.Bitmap ?: return@setOnClickListener
                ui.imageDialog(rule.summary(), image)
            }
        }
        container.addView(shot, LinearLayout.LayoutParams(-2, ui.dp(64)).apply {
            topMargin = ui.dp(8)
        })
        shotSlots.add(shot to rule.id)

        val row = LinearLayout(ui.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            ui.label(if (rule.hits > 0) "命中 ${rule.hits} 次" else "未命中", 11, Palette.muted, false),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val chip = ui.statusChip(rule.on) { checked ->
            val index = rules.indexOfFirst { it.id == rule.id }
            if (index >= 0) {
                rules[index] = rules[index].copy(on = checked)
                save(rules, if (checked) "规则已开启" else "规则已关闭")
            }
            true
        }
        row.addView(chip, LinearLayout.LayoutParams(-2, -2))
        container.addView(row)

        // 被黑屏保护拦下时明确写出来，否则只看到"未命中"，分不清是没匹配到还是被跳过
        if (rule.skipped.isNotBlank()) {
            container.addView(ui.chip("⚠ 未生效：${rule.skipped}", Palette.warning, Palette.warningSoft))
            container.addView(ui.label(
                "这条规则匹配到了控件，但目标控件太大，隐藏会让界面空白，所以被拦下了。点击查看详情。",
                10, Palette.muted, false
            ).apply { setPadding(0, ui.dp(4), 0, 0) })
        } else if (!rule.on) {
            container.addView(ui.label("这条规则已关闭，不会生效。", 10, Palette.muted, false).apply {
                setPadding(0, ui.dp(6), 0, 0)
            })
        }

        container.addView(ui.label("点击看详情 · 长按删除", 10, Palette.muted, false).apply {
            setPadding(0, ui.dp(6), 0, 0)
        })
        ui.pressable(
            container,
            { host.openPurifyRule(pkg, name, rule.id) },
            { confirmDelete(rule, rules, container, onCountChanged) }
        )
        return container
    }

    /** 删除 / 清空类操作必须二次确认。 */
    private fun confirmDelete(
        rule: PurifyRules.Rule,
        rules: MutableList<PurifyRules.Rule>,
        card: View,
        onCountChanged: (Int) -> Unit
    ) {
        ui.dialog(
            title = "删除规则",
            message = "确定删除这条规则吗？\n\n" + rule.summary(),
            confirmText = "删除",
            cancelText = "取消",
            onConfirm = {
                rules.removeAll { it.id == rule.id }
                val remaining = rules.size
                save(rules, "已删除规则") {
                    // 只移除这张卡片，不重建整页，避免界面弹一下
                    val parent = card.parent as? android.view.ViewGroup
                    card.animate().alpha(0f).setDuration(180).withEndAction {
                        parent?.removeView(card)
                    }.start()
                    onCountChanged(remaining)
                }
            }
        )
    }

    /** 写规则走后台线程（§4.5 主线程不做 root IO）；快照在主线程取，避免并发改列表。 */
    private fun save(
        rules: List<PurifyRules.Rule>,
        message: String,
        onSaved: (() -> Unit)? = null
    ) {
        // 写之前先去重：同样的规则只留最新一条
        val snapshot = PurifyRules.dedupe(rules.toList())
        Thread {
            val ok = PurifyRules.writeRemote(pkg, snapshot)
            TargetFiles.invalidate(pkg)
            ui.activity.runOnUiThread {
                host.toast(if (ok) message else "写入失败，检查 Root / Shizuku 授权")
                if (ok) onSaved?.invoke()
            }
        }.start()
    }

    /**
     * 读取控件小图并显示。
     *
     * 目标应用的目录模块自己读不到，所以先用 root/Shizuku 把图拷到模块缓存里，
     * 再在本地解码显示。没图的规则保持隐藏，不会留下空白框。
     */
    private fun loadShots(
        slots: List<Pair<android.widget.ImageView, String>>,
        titles: Map<String, String>
    ) {
        val cacheDir = ui.activity.cacheDir
        Thread {
            PurifyRules.syncShots(pkg, cacheDir)
            // 顺手清掉已经不存在的规则留下的图，避免越攒越多
            PurifyRules.pruneShotsRemote(pkg, slots.map { it.second })
            slots.forEach { (view, ruleId) ->
                val file = PurifyRules.localShot(cacheDir, ruleId)
                if (!file.exists() || file.length() == 0L) return@forEach
                val bitmap = try {
                    android.graphics.BitmapFactory.decodeFile(file.absolutePath)
                } catch (_: Throwable) {
                    null
                } ?: return@forEach
                ui.activity.runOnUiThread {
                    view.tag = bitmap
                    view.setImageBitmap(bitmap)
                    view.visibility = View.VISIBLE
                    view.contentDescription = titles[ruleId] ?: ruleId
                }
            }
        }.start()
    }
}
