package com.example.selfxposed.ui

import android.view.Gravity
import android.widget.LinearLayout
import com.example.selfxposed.Features
import com.example.selfxposed.LsposedScope
import com.example.selfxposed.RollerConfig
import com.example.selfxposed.TargetFiles
import com.example.selfxposed.WorkMode

/** 小工具的目标应用选择页：勾选需要开启某个工具的应用。
 *
 * 不同工具只差一个 features.conf 里的 key（[feature]）和文案，所以共用这一页。
 */
class ToolTargetsScreen(
    private val host: ScreenHost,
    private val feature: String,
    private val title: String,
    private val hint: String
) {
    private val ui get() = host.ui
    private val repo get() = host.repo

    companion object {
        /** 目标应用里框选出来的阅读区高度（dp），0 = 没框选。 */
        @Volatile
        var pickedViewport = 0

        @Volatile
        var pickedLoaded = false

        /** 重新进入选择页时重读框选值（可能在目标应用里刚框过）。 */
        fun resetPicked() {
            pickedLoaded = false
        }
    }

    fun render(into: LinearLayout) {
        into.addView(ui.backRow("‹  小工具") { host.openTools() })
        into.addView(ui.sectionTitle(title))
        into.addView(ui.hint(hint))

        if (!WorkMode.canUseRoot(ui.activity)) {
            into.addView(ui.lockedCard(title, "需要读写目标应用的配置", tag = "需要 Root / Shizuku 模式"))
            return
        }

        val targets = repo.targets()
        if (targets.isEmpty()) {
            into.addView(ui.hint("还没有目标应用。"))
            into.addView(ui.actionCard("添加目标应用", "从已安装应用里选择") { host.openPicker() })
            return
        }

        // 状态没读到先补读一次，读完刷新；读失败过的直接用当前缓存渲染，避免停在占位
        val toLoad = targets.filter { TargetFiles.peek(it) == null && !TargetFiles.failedRecently(it) }
        if (toLoad.isNotEmpty()) {
            into.addView(ui.hint("正在读取各应用状态…"))
            Thread {
                toLoad.forEach { pkg ->
                    try {
                        TargetFiles.load(pkg, force = true)
                    } catch (_: Throwable) {
                    }
                }
                ui.activity.runOnUiThread {
                    if (!ui.activity.isFinishing && !ui.activity.isDestroyed) host.refresh()
                }
            }.start()
            return
        }

        val checked = HashMap<String, Boolean>()
        targets.forEach { pkg ->
            checked[pkg] = TargetFiles.peek(pkg)?.isOn(feature) == true
        }

        // 滚轮滚动的参数（对勾选的应用统一生效），取模块里记住的默认值
        val isScroll = feature == Features.SCROLL
        val localRoller = RollerConfig.loadLocal(ui.activity)
        var stepDivisor = localRoller.stepDivisor
        var fling = localRoller.fling
        var novel = localRoller.novel
        var ball = localRoller.ball
        val offsetDp = localRoller.offsetDp
        // 输入框在设置区创建，保存时读它的值（设置区在保存按钮下方）
        var offsetEdit: android.widget.EditText? = null
        var viewportEdit: android.widget.EditText? = null
        var viewportBox: android.widget.CheckBox? = null

        // 阅读区：优先用目标应用里框选的高度；没框过再按屏幕估。
        val isScrollTool = feature == Features.SCROLL
        if (isScrollTool && !pickedLoaded && targets.isNotEmpty()) {
            Thread {
                pickedViewport = targets.firstNotNullOfOrNull { RollerConfig.readRemote(it) }?.viewportDp ?: 0
                pickedLoaded = true
                ui.activity.runOnUiThread {
                    if (!ui.activity.isFinishing && !ui.activity.isDestroyed) host.refresh()
                }
            }.start()
        }

        // 微调的有效范围（dp）：按屏幕高度估算一屏，行高按 24dp 估。
        // 负数最多到一行（再小就滚不动了），正数最多到「留一行」为止。
        val screenDp = (ui.activity.resources.displayMetrics.heightPixels /
            ui.activity.resources.displayMetrics.density).toInt()
        val estimatedViewportDp = (screenDp - 48).coerceAtLeast(120)
        val lineDp = 24

        targets.forEach { pkg ->
            val scope = LsposedScope.cached(pkg)
            val label = repo.label(pkg)
            val sub = buildString {
                append(pkg)
                if (scope == false) append(" · 作用域未勾选")
            }
            val row = LinearLayout(ui.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ui.dp(6), 0, ui.dp(6))
            }
            val placeholder = ui.activity.resources.getDrawable(android.R.drawable.sym_def_app_icon, null)
            val icon = ui.icon(repo.icon(pkg) ?: placeholder, 32).apply {
                (layoutParams as LinearLayout.LayoutParams).rightMargin = ui.dp(10)
            }
            row.addView(icon)

            val info = LinearLayout(ui.activity).apply {
                orientation = LinearLayout.VERTICAL
            }
            info.addView(ui.label(label, 14, Palette.ink, true))
            info.addView(ui.label(sub, 10, if (scope == false) Palette.danger else Palette.muted, false).apply {
                setPadding(0, ui.dp(2), 0, 0)
            })
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))

            val box = android.widget.CheckBox(ui.activity).apply {
                isChecked = checked[pkg] == true
                setOnCheckedChangeListener { _, value -> checked[pkg] = value }
            }
            row.addView(box, LinearLayout.LayoutParams(-2, -2))
            row.setOnClickListener { box.toggle() }

            into.addView(ui.card().apply { addView(row) })
        }

        into.addView(ui.actionCard("保存", "写入勾选结果") {
            var offset = offsetDp
            var viewport = 0
            if (isScroll) {
                val custom = viewportBox?.isChecked == true
                if (custom) {
                    val v = viewportEdit?.text?.toString()?.trim()?.toIntOrNull()
                    if (v == null || v < 200 || v > 2000) {
                        host.toast("视口高度请填 200 ~ 2000 dp")
                        return@actionCard
                    }
                    viewport = v
                }
                val effectiveViewport = when {
                    custom -> viewport
                    pickedViewport > 0 -> pickedViewport
                    else -> estimatedViewportDp
                }
                val rangeMin = -lineDp
                val rangeMax = (effectiveViewport - lineDp * 2).coerceAtLeast(rangeMin)

                val raw = offsetEdit?.text?.toString()?.trim()?.toIntOrNull()
                if (raw == null) {
                    host.toast("微调要填整数，比如 30 或 -20")
                    return@actionCard
                }
                if (raw < rangeMin || raw > rangeMax) {
                    host.toast("超出限制：当前可填 $rangeMin ~ $rangeMax dp")
                    return@actionCard
                }
                offset = raw
            }
            val scroll = if (isScroll) RollerConfig.Config(stepDivisor, fling, novel, offset, viewport, ball) else null
            save(targets, checked, scroll)
        })
        into.addView(ui.actionCard("添加目标应用", "从已安装应用里选择") { host.openPicker() })

        if (isScroll) {
            into.addView(ui.label("滚动距离", 13, Palette.ink, true).apply {
                setPadding(ui.dp(2), ui.dp(10), 0, ui.dp(6))
            })
            val row = LinearLayout(ui.activity).apply { orientation = LinearLayout.HORIZONTAL }
            val chips = ArrayList<Pair<Int, android.widget.TextView>>()
            fun paintChips() = chips.forEach { (divisor, chip) ->
                val on = divisor == stepDivisor
                chip.setTextColor(if (on) android.graphics.Color.WHITE else Palette.ink)
                chip.background = ui.rounded(if (on) Palette.accent else Palette.surfaceMuted, 14)
            }
            listOf(8 to "1/8 屏", 6 to "1/6 屏", 4 to "1/4 屏", 2 to "1/2 屏").forEach { (divisor, text) ->
                val chip = ui.chip(text, Palette.ink, Palette.surfaceMuted).apply { isClickable = true }
                chip.setOnClickListener {
                    stepDivisor = divisor
                    paintChips()
                }
                chips.add(divisor to chip)
                row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = ui.dp(6) })
            }
            into.addView(row)
            paintChips()

            into.addView(ui.card().apply {
                val inertiaRow = LinearLayout(ui.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                inertiaRow.addView(
                    ui.label("惯性滑动", 14, Palette.ink, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                inertiaRow.addView(ui.statusChip(fling) { checked ->
                    fling = checked
                    true
                }, LinearLayout.LayoutParams(-2, -2))
                addView(inertiaRow)
                addView(ui.label("关：滚一格走一段就停；开：抬手后继续滑。", 11, Palette.muted, false).apply {
                    setPadding(0, ui.dp(6), 0, 0)
                })
            })

            into.addView(ui.card().apply {
                val novelRow = LinearLayout(ui.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                novelRow.addView(
                    ui.label("小说模式", 14, Palette.ink, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                novelRow.addView(ui.statusChip(novel) { checked ->
                    novel = checked
                    true
                }, LinearLayout.LayoutParams(-2, -2))
                addView(novelRow)
                addView(ui.label("开：滚一格翻一屏，原来最后一行的内容移到最上面，方便接着看；忽略上面的滚动距离。", 11, Palette.muted, false).apply {
                    setPadding(0, ui.dp(6), 0, 0)
                })

                val offsetRow = LinearLayout(ui.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, ui.dp(12), 0, 0)
                }
                offsetRow.addView(
                    ui.label("微调（dp）", 13, Palette.ink, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                val edit = android.widget.EditText(ui.activity).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                        android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                    setText(offsetDp.toString())
                    textSize = 13f
                    isSingleLine = true
                    filters = arrayOf(
                        android.text.InputFilter.LengthFilter(4),
                        android.text.InputFilter { source, _, _, dest, _, _ ->
                            // 只允许数字和开头的负号
                            val text = source.toString()
                            if (text.isEmpty()) null
                            else if (text.all { it.isDigit() }) null
                            else if (text == "-") null
                            else ""
                        }
                    )
                    setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
                    background = ui.rounded(Palette.surfaceMuted, 10)
                }
                offsetEdit = edit
                offsetRow.addView(edit, LinearLayout.LayoutParams(ui.dp(84), -2))
                addView(offsetRow)
                addView(ui.label("每 1 dp = 少滚 1 dp；负数 = 多滚。\n可填范围按阅读区高度算：框选过就用框高，没框过按屏幕估。", 11, Palette.muted, false).apply {
                    setPadding(0, ui.dp(6), 0, 0)
                })
            })

            // 框选悬浮球开关
            into.addView(ui.card().apply {
                val row = LinearLayout(ui.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(
                    ui.label("框选悬浮球", 14, Palette.ink, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                row.addView(ui.statusChip(ball) { checked ->
                    ball = checked
                    true
                }, LinearLayout.LayoutParams(-2, -2))
                addView(row)
                addView(ui.label("关掉后目标应用里不再显示绿色「框」球；重新打开并重启目标应用才会回来。", 11, Palette.muted, false).apply {
                    setPadding(0, ui.dp(6), 0, 0)
                })
            })

            // 阅读区高度：优先用目标应用里框选的值
            into.addView(ui.card().apply {
                val headRow = LinearLayout(ui.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                headRow.addView(
                    ui.label("阅读区高度", 14, Palette.ink, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                addView(headRow)
                addView(ui.label(
                    if (pickedViewport > 0) "当前框选：${pickedViewport}dp" else "当前：未框选（按屏幕估算 ${estimatedViewportDp}dp）",
                    12, if (pickedViewport > 0) Palette.success else Palette.muted, false
                ).apply { setPadding(0, ui.dp(6), 0, 0) })
                addView(ui.label(
                    "在目标应用里点绿色「框」球，拖矩形上下边调高度，再点「确定」；回到这里会自动读到。",
                    11, Palette.muted, false
                ).apply { setPadding(0, ui.dp(6), 0, 0) })
                if (pickedViewport > 0) {
                    val clear = ui.chip("清除框选", Palette.danger, Palette.warningSoft).apply {
                        isClickable = true
                        setOnClickListener { clearViewport(targets) }
                    }
                    addView(clear, LinearLayout.LayoutParams(-2, -2).apply { topMargin = ui.dp(8) })
                }
            })

            // 自定义视口高度（可选）：不想用框选时手动填
            into.addView(ui.card().apply {
                val boxRow = LinearLayout(ui.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                boxRow.addView(
                    ui.label("自定义视口高度", 14, Palette.ink, true),
                    LinearLayout.LayoutParams(0, -2, 1f)
                )
                val box = android.widget.CheckBox(ui.activity).apply {
                    isChecked = localRoller.viewportDp > 0
                }
                viewportBox = box
                boxRow.addView(box, LinearLayout.LayoutParams(-2, -2))
                addView(boxRow)

                val edit = android.widget.EditText(ui.activity).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setText((if (localRoller.viewportDp > 0) localRoller.viewportDp else estimatedViewportDp).toString())
                    textSize = 13f
                    isSingleLine = true
                    isEnabled = box.isChecked
                    filters = arrayOf(android.text.InputFilter.LengthFilter(4))
                    setPadding(ui.dp(10), ui.dp(6), ui.dp(10), ui.dp(6))
                    background = ui.rounded(Palette.surfaceMuted, 10)
                }
                viewportEdit = edit
                box.setOnCheckedChangeListener { _, checked -> edit.isEnabled = checked }
                addView(edit, LinearLayout.LayoutParams(ui.dp(96), -2).apply {
                    topMargin = ui.dp(8)
                })
                addView(ui.label("填 200 ~ 2000 dp。默认显示值是按屏幕估算的，可以改成实际看书时上下一屏的显示高度。", 11, Palette.muted, false).apply {
                    setPadding(0, ui.dp(6), 0, 0)
                })
            })
        }
    }

    /** 清除所有目标应用的框选高度，回到按屏幕估算。 */
    private fun clearViewport(targets: List<String>) {
        Thread {
            var failed = 0
            targets.forEach { pkg ->
                val current = RollerConfig.readRemote(pkg) ?: return@forEach
                if (!RollerConfig.writeRemote(pkg, current.copy(viewportDp = 0))) failed++
            }
            pickedViewport = 0
            pickedLoaded = true
            ui.activity.runOnUiThread {
                if (ui.activity.isFinishing || ui.activity.isDestroyed) return@runOnUiThread
                host.toast(if (failed == 0) "已清除框选" else "有 $failed 项清除失败")
                host.refresh()
            }
        }.start()
    }

    /** 只写状态有变化的应用，逐条走 root；结束后回小工具页。 */
    private fun save(targets: List<String>, checked: Map<String, Boolean>, scroll: RollerConfig.Config?) {
        val changed = targets.filter { pkg ->
            (TargetFiles.peek(pkg)?.isOn(feature) == true) != (checked[pkg] == true)
        }
        if (changed.isEmpty() && scroll == null) {
            host.toast("没有变化")
            host.openTools()
            return
        }
        Thread {
            var failed = 0
            changed.forEach { pkg ->
                val ok = try {
                    Features.setRemote(pkg, feature, checked[pkg] == true)
                } catch (_: Throwable) {
                    false
                }
                if (!ok) failed++
                TargetFiles.invalidate(pkg)
            }
            if (scroll != null) {
                RollerConfig.saveLocal(ui.activity, scroll)
                targets.filter { checked[it] == true }.forEach { pkg ->
                    if (!RollerConfig.writeRemote(pkg, scroll)) failed++
                }
            }
            ui.activity.runOnUiThread {
                if (ui.activity.isFinishing || ui.activity.isDestroyed) return@runOnUiThread
                if (failed == 0) {
                    host.toast("已保存，重启目标应用生效")
                    host.openTools()
                } else {
                    host.toast("有 $failed 项写入失败，检查 Root / Shizuku 授权")
                    host.refresh()
                }
            }
        }.start()
    }
}
