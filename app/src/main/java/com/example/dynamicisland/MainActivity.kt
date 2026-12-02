package com.example.dynamicisland

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvState: TextView
    private lateinit var tvStateSub: TextView
    private lateinit var btnToggle: TextView
    private lateinit var tvBlocked: TextView
    private lateinit var tvOffset: TextView
    private val segs = HashMap<Int, TextView>()
    private val prefs by lazy { getSharedPreferences("prefs", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvState = findViewById(R.id.tvState)
        tvStateSub = findViewById(R.id.tvStateSub)
        btnToggle = findViewById(R.id.btnToggle)
        tvBlocked = findViewById(R.id.tvBlocked)
        tvOffset = findViewById(R.id.tvOffset)
        findViewById<EqualizerView>(R.id.previewEq).barColor = Color.parseColor("#7C9BFF")

        findViewById<View>(R.id.rowOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        findViewById<View>(R.id.rowNotif).setOnClickListener {
            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }
        findViewById<View>(R.id.rowAcc).setOnClickListener {
            Toast.makeText(this, "فعّل «الجزيرة الديناميكية» من قائمة الخدمات", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<View>(R.id.rowBattery).setOnClickListener {
            try {
                startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                )
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        btnToggle.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "فعّل صلاحية الظهور فوق التطبيقات أولاً", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val i = Intent(this, IslandService::class.java)
            if (IslandBus.running) stopService(i) else ContextCompat.startForegroundService(this, i)
            btnToggle.postDelayed({ refresh() }, 450)
        }

        val icon = packageManager.getApplicationIcon(packageName)
        findViewById<View>(R.id.btnTest).setOnClickListener {
            test(IslandData("رسالة جديدة", "أهلاً! دي تجربة للجزيرة الديناميكية", icon))
        }
        findViewById<View>(R.id.btnTestCall).setOnClickListener {
            test(
                IslandData(
                    "اتصال وارد", "أحمد محمد", icon, null,
                    listOf(ActionItem("رفض", null), ActionItem("رد", null)),
                    null, 8000, true, Kind.CALL
                )
            )
        }
        findViewById<View>(R.id.btnTestMusic).setOnClickListener {
            test(
                IslandData(
                    "اسم الأغنية", "اسم الفنان", icon, null,
                    durationMs = 6000, important = true, kind = Kind.MEDIA
                )
            )
        }
        findViewById<View>(R.id.btnFilter).setOnClickListener {
            startActivity(Intent(this, AppFilterActivity::class.java))
        }

        // حجم الجزيرة
        segs[0] = findViewById(R.id.segSmall)
        segs[1] = findViewById(R.id.segMed)
        segs[2] = findViewById(R.id.segLarge)
        segs.forEach { (v, tv) ->
            tv.setOnClickListener {
                prefs.edit().putInt("size", v).apply()
                markSeg(v)
            }
        }
        markSeg(prefs.getInt("size", 1))

        // الموضع الرأسي
        val sb = findViewById<SeekBar>(R.id.sbOffset)
        sb.progress = prefs.getInt("offset", 0)
        tvOffset.text = sb.progress.toString()
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                tvOffset.text = p.toString()
                prefs.edit().putInt("offset", p).apply()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })

        bind(R.id.swTakeOver, "take_over", true)
        bind(R.id.swHideStatus, "hide_status", true)
        bind(R.id.swGlow, "glow", true)
        bind(R.id.swGlowImp, "glow_important", false)
        bind(R.id.swHaptic, "haptic", true)
        bind(R.id.swBoot, "boot", false)
        bind(R.id.swAlways, "always", false) {
            Toast.makeText(this, "أعد تشغيل الجزيرة لتطبيق التغيير", Toast.LENGTH_SHORT).show()
        }
    }

    private fun markSeg(v: Int) = segs.forEach { (k, tv) -> tv.isSelected = k == v }

    private fun test(d: IslandData) {
        if (!IslandBus.running) {
            Toast.makeText(this, "شغّل الجزيرة أولاً", Toast.LENGTH_SHORT).show()
        } else {
            IslandBus.listener?.invoke(d)
        }
    }

    private fun bind(id: Int, key: String, def: Boolean, extra: ((Boolean) -> Unit)? = null) {
        findViewById<SwitchCompat>(id).apply {
            isChecked = prefs.getBoolean(key, def)
            setOnCheckedChangeListener { _, c ->
                prefs.edit().putBoolean(key, c).apply()
                extra?.invoke(c)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun setPerm(rowIcon: Int, rowBg: Int, sub: Int, ok: Boolean, okText: String, noText: String) {
        findViewById<ImageView>(rowIcon).setImageResource(if (ok) R.drawable.ic_check else R.drawable.ic_warn)
        findViewById<FrameLayout>(rowBg).setBackgroundResource(if (ok) R.drawable.bg_dot_ok else R.drawable.bg_dot_warn)
        findViewById<TextView>(sub).apply {
            text = if (ok) okText else noText
            setTextColor(if (ok) Color.parseColor("#34C759") else Color.parseColor("#9B9BA7"))
        }
    }

    private fun refresh() {
        val overlay = Settings.canDrawOverlays(this)
        val listeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        val notif = listeners.contains(packageName)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val battery = pm.isIgnoringBatteryOptimizations(packageName)

        setPerm(R.id.stOverlay, R.id.stOverlay_bg, R.id.subOverlay, overlay, "مفعّلة", "اضغط للتفعيل")
        setPerm(R.id.stNotif, R.id.stNotif_bg, R.id.subNotif, notif, "مفعّلة", "اضغط للتفعيل")
        val acc = IslandAccessibility.instance != null
        setPerm(R.id.stAcc, R.id.stAcc_bg, R.id.subAcc, acc, "مفعّلة", "اضغط للتفعيل — لإخفاء شريط الحالة")
        setPerm(R.id.stBattery, R.id.stBattery_bg, R.id.subBattery, battery, "مفعّلة", "موصى بها — اضغط للتفعيل")

        val running = IslandBus.running
        tvState.text = if (running) "الجزيرة تعمل" else "الجزيرة متوقفة"
        tvStateSub.text = when {
            running -> "هتظهر أول ما تشغّل أي حاجة"
            overlay && notif -> "كل شيء جاهز، شغّلها الآن"
            else -> "فعّل الصلاحيات ثم شغّلها"
        }
        btnToggle.text = if (running) "إيقاف" else "تشغيل"

        val blocked = prefs.getStringSet("blocked", emptySet())?.size ?: 0
        tvBlocked.text = if (blocked == 0) "اختر التطبيقات اللي ما تظهرش إشعاراتها" else "$blocked تطبيق محظور"
    }
}
