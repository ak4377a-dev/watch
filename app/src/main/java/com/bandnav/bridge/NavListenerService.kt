package com.bandnav.bridge

import android.app.Notification
import android.content.Context
import android.os.BaseBundle
import android.os.Bundle
import android.os.PersistableBundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

class NavListenerService : NotificationListenerService() {

    companion object {
        // Android 16 (API 36) Live Updates constants kept as literals for broad SDK build compatibility
        private const val FLAG_PROMOTED_ONGOING = 0x00040000
        private const val EXTRA_SHORT_CRITICAL_TEXT = "android.shortCriticalText"
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

        private val LIVE_EXTRA_KEY_HINTS = listOf(
            "island", "capsule", "live", "atomic", "promoted", "shortcritical",
            "vivo", "origin", "notification.ops", "navi", "nav_", "focus"
        )

        @Volatile
        private var serviceRef: WeakReference<NavListenerService>? = null

        fun scanActiveNotificationsNow(): String {
            val svc = serviceRef?.get() ?: return "监听服务尚未连接，请先开启「通知使用权」或开关一次权限重新绑定。"
            return svc.dumpActiveNotifications()
        }
    }

    private data class ExtractedPayload(
        val allTexts: List<String>,
        val isLiveOrAtomic: Boolean,
        val liveTagSummary: String,
        val extrasDebugDump: String
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        serviceRef = WeakReference(this)
        NavForwarder.ensureChannel(this)
        LogStore.add("监听服务已连接（支持 Live Updates / 原子通知深度解析）")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        serviceRef = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        if (!Prefs.isEnabled(this)) return

        val notification = sbn.notification ?: return
        val isWatchedMap = Prefs.isMapPackageWatched(this, pkg)
        val liveMode = Prefs.isLiveUpdateAllPkgEnabled(this)

        if (!isWatchedMap && !liveMode) return

        val payload = extractPayload(pkg, notification)

        // If this is NOT a watched map package, only process if it looks like a Live Update / Atomic Notification
        if (!isWatchedMap && !payload.isLiveOrAtomic) {
            return
        }

        val parsed = NavParser.parse(
            pkg = pkg,
            rawLines = payload.allTexts,
            allowRawFallback = isWatchedMap && Prefs.isRawMode(this)
        )

        val verbose = Prefs.isVerboseDump(this)
        val headerTag = buildString {
            append(pkg)
            if (payload.liveTagSummary.isNotEmpty()) {
                append(" [")
                append(payload.liveTagSummary)
                append("]")
            }
        }

        if (parsed == null) {
            // Log ignored watched-map notifications OR any live/atomic notification when verbose is on
            if (isWatchedMap || (verbose && payload.isLiveOrAtomic)) {
                val msg = buildString {
                    append("捕获未触发转发: $headerTag")
                    append("\n提取文本: ${payload.allTexts.joinToString(" | ").ifEmpty { "(空)" }.take(180)}")
                    if (verbose && payload.extrasDebugDump.isNotEmpty()) {
                        append("\nExtras: ${payload.extrasDebugDump}")
                    }
                }
                LogStore.add(msg)
            }
            return
        }

        val decision = DebounceEngine.evaluate(
            nav = parsed,
            cooldownSec = Prefs.getCooldownSec(this)
        )

        if (decision.shouldPush) {
            val body = parsed.formatBody()
            NavForwarder.push(this, parsed.sourceLabel, body)
            val msg = buildString {
                append("已推送 [$headerTag] (${decision.reason})")
                append("\n输出: ${body.replace("\n", " / ")}")
                if (verbose && payload.extrasDebugDump.isNotEmpty()) {
                    append("\nExtras: ${payload.extrasDebugDump}")
                }
            }
            LogStore.add(msg)
        } else {
            LogStore.add(
                "跳过 [$headerTag] (${decision.reason})\n文本: ${payload.allTexts.joinToString(" | ").take(120)}"
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (Prefs.isMapPackageWatched(this, pkg) && (sbn.isOngoing || isPromotedFlag(sbn.notification))) {
            DebounceEngine.reset()
            NavForwarder.cancelActive(this)
            LogStore.add("${Prefs.appLabel(pkg)} 导航/原子通知已结束，状态重置")
        }
    }

    private fun dumpActiveNotifications(): String {
        val list = try {
            activeNotifications
        } catch (t: Throwable) {
            return "扫描失败: ${t.message}"
        }
        if (list.isNullOrEmpty()) {
            return "当前通知栏与原子通知列表中未检测到活跃通知。"
        }

        val sb = StringBuilder()
        sb.append("扫描到 ${list.size} 条活跃通知：\n")
        var matchedCount = 0
        for (sbn in list) {
            val pkg = sbn.packageName ?: continue
            if (pkg == packageName) continue
            val notif = sbn.notification ?: continue
            val payload = extractPayload(pkg, notif)
            val isMap = Prefs.isMapPackageWatched(this, pkg)
            if (isMap || payload.isLiveOrAtomic || sbn.isOngoing) {
                matchedCount++
                sb.append("• $pkg (id=${sbn.id}, ongoing=${sbn.isOngoing}, ${payload.liveTagSummary.ifEmpty { "普通" }})\n")
                sb.append("  文本: ${payload.allTexts.joinToString(" | ").ifEmpty { "(空)" }.take(180)}\n")
                if (payload.extrasDebugDump.isNotEmpty()) {
                    sb.append("  Extras: ${payload.extrasDebugDump}\n")
                }
            }
        }
        if (matchedCount == 0) {
            sb.append("（未发现地图/常驻/Live Updates 通知。如果高德导航正在原子岛显示但此处完全没有 ${Prefs.PKG_AMAP}，说明系统走私有通道屏蔽了监听器）")
        }
        return sb.toString().trim()
    }

    private fun isPromotedFlag(notification: Notification?): Boolean {
        if (notification == null) return false
        return (notification.flags and FLAG_PROMOTED_ONGOING) != 0
    }

    @Suppress("DEPRECATION")
    private fun extractPayload(pkg: String, notification: Notification): ExtractedPayload {
        val texts = LinkedHashSet<String>()
        val debugItems = ArrayList<String>()
        val tags = ArrayList<String>()

        val extras = notification.extras
        var isLiveOrAtomic = false

        if ((notification.flags and FLAG_PROMOTED_ONGOING) != 0) {
            isLiveOrAtomic = true
            tags.add("LiveUpdate")
        }
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            tags.add("Ongoing")
        }

        if (extras != null) {
            // 1. Android 16 Live Updates critical short text (capsule / chip text)
            val shortCritical = extras.getCharSequence(EXTRA_SHORT_CRITICAL_TEXT)?.toString()?.trim()
            if (!shortCritical.isNullOrEmpty()) {
                isLiveOrAtomic = true
                tags.add("ShortCritical")
                texts.add(shortCritical)
            }
            if (extras.getBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, false)) {
                isLiveOrAtomic = true
                tags.add("ReqPromoted")
            }

            // 2. Standard Android notification fields
            val stdKeys = listOf(
                Notification.EXTRA_TITLE,
                Notification.EXTRA_TITLE_BIG,
                Notification.EXTRA_TEXT,
                Notification.EXTRA_BIG_TEXT,
                Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_INFO_TEXT
            )
            for (k in stdKeys) {
                val v = extras.getCharSequence(k)?.toString()?.trim()
                if (!v.isNullOrEmpty()) texts.add(v)
            }
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { line ->
                val v = line?.toString()?.trim()
                if (!v.isNullOrEmpty()) texts.add(v)
            }

            // 3. Deep recursive scan of ALL extras keys (catches vivo 原子通知 / 原子岛 / nested Bundles / JSON)
            for (key in extras.keySet()) {
                val lowerKey = key.lowercase()
                if (LIVE_EXTRA_KEY_HINTS.any { lowerKey.contains(it) }) {
                    isLiveOrAtomic = true
                    if (!tags.contains("AtomicExtra")) tags.add("AtomicExtra")
                }

                val value = try {
                    extras.get(key)
                } catch (_: Throwable) {
                    null
                } ?: continue

                // Record compact key=value for debugging
                val preview = summarizeValue(value)
                if (preview.isNotEmpty() && !key.startsWith("android.icon") && key != "android.largeIcon" && key != "android.picture") {
                    debugItems.add("$key=$preview")
                }

                // Skip known binary/template keys when extracting user-visible text
                if (key == Notification.EXTRA_TEMPLATE || key == "android.appInfo") continue
                extractTextRecursively(value, texts, depth = 0)
            }
        }

        // 4. Custom RemoteViews (some navigation notifications still use custom views)
        val views = listOfNotNull(notification.bigContentView, notification.contentView)
        for (rv in views) {
            texts.addAll(extractFromRemoteViews(pkg, rv))
        }

        val debugDump = debugItems.take(18).joinToString("; ").take(480)
        return ExtractedPayload(
            allTexts = texts.toList(),
            isLiveOrAtomic = isLiveOrAtomic,
            liveTagSummary = tags.joinToString("+"),
            extrasDebugDump = debugDump
        )
    }

