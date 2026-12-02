package com.example.dynamicisland

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

class IslandService : Service() {

    private enum class Mode { HIDDEN, IDLE, LIVE, EXPANDED }

    private lateinit var wm: WindowManager
    private lateinit var mask: View
    private lateinit var root: GlowFrame
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var card: FrameLayout
    private lateinit var bg: GradientDrawable
    private lateinit var compact: View
    private lateinit var miniArt: ImageView
    private lateinit var miniEq: EqualizerView
    private lateinit var content: LinearLayout
    private lateinit var icon: ImageView
    private lateinit var title: TextView
    private lateinit var text: TextView
    private lateinit var eq: EqualizerView
    private lateinit var progressRow: View
    private lateinit var progress: ProgressView
    private lateinit var tvElapsed: TextView
    private lateinit var tvTotal: TextView
    private lateinit var controls: LinearLayout
    private lateinit var btnPrev: ImageView
    private lateinit var btnPlay: ImageView
    private lateinit var btnNext: ImageView
    private lateinit var act1: TextView
    private lateinit var act2: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var animator: ValueAnimator? = null

    private var mode = Mode.HIDDEN
    private var current: IslandData? = null   // اللي معروض موسّعاً
    private var live: IslandData? = null      // الموسيقى الشغّالة (للشكل المصغّر)
    private var mediaPlaying = false
    private var demoPlaying = true
    private var maskOn = false
    private var useAcc = false   // true = نرسم فوق شريط الحالة عن طريق خدمة الوصول

