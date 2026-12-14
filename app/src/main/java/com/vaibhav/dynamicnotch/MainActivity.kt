package com.vaibhav.dynamicnotch

import android.app.Activity
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var overlayBadge: TextView
    private lateinit var notifBadge: TextView
    private lateinit var usageBadge: TextView
    private lateinit var serviceBtn: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val prefs = getSharedPreferences("notch_prefs", Context.MODE_PRIVATE)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(36))
        }

        val title = TextView(this).apply {
            text = "Dynamic Notch OS"
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        }
        val subtitle = TextView(this).apply {
            text = "System-Wide Overlay · Redmi Note 12 5G"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 13f
        }
        root.addView(title)
        root.addView(subtitle, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(18) })

        // Primary Start/Stop & Test Buttons
        serviceBtn = TextView(this).apply {
            text = "START DYNAMIC NOTCH"
            gravity = Gravity.CENTER
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#38BDF8"))
                cornerRadius = dp(16).toFloat()
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    openOverlaySettings()
                    return@setOnClickListener
                }
                val svc = Intent(this@MainActivity, NotchOverlayService::class.java)
                if (NotchOverlayService.isRunning) {
                    stopService(svc)
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(svc)
                    } else {
                        startService(svc)
                    }
                }
                root.postDelayed({ refreshStatuses() }, 250)
            }
        }
        root.addView(serviceBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        val testBtn = TextView(this).apply {
            text = "TEST LIVE SPOTIFY PILL NOW"
            gravity = Gravity.CENTER
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#141821"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#2A3244"))
            }
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                if (!NotchOverlayService.isRunning && Settings.canDrawOverlays(this@MainActivity)) {
                    val svc = Intent(this@MainActivity, NotchOverlayService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(svc) else startService(svc)
                }
                root.postDelayed({ NotchOverlayService.triggerDemoMedia() }, 300)
            }
        }
        root.addView(testBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(20) })

        // Permissions Card
        val permCard = makeGlassCard()
        permCard.addView(makeSectionHeader("1. Required System Permissions"))

        overlayBadge = TextView(this)
        permCard.addView(makePermissionRow("Display Over Other Apps", "Floats notch over Spotify & apps", overlayBadge) {
            openOverlaySettings()
        })

        notifBadge = TextView(this)
        permCard.addView(makePermissionRow("Notification & Music Sync", "Reads real-time song & controls", notifBadge) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })

        usageBadge = TextView(this)
        permCard.addView(makePermissionRow("Game Mode Auto-Hide", "Hides notch in Minecraft / NFS", usageBadge) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        })

        val miuiBadge = TextView(this).apply {
            text = "OPEN"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
        }
        permCard.addView(makePermissionRow("HyperOS Background Lock", "Enable Autostart & No Restrictions", miuiBadge) {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        })

        root.addView(permCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(16) })

        // Calibration Card
        val calCard = makeGlassCard()
        calCard.addView(makeSectionHeader("2. Redmi Note 12 5G Calibration"))

        calCard.addView(makeSliderRow("Vertical Y-Offset (Punch-Hole)", prefs.getInt("offset_y", 8), 60) { v ->
            prefs.edit().putInt("offset_y", v).apply()
            NotchOverlayService.updateLayoutFromPrefs()
        })

        calCard.addView(makeSliderRow("Pill Width (dp)", prefs.getInt("pill_width", 190), 300) { v ->
            val w = v.coerceAtLeast(130)
            prefs.edit().putInt("pill_width", w).apply()
            NotchOverlayService.updateLayoutFromPrefs()
        })

        calCard.addView(makeSwitchRow("Always Show Idle Pill", prefs.getBoolean("always_show_idle", true)) { checked ->
            prefs.edit().putBoolean("always_show_idle", checked).apply()
            NotchOverlayService.updateLayoutFromPrefs()
        })

        calCard.addView(makeSwitchRow("Auto-Hide While Gaming", prefs.getBoolean("auto_hide_games", true)) { checked ->
            prefs.edit().putBoolean("auto_hide_games", checked).apply()
            NotchOverlayService.updateLayoutFromPrefs()
        })

        root.addView(calCard)
        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshStatuses()
    }

    private fun refreshStatuses() {
        val overlayOk = Settings.canDrawOverlays(this)
        setBadge(overlayBadge, overlayOk)

        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        val cn = ComponentName(this, MediaListenerService::class.java).flattenToString()
        setBadge(notifBadge, flat.contains(cn))

        setBadge(usageBadge, hasUsageStatsPermission())

        if (NotchOverlayService.isRunning) {
            serviceBtn.text = "STOP DYNAMIC NOTCH (RUNNING)"
            (serviceBtn.background as? GradientDrawable)?.setColor(Color.parseColor("#22C55E"))
        } else {
            serviceBtn.text = "START DYNAMIC NOTCH"
            (serviceBtn.background as? GradientDrawable)?.setColor(Color.parseColor("#38BDF8"))
        }
    }

    private fun setBadge(tv: TextView, granted: Boolean) {
        tv.text = if (granted) "ACTIVE" else "ENABLE"
        tv.setTextColor(if (granted) Color.parseColor("#22C55E") else Color.parseColor("#F59E0B"))
        tv.textSize = 11f
        tv.typeface = Typeface.DEFAULT_BOLD
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun makeGlassCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F1219"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#1E2533"))
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
    }

    private fun makeSectionHeader(textStr: String): TextView {
        return TextView(this).apply {
            text = textStr
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(10))
        }
    }

    private fun makePermissionRow(titleStr: String, descStr: String, badge: TextView, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { onClick() }
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val t = TextView(this).apply {
            text = titleStr
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val d = TextView(this).apply {
            text = descStr
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
        }
        textCol.addView(t)
        textCol.addView(d)
        row.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(badge)
        return row
    }

    private fun makeSliderRow(labelStr: String, initial: Int, maxVal: Int, onChange: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val lbl = TextView(this).apply {
            text = "$labelStr: $initial"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12.5f
        }
        val seek = SeekBar(this).apply {
            max = maxVal
            progress = initial
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    lbl.text = "$labelStr: $p"
                    if (fromUser) onChange(p)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        box.addView(lbl)
        box.addView(seek)
        return box
    }

    private fun makeSwitchRow(labelStr: String, initial: Boolean, onToggle: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        val lbl = TextView(this).apply {
            text = labelStr
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        val sw = Switch(this).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
        row.addView(lbl, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(sw)
        return row
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