    @Suppress("DEPRECATION")
    private fun extractTextRecursively(obj: Any?, out: MutableSet<String>, depth: Int) {
        if (obj == null || depth > 4) return
        when (obj) {
            is CharSequence -> {
                val str = obj.toString().trim()
                if (str.isEmpty()) return
                // If it looks like JSON, parse inner human-readable string fields too
                if ((str.startsWith("{") && str.endsWith("}")) || (str.startsWith("[") && str.endsWith("]"))) {
                    extractFromJsonString(str, out, depth + 1)
                } else {
                    out.add(str)
                }
            }
            is Bundle -> {
                for (k in obj.keySet()) {
                    val v = try { obj.get(k) } catch (_: Throwable) { null }
                    extractTextRecursively(v, out, depth + 1)
                }
            }
            is PersistableBundle -> {
                for (k in obj.keySet()) {
                    val v = try { obj.get(k) } catch (_: Throwable) { null }
                    extractTextRecursively(v, out, depth + 1)
                }
            }
            is Array<*> -> {
                for (item in obj) extractTextRecursively(item, out, depth + 1)
            }
            is Collection<*> -> {
                for (item in obj) extractTextRecursively(item, out, depth + 1)
            }
        }
    }

    private fun extractFromJsonString(jsonStr: String, out: MutableSet<String>, depth: Int) {
        if (depth > 5) return
        try {
            if (jsonStr.startsWith("{")) {
                val obj = JSONObject(jsonStr)
                val iter = obj.keys()
                while (iter.hasNext()) {
                    val k = iter.next()
                    val v = obj.opt(k)
                    when (v) {
                        is String -> {
                            val t = v.trim()
                            if (t.isNotEmpty()) {
                                if ((t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))) {
                                    extractFromJsonString(t, out, depth + 1)
                                } else {
                                    out.add(t)
                                }
                            }
                        }
                        is JSONObject -> extractFromJsonString(v.toString(), out, depth + 1)
                        is JSONArray -> extractFromJsonString(v.toString(), out, depth + 1)
                    }
                }
            } else if (jsonStr.startsWith("[")) {
                val arr = JSONArray(jsonStr)
                for (i in 0 until arr.length()) {
                    val v = arr.opt(i)
                    when (v) {
                        is String -> if (v.trim().isNotEmpty()) out.add(v.trim())
                        is JSONObject -> extractFromJsonString(v.toString(), out, depth + 1)
                        is JSONArray -> extractFromJsonString(v.toString(), out, depth + 1)
                    }
                }
            }
        } catch (_: Throwable) {
            // Not valid JSON; keep raw string if short
            if (jsonStr.length <= 80) out.add(jsonStr)
        }
    }

    @Suppress("DEPRECATION")
    private fun summarizeValue(value: Any): String {
        return when (value) {
            is CharSequence -> value.toString().replace("\n", " ").take(60)
            is Number, is Boolean -> value.toString()
            is BaseBundle -> "{Bundle:${value.keySet().take(6).joinToString(",")}}"
            is Array<*> -> "[Array:${value.size}]"
            else -> value.javaClass.simpleName
        }
    }

    private fun extractFromRemoteViews(pkg: String, remoteViews: RemoteViews): List<String> {
        val texts = ArrayList<String>()

        try {
            val targetCtx = createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY)
            val parent = FrameLayout(targetCtx)
            val view = remoteViews.apply(targetCtx, parent)
            collectTextViews(view, texts)
            if (texts.isNotEmpty()) return texts
        } catch (_: Throwable) {
        }

        try {
            val actionsField = RemoteViews::class.java.getDeclaredField("mActions")
            actionsField.isAccessible = true
            val actions = actionsField.get(remoteViews) as? List<*> ?: return texts
            for (action in actions) {
                if (action == null) continue
                try {
                    val valueField = action.javaClass.getDeclaredField("value")
                    valueField.isAccessible = true
                    val value = valueField.get(action)
                    if (value is CharSequence) {
                        val s = value.toString().trim()
                        if (s.isNotEmpty()) texts.add(s)
                    }
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }

        return texts
    }

    private fun collectTextViews(view: View, out: MutableList<String>) {
        if (view is TextView) {
            val s = view.text?.toString()?.trim()
            if (!s.isNullOrEmpty()) out.add(s)
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectTextViews(view.getChildAt(i), out)
            }
        }
    }
}
