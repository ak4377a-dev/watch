package com.bandnav.bridge

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView

class NavListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        NavForwarder.ensureChannel(this)
        LogStore.add("监听服务已连接，等待地图导航通知...")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return

        // Never intercept our own notifications
        if (pkg == packageName) return
        if (!Prefs.isEnabled(this)) return
        if (!Prefs.isPackageWatched(this, pkg)) return

        val notification = sbn.notification ?: return
        val rawLines = extractAllTexts(pkg, notification)

        if (rawLines.isEmpty()) {
            LogStore.add("收到 ${Prefs.appLabel(pkg)} 通知，但未提取到文字 (ongoing=${sbn.isOngoing})")
            return
        }

        val parsed = NavParser.parse(
            pkg = pkg,
            rawLines = rawLines,
            allowRawFallback = Prefs.isRawMode(this)
        )

        val previewRaw = rawLines.joinToString(" | ").take(120)

        if (parsed == null) {
            LogStore.add("忽略 [${Prefs.appLabel(pkg)}] (ongoing=${sbn.isOngoing})\n原始: $previewRaw")
            return
        }

        val decision = DebounceEngine.evaluate(
            nav = parsed,
            cooldownSec = Prefs.getCooldownSec(this)
        )

        if (decision.shouldPush) {
            val body = parsed.formatBody()
            NavForwarder.push(this, parsed.sourceLabel, body)
            LogStore.add(
                "已推送 [${parsed.sourceLabel}] (${decision.reason})\n" +
                    "输出: ${body.replace("\n", " / ")}\n" +
                    "原始: $previewRaw"
            )
        } else {
            LogStore.add(
                "跳过 [${parsed.sourceLabel}] (${decision.reason})\n" +
                    "原始: $previewRaw"
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (Prefs.isPackageWatched(this, pkg) && sbn.isOngoing) {
            DebounceEngine.reset()
            NavForwarder.cancelActive(this)
            LogStore.add("${Prefs.appLabel(pkg)} 常驻导航结束，已重置状态")
        }
    }

    @Suppress("DEPRECATION")
    private fun extractAllTexts(pkg: String, notification: Notification): List<String> {
        val results = LinkedHashSet<String>()
        val extras = notification.extras

        if (extras != null) {
            val keys = listOf(
                Notification.EXTRA_TITLE,
                Notification.EXTRA_TITLE_BIG,
                Notification.EXTRA_TEXT,
                Notification.EXTRA_BIG_TEXT,
                Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_INFO_TEXT
            )
            for (key in keys) {
                val cs = extras.getCharSequence(key)?.toString()?.trim()
                if (!cs.isNullOrEmpty()) results.add(cs)
            }
            val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            lines?.forEach { line ->
                val s = line?.toString()?.trim()
                if (!s.isNullOrEmpty()) results.add(s)
            }
        }

        // Also extract from custom RemoteViews (critical for Amap / Baidu ongoing nav)
        val views = listOfNotNull(notification.bigContentView, notification.contentView)
        for (rv in views) {
            results.addAll(extractFromRemoteViews(pkg, rv))
        }

        return results.toList()
    }

    private fun extractFromRemoteViews(pkg: String, remoteViews: RemoteViews): List<String> {
        val texts = ArrayList<String>()

        // Strategy 1: Inflate using source package context
        try {
            val targetCtx = createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY)
            val parent = FrameLayout(targetCtx)
            val view = remoteViews.apply(targetCtx, parent)
            collectTextViews(view, texts)
            if (texts.isNotEmpty()) return texts
        } catch (_: Throwable) {
            // Fallback to reflection below
        }

        // Strategy 2: Reflection fallback on RemoteViews actions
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
            if (!s.isNullOrEmpty()) {
                out.add(s)
            }
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectTextViews(view.getChildAt(i), out)
            }
        }
    }
}
