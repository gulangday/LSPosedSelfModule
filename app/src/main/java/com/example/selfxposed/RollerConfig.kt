package com.example.selfxposed

import android.content.Context
import java.io.File

/**
 * 滚轮滚动的参数：滚动距离（屏幕几分之一）与是否保留惯性。
 *
 * 数据落点沿用 AGENTS §3：hook 要读的数据放目标应用自己的 files 目录，
 * 模块界面通过 root / Shizuku 读写。文件不存在时用默认值。
 */
object RollerConfig {
    const val FILE = "selfxposed_scroll.conf"
    private const val CACHE_TTL_MS = 2_000L

    /** 配置文件里的合法上限（防脏数据），界面层会按屏幕尺寸给出更窄的实际范围。 */
    const val OFFSET_LIMIT_DP = 2000

    data class Config(
        val stepDivisor: Int = 6,
        val fling: Boolean = false,
        val novel: Boolean = false,
        /** 小说模式的微调（dp）：正数少滚，负数多滚。 */
        val offsetDp: Int = 0,
        /** 自定义视口高度（dp）：0 = 按屏幕高度估算。 */
        val viewportDp: Int = 0,
        /** 是否显示框选悬浮球（绿色「框」）。 */
        val ball: Boolean = true
    )

    private data class Entry(val at: Long, val config: Config)

    @Volatile
    private var cache: Entry? = null

    private fun fileOf(context: Context) = File(context.filesDir, FILE)

    private fun parse(text: String): Config {
        var step = 6
        var fling = false
        var novel = false
        var offset = 0
        var viewport = 0
        var ball = true
        text.lines().forEach { line ->
            val index = line.indexOf('=')
            if (index <= 0) return@forEach
            val key = line.substring(0, index).trim()
            val value = line.substring(index + 1).trim()
            when (key) {
                "step" -> value.toIntOrNull()?.let { if (it in 2..16) step = it }
                "fling" -> fling = value == "1"
                "novel" -> novel = value == "1"
                "offset" -> value.toIntOrNull()?.let { offset = it.coerceIn(-OFFSET_LIMIT_DP, OFFSET_LIMIT_DP) }
                "viewport" -> value.toIntOrNull()?.let { viewport = it.coerceIn(0, 5000) }
                "ball" -> ball = value != "0"
            }
        }
        return Config(step, fling, novel, offset, viewport, ball)
    }

    fun text(config: Config): String =
        "step=${config.stepDivisor}\nfling=${if (config.fling) 1 else 0}\n" +
            "novel=${if (config.novel) 1 else 0}\noffset=${config.offsetDp}\nviewport=${config.viewportDp}\n" +
            "ball=${if (config.ball) 1 else 0}\n"

    /** hook 侧读取（目标应用进程），2 秒缓存。 */
    fun load(context: Context): Config {
        val now = System.currentTimeMillis()
        cache?.let { if (now - it.at < CACHE_TTL_MS) return it.config }
        val config = try {
            val file = fileOf(context)
            if (file.exists()) parse(file.readText()) else Config()
        } catch (_: Throwable) {
            Config()
        }
        cache = Entry(now, config)
        return config
    }

    /** 模块界面侧读取某个应用的配置；读不到返回 null。 */
    fun readRemote(pkg: String): Config? = try {
        val out = RootShell.exec("cat /data/data/$pkg/files/$FILE 2>/dev/null")
        if (out.isBlank()) null else parse(out)
    } catch (_: Throwable) {
        null
    }

    /** 模块界面侧写入某个应用的配置。 */
    fun writeRemote(pkg: String, config: Config): Boolean = try {
        val out = RootShell.exec(
            "mkdir -p /data/data/$pkg/files; printf '%s' '" + text(config) + "' > /data/data/$pkg/files/$FILE; " +
                "chown \$(stat -c %u:%g /data/data/$pkg) /data/data/$pkg/files/$FILE; " +
                "chmod 660 /data/data/$pkg/files/$FILE; echo ok"
        )
        out.contains("ok")
    } catch (_: Throwable) {
        false
    }

    /** hook 侧写入（目标应用进程自己写自己的 files 目录）。 */
    fun writeLocal(context: Context, config: Config): Boolean = try {
        val file = fileOf(context)
        file.writeText(text(config))
        cache = null
        true
    } catch (_: Throwable) {
        false
    }

    // ---- 模块界面里的默认值（下次保存时写到各应用） ----

    private const val LOCAL_FILE = "selfxposed_roller_default.conf"

    fun loadLocal(context: Context): Config = try {
        val file = File(context.filesDir, LOCAL_FILE)
        if (file.exists()) parse(file.readText()) else Config()
    } catch (_: Throwable) {
        Config()
    }

    fun saveLocal(context: Context, config: Config) {
        try {
            val file = File(context.filesDir, LOCAL_FILE)
            file.writeText(text(config))
            file.setReadable(true, true)
            file.setWritable(true, true)
        } catch (_: Throwable) {
        }
    }
}