    private val collapseTask = Runnable { collapse() }
    private val hideLiveTask = Runnable {
        if (!mediaPlaying) {
            live = null
            if (mode == Mode.LIVE) settle()
        }
    }
    private val progressTask = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    private val prefs by lazy { getSharedPreferences("prefs", MODE_PRIVATE) }
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }

    // ---------- المقاسات ----------
    private var s = 1f
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun sz(v: Int) = (v * resources.displayMetrics.density * s).toInt()

    private val compactH get() = sz(34)
    private val idleW get() = sz(118)
    private val liveW get() = sz(140)
    private fun expandedW(k: Kind) =
        minOf(sz(if (k == Kind.MEDIA) 372 else 352), resources.displayMetrics.widthPixels - dp(24) - dp(32))

    private val alwaysShow get() = prefs.getBoolean("always", false)
    private val glowOn get() = prefs.getBoolean("glow", true)

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(28)
    }

    // ---------- اللمس ----------
    private val gestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                when (mode) {
                    Mode.EXPANDED -> {
                        if (current?.kind == Kind.TORCH) {
                            try { torchId?.let { camMgr.setTorchMode(it, !torchOn) } } catch (_: Exception) {}
                            collapse()
                            return true
                        }
                        try { current?.intent?.send() } catch (_: Exception) {}
                        collapse()
                    }
                    Mode.LIVE -> live?.let { show(it, quiet = true) }
                    else -> {}
                }
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (mode == Mode.EXPANDED && vy < -400) { collapse(); return true }
                if (mode == Mode.LIVE && vy > 400) { live?.let { show(it, quiet = true) }; return true }
                return false
            }
        })
    }

    // ---------- الفلاش ----------
    private val camMgr by lazy { getSystemService(Context.CAMERA_SERVICE) as CameraManager }
    private var torchOn = false
    private var torchId: String? = null
    private val torchSeen = HashSet<String>()
    private val torchCb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchId = cameraId
            // أول نداء لكل كاميرا بيبلّغ بالحالة الحالية بس، فما نعرضوش
            if (torchSeen.add(cameraId)) { torchOn = enabled; return }
            if (enabled == torchOn) return
            torchOn = enabled
            show(IslandData(
                if (enabled) "الفلاش شغّال" else "تم إطفاء الفلاش",
                if (enabled) "اضغط لإطفائه" else "",
                getDrawable(R.drawable.ic_flash),
                durationMs = if (enabled) 3000 else 2000, kind = Kind.TORCH
            ))
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != Intent.ACTION_POWER_CONNECTED) return
            val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0) level * 100 / scale else 0
            show(IslandData("جاري الشحن", "$pct%", getDrawable(R.drawable.ic_charge_badge),
                durationMs = 3000, kind = Kind.CHARGING))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(1, buildNotification())
        val acc = IslandAccessibility.instance
        useAcc = acc != null
        // لازم نستخدم WindowManager بتاع خدمة الوصول نفسها عشان نافذة ACCESSIBILITY_OVERLAY تتقبل
        wm = (acc ?: this).getSystemService(Context.WINDOW_SERVICE) as WindowManager
        setupOverlay()
        registerReceiver(powerReceiver, IntentFilter(Intent.ACTION_POWER_CONNECTED))
        try { camMgr.registerTorchCallback(torchCb, handler) } catch (_: Exception) {}
        IslandBus.running = true
        IslandBus.listener = { data -> handler.post { show(data) } }
        IslandBus.mediaListener = { _, playing -> handler.post { onMediaState(playing) } }
        IslandBus.resync?.invoke()
    }

    // ---------- بناء النوافذ ----------
    private fun overlayParams(w: Int, h: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        flags = flags or if (touchable) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            w, h,
            if (useAcc) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun setupOverlay() {
        // 1) غطاء شريط الحالة (بيخفيه لما الجزيرة تظهر) — مش بيلتقط لمس
        mask = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
            visibility = View.GONE
        }
        wm.addView(mask, overlayParams(WindowManager.LayoutParams.MATCH_PARENT, statusBarHeight() + dp(2), false))

        // 2) الجزيرة نفسها (فوق الغطاء)
        root = LayoutInflater.from(this).inflate(R.layout.island_view, null) as GlowFrame
        card = root.findViewById(R.id.card)
        compact = root.findViewById(R.id.compact)
        miniArt = root.findViewById(R.id.miniArt)
        miniEq = root.findViewById(R.id.miniEq)
        content = root.findViewById(R.id.content)
        icon = root.findViewById(R.id.icon)
        title = root.findViewById(R.id.title)
        text = root.findViewById(R.id.text)
        eq = root.findViewById(R.id.eq)
        progressRow = root.findViewById(R.id.progressRow)
        progress = root.findViewById(R.id.progress)
        tvElapsed = root.findViewById(R.id.tvElapsed)
        tvTotal = root.findViewById(R.id.tvTotal)
        controls = root.findViewById(R.id.controls)
        btnPrev = root.findViewById(R.id.btnPrev)
        btnPlay = root.findViewById(R.id.btnPlay)
        btnNext = root.findViewById(R.id.btnNext)
        act1 = root.findViewById(R.id.act1)
        act2 = root.findViewById(R.id.act2)

        bg = GradientDrawable().apply {
            setColor(Color.BLACK)
            setStroke(maxOf(1, dp(1)), 0x22FFFFFF)
        }
        card.background = bg
        card.clipToOutline = true
        card.outlineProvider = ViewOutlineProvider.BACKGROUND

        val round = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, v.height * 0.27f)
            }
        }
        icon.outlineProvider = round
        icon.clipToOutline = true
        val circle = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                o.setRoundRect(0, 0, v.width, v.height, v.height * 0.3f)
            }
        }
        miniArt.outlineProvider = circle
        miniArt.clipToOutline = true

        listOf(btnPrev, btnPlay, btnNext, act1, act2).forEach { pressable(it) }

        progress.onSeek = { f ->
            val c = current?.controller
            val dur = c?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (c != null && dur > 0) c.transportControls.seekTo((f * dur).toLong())
            extendTimer()
        }
        progress.onDragging = { f ->
            val dur = current?.controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (dur > 0) tvElapsed.text = fmt((f * dur).toLong())
            extendTimer()
        }

        btnPlay.setOnClickListener {
            val c = current?.controller
            if (c != null) {
                if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
                else c.transportControls.play()
            } else {
                demoPlaying = !demoPlaying
                setPlayingUi(demoPlaying)
            }
            extendTimer()
        }
        btnPrev.setOnClickListener { current?.controller?.transportControls?.skipToPrevious(); extendTimer() }
        btnNext.setOnClickListener { current?.controller?.transportControls?.skipToNext(); extendTimer() }

        card.setOnTouchListener { _, ev -> gestures.onTouchEvent(ev) }

        lp = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, true)
        content.alpha = 0f
        compact.alpha = 0f
        applySize()
        card.visibility = if (alwaysShow) View.VISIBLE else View.GONE
        if (alwaysShow) mode = Mode.IDLE
        wm.addView(root, lp)
        if (alwaysShow) setMask(true)
    }

    private fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
    }

    /** يطبّق الحجم (صغير / متوسط / كبير) والموضع من الإعدادات */
    private fun applySize() {
        s = when (prefs.getInt("size", 1)) { 0 -> 0.88f; 2 -> 1.15f; else -> 1f }
        val pad = sz(16)
        content.setPadding(pad, pad, pad, pad)

        icon.layoutParams = icon.layoutParams.apply { width = sz(52); height = sz(52) }
        title.textSize = 16f * s
        text.textSize = 13f * s
        eq.layoutParams = eq.layoutParams.apply { width = sz(24); height = sz(20) }
        miniArt.layoutParams = miniArt.layoutParams.apply { width = sz(22); height = sz(22) }
        miniEq.layoutParams = miniEq.layoutParams.apply { width = sz(16); height = sz(14) }
        progress.layoutParams = progress.layoutParams.apply { height = sz(20) }
        tvElapsed.textSize = 11f * s
        tvTotal.textSize = 11f * s
        btnPrev.layoutParams = btnPrev.layoutParams.apply { width = sz(56); height = sz(48) }
        btnNext.layoutParams = btnNext.layoutParams.apply { width = sz(56); height = sz(48) }
        btnPlay.layoutParams = btnPlay.layoutParams.apply { width = sz(52); height = sz(52) }
        listOf(act1, act2).forEach {
            it.layoutParams = it.layoutParams.apply { height = sz(42) }
            it.textSize = 14f * s
        }

        if (mode != Mode.EXPANDED) {
            card.layoutParams = card.layoutParams.apply {
                width = if (mode == Mode.LIVE) liveW else idleW
                height = compactH
            }
        }
        bg.cornerRadius = compactH / 2f
        root.cornerPx = compactH / 2f

        val offset = dp(prefs.getInt("offset", 0))
        lp.y = (statusBarHeight() - compactH) / 2 + offset - dp(16)
        try { if (root.isAttachedToWindow) wm.updateViewLayout(root, lp) } catch (_: Exception) {}
    }

    // ---------- ربط البيانات ----------
    private fun bind(d: IslandData) {
        title.text = d.title
        text.text = d.text
        icon.setImageDrawable(d.icon)

        val music = d.kind == Kind.MEDIA
        eq.visibility = if (music) View.VISIBLE else View.GONE
        btnPrev.visibility = if (music) View.VISIBLE else View.GONE
        btnPlay.visibility = if (music) View.VISIBLE else View.GONE
        btnNext.visibility = if (music) View.VISIBLE else View.GONE
        if (music) {
            val playing = d.controller?.playbackState?.state == PlaybackState.STATE_PLAYING ||
                (d.controller == null && demoPlaying) || mediaPlaying
            setPlayingUi(playing)
        }

        val call = d.kind == Kind.CALL
        listOf(act1, act2).forEachIndexed { i, v ->
            val a = if (!music) d.actions.getOrNull(i) else null
            if (a == null) {
                v.visibility = View.GONE
            } else {
                v.visibility = View.VISIBLE
                v.text = a.label
                v.setBackgroundResource(
                    if (call && d.actions.size >= 2) (if (i == 0) R.drawable.bg_btn_red else R.drawable.bg_btn_green)
                    else R.drawable.pill_btn
                )
                v.setOnClickListener {
                    try { a.intent?.send() } catch (_: Exception) {}
                    collapse()
                }
            }
        }
        controls.visibility = if (music || d.actions.isNotEmpty()) View.VISIBLE else View.GONE

        // شريط التقدم
        val dur = d.controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        when {
            music && d.controller == null -> {   // عرض تجريبي
                progressRow.visibility = View.VISIBLE
                progress.progress = 0.38f
                tvElapsed.text = fmt(84_000)
                tvTotal.text = fmt(222_000)
            }
            music && dur > 0 -> {
                progressRow.visibility = View.VISIBLE
                tvTotal.text = fmt(dur)
                updateProgress()
            }
            else -> progressRow.visibility = View.GONE
        }
    }

    private fun bindCompact(d: IslandData) {
        miniArt.setImageDrawable(d.icon)
    }

    private fun setPlayingUi(playing: Boolean) {
        btnPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        eq.playing = playing
        miniEq.playing = playing
    }

    private fun fmt(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.getDefault(), "%d:%02d", t / 60, t % 60)
    }

    private fun updateProgress() {
        val d = current ?: return
        val c = d.controller ?: return
        if (d.kind != Kind.MEDIA || progress.dragging) return
        val dur = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val st = c.playbackState
        if (st == null || dur <= 0) return
        var pos = st.position
        if (st.state == PlaybackState.STATE_PLAYING) {
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        pos = pos.coerceIn(0, dur)
        progress.progress = pos.toFloat() / dur
        tvElapsed.text = fmt(pos)
    }

    /** لون الموسيقى الحالي - بنرجعله بعد ما أي إشعار يخلص */
    private var liveAccent = 0xFF7C5CFF.toInt()

    private fun applyAccent(c: Int) {
        root.accent = c
        eq.barColor = c
        miniEq.barColor = c
    }

    private fun defaultAccent(k: Kind) = when (k) {
        Kind.CALL, Kind.CHARGING -> 0xFF34C759.toInt()
        Kind.TORCH -> 0xFFFFC107.toInt()
        else -> 0xFF7C5CFF.toInt()
    }

    // ---------- العرض ----------
    private fun show(d: IslandData, quiet: Boolean = false) {
        val wasExpanded = mode == Mode.EXPANDED
        applySize()
        current = d
        if (d.kind == Kind.MEDIA) {
            live = d
            mediaPlaying = true
            handler.removeCallbacks(hideLiveTask)
        }

        val accent = Accent.from(d.icon, defaultAccent(d.kind))
        if (d.kind == Kind.MEDIA) liveAccent = accent
        applyAccent(accent)
        bindCompact(live ?: d)
        bind(d)

        root.glowEnabled = glowOn && (!prefs.getBoolean("glow_important", false) || d.important)
        if (!wasExpanded && !quiet && prefs.getBoolean("haptic", true)) {
            try { vibrator?.vibrate(VibrationEffect.createOneShot(18, 120)) } catch (_: Exception) {}
        }

        handler.removeCallbacks(collapseTask)
        handler.removeCallbacks(hideLiveTask)
        val w = expandedW(d.kind)
        val h = measureContent(w)
        mode = Mode.EXPANDED
        card.visibility = View.VISIBLE
        content.visibility = View.VISIBLE
        setMask(true)

        animateTo(w, h, 1f, 0f, 1f, 480, OvershootInterpolator(0.85f)) { afterAnim() }
        handler.postDelayed(collapseTask, if (quiet) 5000 else d.durationMs)

        handler.removeCallbacks(progressTask)
        if (d.kind == Kind.MEDIA && d.controller != null) handler.post(progressTask)
    }

    private fun measureContent(w: Int): Int {
        content.layoutParams = (content.layoutParams as FrameLayout.LayoutParams).apply { width = w }
        content.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        return content.measuredHeight
    }

    private fun extendTimer() {
        if (mode != Mode.EXPANDED) return
        handler.removeCallbacks(collapseTask)
        handler.postDelayed(collapseTask, 5000)
    }

    private fun collapse() {
        if (mode != Mode.EXPANDED) return
        handler.removeCallbacks(collapseTask)
        handler.removeCallbacks(progressTask)
        settle()
    }

    /** يرجّع الجزيرة للحالة المناسبة بعد انتهاء العرض الموسّع */
    private fun settle() {
        if (!mediaPlaying) live = null
        val l = live
        when {
            l != null && mediaPlaying -> {
                mode = Mode.LIVE
                applyAccent(liveAccent)   // يرجع للون الموسيقى بعد الإشعار
                bindCompact(l)
                compact.visibility = View.VISIBLE
                setMask(true)
                animateTo(liveW, compactH, 0f, 1f, 0.4f, 360, PathInterpolator(0.32f, 0.72f, 0f, 1f)) { afterAnim() }
            }
            alwaysShow -> {
                mode = Mode.IDLE
                applyAccent(defaultAccent(Kind.NOTIFICATION))
                setMask(true)
                animateTo(idleW, compactH, 0f, 0f, 0f, 360, PathInterpolator(0.32f, 0.72f, 0f, 1f)) { afterAnim() }
            }
            else -> {
                mode = Mode.HIDDEN
                applyAccent(defaultAccent(Kind.NOTIFICATION))
                setMask(false)
                animateTo(idleW, compactH, 0f, 0f, 0f, 340, PathInterpolator(0.32f, 0.72f, 0f, 1f)) {
                    if (mode == Mode.HIDDEN) card.visibility = View.GONE
                    afterAnim()
                }
            }
        }
    }

    private fun afterAnim() {
        content.visibility = if (mode == Mode.EXPANDED) View.VISIBLE else View.INVISIBLE
        compact.visibility = if (mode == Mode.LIVE) View.VISIBLE else View.GONE
    }

    /** تغيّر حالة التشغيل (من NotifListener) */
    private fun onMediaState(playing: Boolean) {
        mediaPlaying = playing
        miniEq.playing = playing
        if (current?.kind == Kind.MEDIA) setPlayingUi(playing)
        if (playing) {
            handler.removeCallbacks(hideLiveTask)
        } else if (mode == Mode.LIVE) {
            handler.removeCallbacks(hideLiveTask)
            handler.postDelayed(hideLiveTask, 4000)
        }
    }

    // ---------- شريط الحالة ----------
    private fun setMask(on: Boolean) {
        val want = on && prefs.getBoolean("hide_status", true) &&
            resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (want == maskOn) return
        maskOn = want
        mask.animate().cancel()
        if (want) {
            mask.visibility = View.VISIBLE
            mask.animate().alpha(1f).setDuration(200).start()
        } else {
            mask.animate().alpha(0f).setDuration(280).withEndAction {
                if (!maskOn) mask.visibility = View.GONE
            }.start()
        }
    }

    // ---------- الحركة ----------
    private fun animateTo(
        w: Int, h: Int, contentA: Float, compactA: Float, glowA: Float,
        ms: Long, interp: android.animation.TimeInterpolator, onEnd: (() -> Unit)?
    ) {
        animator?.cancel()
        val lpc = card.layoutParams
        val w0 = if (card.width > 0) card.width else lpc.width
        val h0 = if (card.height > 0) card.height else lpc.height
        val c0 = content.alpha
        val m0 = compact.alpha
        val g0 = root.glowAlpha
        val glowTarget = if (root.glowEnabled) glowA else 0f
        val maxR = sz(30).toFloat()

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms
            interpolator = interp
            addUpdateListener {
                val f = it.animatedValue as Float
                lpc.width = (w0 + (w - w0) * f).toInt()
                lpc.height = (h0 + (h - h0) * f).toInt()
                card.layoutParams = lpc
                val k = f.coerceIn(0f, 1f)

                // المحتوى يظهر متأخر شوية ويختفي بسرعة عشان ما يتشوّهش أثناء التمدد
                content.alpha = fade(c0, contentA, k)
                compact.alpha = fade(m0, compactA, k)
                root.glowAlpha = g0 + (glowTarget - g0) * k

                val r = minOf(maxR, lpc.height / 2f)
                bg.cornerRadius = r
                root.cornerPx = r
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: Animator) { cancelled = true }
                override fun onAnimationEnd(a: Animator) { if (!cancelled) onEnd?.invoke() }
            })
            start()
        }
    }

    private fun fade(from: Float, to: Float, k: Float): Float {
        val t = if (to > from) ((k - 0.3f) / 0.7f).coerceIn(0f, 1f) else (k / 0.4f).coerceIn(0f, 1f)
        return from + (to - from) * t
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("island", "Dynamic Island", NotificationManager.IMPORTANCE_MIN)
        )
        return Notification.Builder(this, "island")
            .setContentTitle("الجزيرة الديناميكية تعمل")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        IslandBus.running = false
        IslandBus.listener = null
        IslandBus.mediaListener = null
        handler.removeCallbacksAndMessages(null)
        animator?.cancel()
        try { camMgr.unregisterTorchCallback(torchCb) } catch (_: Exception) {}
        try { unregisterReceiver(powerReceiver) } catch (_: Exception) {}
        try { wm.removeView(root) } catch (_: Exception) {}
        try { wm.removeView(mask) } catch (_: Exception) {}
        super.onDestroy()
    }
}
