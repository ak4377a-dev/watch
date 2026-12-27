package com.bandnav.bridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {

    private lateinit var tvListenerStatus: TextView
    private lateinit var tvPostStatus: TextView
    private lateinit var tvBatteryStatus: TextView
    private lateinit var tvCooldownLabel: TextView
    private lateinit var tvLogs: TextView

    private val requestPostNotif = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshPermissionStatus()
        if (!granted) {
            Toast.makeText(this, "请在系统设置中允许本应用发送通知", Toast.LENGTH_SHORT).show()
        }
    }

    private val logListener: () -> Unit = {
        tvLogs.text = LogStore.dump()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        NavForwarder.ensureChannel(this)

        tvListenerStatus = findViewById(R.id.tvListenerStatus)
        tvPostStatus = findViewById(R.id.tvPostStatus)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        tvCooldownLabel = findViewById(R.id.tvCooldownLabel)
        tvLogs = findViewById(R.id.tvLogs)

        val btnGrantListener = findViewById<MaterialButton>(R.id.btnGrantListener)
        val btnGrantPost = findViewById<MaterialButton>(R.id.btnGrantPost)
        val btnBattery = findViewById<MaterialButton>(R.id.btnBattery)
        val switchEnabled = findViewById<MaterialSwitch>(R.id.switchEnabled)
        val switchLiveUpdate = findViewById<MaterialSwitch>(R.id.switchLiveUpdate)
        val cbAmap = findViewById<CheckBox>(R.id.cbAmap)
        val cbBaidu = findViewById<CheckBox>(R.id.cbBaidu)
        val cbTencent = findViewById<CheckBox>(R.id.cbTencent)
        val seekCooldown = findViewById<SeekBar>(R.id.seekCooldown)
        val switchRawMode = findViewById<MaterialSwitch>(R.id.switchRawMode)
        val switchVerboseDump = findViewById<MaterialSwitch>(R.id.switchVerboseDump)
        val btnTestPush = findViewById<MaterialButton>(R.id.btnTestPush)
        val btnScanActive = findViewById<MaterialButton>(R.id.btnScanActive)
        val btnCopyLog = findViewById<MaterialButton>(R.id.btnCopyLog)
        val btnClearLog = findViewById<MaterialButton>(R.id.btnClearLog)

        switchEnabled.isChecked = Prefs.isEnabled(this)
        switchLiveUpdate.isChecked = Prefs.isLiveUpdateAllPkgEnabled(this)
        cbAmap.isChecked = Prefs.isAmapEnabled(this)
        cbBaidu.isChecked = Prefs.isBaiduEnabled(this)
        cbTencent.isChecked = Prefs.isTencentEnabled(this)
        switchRawMode.isChecked = Prefs.isRawMode(this)
        switchVerboseDump.isChecked = Prefs.isVerboseDump(this)

        val savedCooldown = Prefs.getCooldownSec(this)
        seekCooldown.progress = (savedCooldown - 2).coerceIn(0, 13)
        tvCooldownLabel.text = "同路口最小推送间隔：${savedCooldown} 秒"

        btnGrantListener.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnGrantPost.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPostNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Toast.makeText(this, "当前系统版本无需单独申请此权限", Toast.LENGTH_SHORT).show()
            }
        }

        btnBattery.setOnClickListener {
            openBatteryOptimizationSettings()
        }

        switchEnabled.setOnCheckedChangeListener { _, isChecked ->
            Prefs.setEnabled(this, isChecked)
            if (!isChecked) {
                DebounceEngine.reset()
                NavForwarder.cancelActive(this)
            }
        }

        switchLiveUpdate.setOnCheckedChangeListener { _, isChecked ->
            Prefs.setLiveUpdateAllPkgEnabled(this, isChecked)
        }

        cbAmap.setOnCheckedChangeListener { _, isChecked -> Prefs.setAmapEnabled(this, isChecked) }
        cbBaidu.setOnCheckedChangeListener { _, isChecked -> Prefs.setBaiduEnabled(this, isChecked) }
        cbTencent.setOnCheckedChangeListener { _, isChecked -> Prefs.setTencentEnabled(this, isChecked) }
        switchRawMode.setOnCheckedChangeListener { _, isChecked -> Prefs.setRawMode(this, isChecked) }
        switchVerboseDump.setOnCheckedChangeListener { _, isChecked -> Prefs.setVerboseDump(this, isChecked) }

        seekCooldown.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val sec = progress + 2
                tvCooldownLabel.text = "同路口最小推送间隔：${sec} 秒"
                Prefs.setCooldownSec(this@MainActivity, sec)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnTestPush.setOnClickListener {
            if (!hasPostNotificationPermission()) {
                Toast.makeText(this, "请先授权发送通知权限", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sampleBody = "←\n28米后左转\n进入长安南路"
            NavForwarder.push(this, "高德地图", sampleBody)
            LogStore.add("已发送测试导航通知：← / 28米后左转 / 进入长安南路")
            Toast.makeText(this, "已发送测试通知，请抬腕查看手环", Toast.LENGTH_SHORT).show()
        }

        btnScanActive.setOnClickListener {
            val report = NavListenerService.scanActiveNotificationsNow()
            LogStore.add(report)
            Toast.makeText(this, "扫描完成，请查看下方日志", Toast.LENGTH_SHORT).show()
        }

        btnCopyLog.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("BandNavLogs", LogStore.dump()))
            Toast.makeText(this, "日志已复制到剪贴板", Toast.LENGTH_SHORT).show()
        }

        btnClearLog.setOnClickListener {
            LogStore.clear()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        tvLogs.text = LogStore.dump()
        LogStore.addListener(logListener)
    }

    override fun onPause() {
        super.onPause()
        LogStore.removeListener(logListener)
    }

    private fun refreshPermissionStatus() {
        val listenerGranted = NotificationManagerCompat
            .getEnabledListenerPackages(this)
            .contains(packageName)
        tvListenerStatus.text = if (listenerGranted) {
            "通知使用权：已开启 ✓"
        } else {
            "通知使用权：未开启（必需）"
        }

        val postGranted = hasPostNotificationPermission()
        tvPostStatus.text = if (postGranted) {
            "发送通知权限：已开启 ✓"
        } else {
            "发送通知权限：未开启（必需）"
        }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoringBattery = pm.isIgnoringBatteryOptimizations(packageName)
        tvBatteryStatus.text = if (ignoringBattery) {
            "后台防杀优化：已加入白名单 ✓"
        } else {
            "后台防杀优化：未设置（建议开启）"
        }
    }

    private fun hasPostNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryOptimizationSettings() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Throwable) {
                Toast.makeText(this, "请在系统应用信息中手动允许后台高耗电", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
