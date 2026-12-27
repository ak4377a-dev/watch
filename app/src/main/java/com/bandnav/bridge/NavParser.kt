package com.bandnav.bridge

data class ParsedNav(
    val sourceLabel: String,
    val arrow: String,
    val primaryLine: String,
    val secondaryLine: String?,
    val distanceMeters: Int?,
    val maneuverSignature: String
) {
    fun formatBody(): String {
        return buildString {
            append(arrow)
            append("\n")
            append(primaryLine)
            if (!secondaryLine.isNullOrBlank()) {
                append("\n")
                append(secondaryLine)
            }
        }
    }
}

object NavParser {

    private val navKeywords = listOf(
        "左转", "右转", "直行", "掉头", "调头", "靠左", "靠右",
        "左前", "右前", "左后", "右后", "环岛", "出口", "入口",
        "进入", "前方", "米后", "公里后", "目的地", "到达", "终点",
        "导航中", "剩余", "红绿灯", "斑马线", "天桥", "地下通道", "辅路", "主路",
        "沿当前", "驶入", "转弯", "步行", "骑行", "驾车"
    )

    private val ignorePhrases = listOf(
        "正在后台定位",
        "后台持续定位",
        "正在运行",
        "点击返回",
        "领红包",
        "优惠券",
        "签到",
        "打车优惠",
        "正在播放",
        "充电中"
    )

    private val distanceRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*(公里|千米|km|KM|米|m|M)")

    fun parse(
        pkg: String,
        rawLines: List<String>,
        allowRawFallback: Boolean
    ): ParsedNav? {
        val cleaned = rawLines
            .flatMap { it.split("\n", "|", "｜") }
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotEmpty() && !isTechnicalNoise(it) }
            .distinct()

        if (cleaned.isEmpty()) return null

        val joined = cleaned.joinToString(" ")

        if (ignorePhrases.any { joined.contains(it) } && !hasStrongNavSignal(joined)) {
            return null
        }

        val isNav = hasStrongNavSignal(joined)
        if (!isNav && !allowRawFallback) {
            return null
        }

        val arrow = detectArrow(joined)
        val distanceMeters = extractDistanceMeters(joined)

        val meaningful = cleaned.filterNot { line ->
            line == "高德地图" || line == "百度地图" || line == "腾讯地图" ||
                line == "正在导航" || line == "导航中" || line == "结束导航" || line == "退出导航"
        }.ifEmpty { cleaned }

        // Rank lines so turn/distance prompts appear first (crucial when extras contain extra metadata)
        val ranked = meaningful.sortedByDescending { scoreLine(it) }

        val primary = ranked.firstOrNull()?.take(36) ?: return null
        val secondary = ranked.drop(1).firstOrNull { it != primary }?.take(36)

        val signatureBase = (primary + " " + (secondary ?: ""))
            .replace(distanceRegex, "")
            .replace(Regex("\\d+"), "")
            .replace(Regex("[约大约还有剩分钟小时到达]"), "")
            .trim()
        val signature = "$arrow|$signatureBase"

        return ParsedNav(
            sourceLabel = Prefs.appLabel(pkg),
            arrow = arrow,
            primaryLine = primary,
            secondaryLine = secondary,
            distanceMeters = distanceMeters,
            maneuverSignature = signature
        )
    }

    fun hasStrongNavSignal(text: String): Boolean {
        if (distanceRegex.containsMatchIn(text)) return true
        return navKeywords.any { text.contains(it) }
    }

    private fun scoreLine(line: String): Int {
        var score = 0
        if (distanceRegex.containsMatchIn(line)) score += 5
        if (listOf("左转", "右转", "掉头", "调头", "直行", "靠左", "靠右", "环岛", "左前", "右前", "出口", "目的地", "终点").any { line.contains(it) }) {
            score += 6
        }
        if (listOf("进入", "沿", "路", "街", "道", "桥", "大道").any { line.contains(it) }) {
            score += 2
        }
        if (line.length in 2..24) score += 1
        return score
    }

    private fun isTechnicalNoise(s: String): Boolean {
        if (s.length > 120) return true
        if (s.startsWith("http://") || s.startsWith("https://")) return true
        if (s.startsWith("com.") || s.startsWith("android.") || s.startsWith("vivo.")) return true
        if (Regex("^#[0-9a-fA-F]{6,8}$").matches(s)) return true
        if (Regex("^[0-9a-fA-F-]{16,}$").matches(s)) return true
        if (Regex("^[a-zA-Z0-9_./:-]+$").matches(s) && !distanceRegex.containsMatchIn(s)) return true
        return false
    }

    private fun detectArrow(text: String): String {
        return when {
            text.contains("掉头") || text.contains("调头") -> "↺"
            text.contains("左后") -> "↙"
            text.contains("右后") -> "↘"
            text.contains("左前") || text.contains("稍向左") || text.contains("靠左") -> "↖"
            text.contains("右前") || text.contains("稍向右") || text.contains("靠右") -> "↗"
            text.contains("左转") || text.contains("向左") -> "←"
            text.contains("右转") || text.contains("向右") -> "→"
            text.contains("环岛") -> "⟳"
            text.contains("到达") || text.contains("终点") || text.contains("目的地") -> "⚑"
            text.contains("直行") || text.contains("继续沿") || text.contains("沿") -> "↑"
            else -> "➤"
        }
    }

    private fun extractDistanceMeters(text: String): Int? {
        val match = distanceRegex.find(text) ?: return null
        val num = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].lowercase()
        return when (unit) {
            "公里", "千米", "km" -> (num * 1000).toInt()
            else -> num.toInt()
        }
    }
}
