package com.bandnav.bridge

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object LogStore {
    private const val MAX_ENTRIES = 50
    private val entries = CopyOnWriteArrayList<String>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.CHINA)

    fun add(message: String) {
        val ts = timeFmt.format(Date())
        entries.add(0, "[$ts] $message")
        while (entries.size > MAX_ENTRIES) {
            entries.removeAt(entries.size - 1)
        }
        notifyListeners()
    }

    fun clear() {
        entries.clear()
        notifyListeners()
    }

    fun dump(): String {
        if (entries.isEmpty()) return "等待地图或原子通知..."
        return entries.joinToString(separator = "\n--------------------\n")
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post {
            listeners.forEach { it.invoke() }
        }
    }
}
