package com.bandnav.bridge

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val FILE_NAME = "band_nav_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LIVE_UPDATE = "live_update_all_pkg"
    private const val KEY_VERBOSE_DUMP = "verbose_dump"
    private const val KEY_AMAP = "pkg_amap"
    private const val KEY_BAIDU = "pkg_baidu"
    private const val KEY_TENCENT = "pkg_tencent"
    private const val KEY_COOLDOWN_SEC = "cooldown_sec"
    private const val KEY_RAW_MODE = "raw_mode"

    const val PKG_AMAP = "com.autonavi.minimap"
    const val PKG_BAIDU = "com.baidu.BaiduMap"
    const val PKG_TENCENT = "com.tencent.map"

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = sp(context).getBoolean(KEY_ENABLED, true)
    fun setEnabled(context: Context, value: Boolean) = sp(context).edit().putBoolean(KEY_ENABLED, value).apply()

    fun isLiveUpdateAllPkgEnabled(context: Context): Boolean = sp(context).getBoolean(KEY_LIVE_UPDATE, true)
    fun setLiveUpdateAllPkgEnabled(context: Context, value: Boolean) = sp(context).edit().putBoolean(KEY_LIVE_UPDATE, value).apply()

    fun isVerboseDump(context: Context): Boolean = sp(context).getBoolean(KEY_VERBOSE_DUMP, true)
    fun setVerboseDump(context: Context, value: Boolean) = sp(context).edit().putBoolean(KEY_VERBOSE_DUMP, value).apply()

    fun isAmapEnabled(context: Context): Boolean = sp(context).getBoolean(KEY_AMAP, true)
    fun setAmapEnabled(context: Context, value: Boolean) = sp(context).edit().putBoolean(KEY_AMAP, value).apply()

    fun isBaiduEnabled(context: Context): Boolean = sp(context).getBoolean(KEY_BAIDU, true)
    fun setBaiduEnabled(context: Context, value: Boolean) = sp(context).edit().putBoolean(KEY_BAIDU, value).apply()

    fun isTencentEnabled(context: Context): Boolean = sp(context).getBoolean(KEY_TENCENT, false)
    fun setTencentEnabled(context: Context, value: Boolean) = sp(context).edit().putBoolean(KEY_TENCENT, value).apply()

    fun getCooldownSec(context: Context): Int = sp(context).getInt(KEY_COOLDOWN_SEC, 4).coerceIn(2, 15)
    fun setCooldownSec(context: Context, sec: Int) = sp(context).edit().putInt(KEY_COOLDOWN_SEC, sec.coerceIn(2, 15)).apply()

    fun isRawMode(context: Context): Boolean = sp(context).getBoolean(KEY_RAW_MODE, false)
    fun setRawMode(context: Context, value: Boolean) = sp(context).edit().putBoolean(KEY_RAW_MODE, value).apply()

    fun isMapPackageWatched(context: Context, pkg: String): Boolean {
        return when (pkg) {
            PKG_AMAP -> isAmapEnabled(context)
            PKG_BAIDU -> isBaiduEnabled(context)
            PKG_TENCENT -> isTencentEnabled(context)
            else -> false
        }
    }

    fun appLabel(pkg: String): String {
        return when {
            pkg == PKG_AMAP -> "高德地图"
            pkg == PKG_BAIDU -> "百度地图"
            pkg == PKG_TENCENT -> "腾讯地图"
            pkg.contains("vivo") || pkg == "com.android.systemui" -> "原子导航"
            else -> "实时导航"
        }
    }
}
