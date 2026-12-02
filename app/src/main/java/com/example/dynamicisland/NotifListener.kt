package com.example.dynamicisland

import android.app.Notification
import android.content.ComponentName
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class NotifListener : NotificationListenerService() {

    private class Tracked(val c: MediaController) {
        var cb: MediaController.Callback? = null
        var playing = false
        var key = ""
        var hadArt = false
        var pending: Runnable? = null
    }

    private val msm by lazy { getSystemService(MediaSessionManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private val tracked = HashMap<MediaSession.Token, Tracked>()

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> sync(list ?: emptyList()) }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val cn = ComponentName(this, NotifListener::class.java)
            msm.addOnActiveSessionsChangedListener(sessionsListener, cn)
            sync(msm.getActiveSessions(cn))
        } catch (_: Exception) {
        }
        IslandBus.resync = {
            main.post { tracked.values.filter { it.playing }.forEach { announce(it) }; publish(null) }
        }
    }

    override fun onListenerDisconnected() {
        IslandBus.resync = null
        try { msm.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
        tracked.values.forEach { release(it) }
        tracked.clear()
        super.onListenerDisconnected()
    }

    private fun release(t: Tracked) {
        t.pending?.let { main.removeCallbacks(it) }
        t.cb?.let { t.c.unregisterCallback(it) }
    }

    private fun isPlaying(s: PlaybackState?) =
        s != null && (s.state == PlaybackState.STATE_PLAYING || s.state == PlaybackState.STATE_BUFFERING)

    private fun sync(list: List<MediaController>) {
        val tokens = list.map { it.sessionToken }.toSet()
        tracked.keys.filter { it !in tokens }.forEach { tok -> tracked.remove(tok)?.let { release(it) } }

        for (c in list) {
            if (tracked.containsKey(c.sessionToken)) continue
            val t = Tracked(c)
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = onState(t, state)
                override fun onMetadataChanged(metadata: MediaMetadata?) = onMeta(t, metadata)
                override fun onSessionDestroyed() {
                    main.post {
                        tracked.remove(t.c.sessionToken)?.let { release(it) }
                        t.playing = false
                        publish(null)
                    }
                }
            }
            t.cb = cb
            c.registerCallback(cb)
            tracked[c.sessionToken] = t
            // لو الموسيقى شغّالة أصلاً أول ما نكتشف الجلسة → اعرضها فوراً
            if (isPlaying(c.playbackState)) {
                t.playing = true
                announce(t)
            }
        }
        publish(null)
    }

    /** أول ما التشغيل يبدأ → الجزيرة تظهر فوراً */
    private fun onState(t: Tracked, s: PlaybackState?) {
        val now = isPlaying(s)
        if (now && !t.playing) {
            t.playing = true
            announce(t)
        } else if (!now && t.playing) {
            t.playing = false
        }
        publish(t)
    }

    /** تغيير الأغنية أثناء التشغيل (مع debounce عشان بعض التطبيقات بتبعت تحديثات كتير) */
    private fun onMeta(t: Tracked, m: MediaMetadata?) {
        if (!t.playing || m == null) return
        t.pending?.let { main.removeCallbacks(it) }
        val r = Runnable {
            t.pending = null
            val md = t.c.metadata
            val hasArt = (md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)) != null
            if (keyOf(t) != t.key || (hasArt && !t.hadArt)) announce(t)
        }
        t.pending = r
        main.postDelayed(r, 200)
    }

    private fun publish(prefer: Tracked?) {
        val playing = tracked.values.firstOrNull { it.playing && it === prefer }
            ?: tracked.values.firstOrNull { it.playing }
        IslandBus.mediaListener?.invoke(playing?.c ?: prefer?.c, playing != null)
    }


    private fun isBlocked(pkg: String): Boolean =
        getSharedPreferences("prefs", MODE_PRIVATE)
            .getStringSet("blocked", emptySet())?.contains(pkg) == true

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun keyOf(t: Tracked): String {
        val m = t.c.metadata
        val song = m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        val artist = (m?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
        return t.c.packageName + "|" + song + "|" + artist
    }

    private fun announce(t: Tracked) {
        t.pending?.let { main.removeCallbacks(it) }
        t.pending = null
        if (!IslandBus.running) return
        val c = t.c
        if (isBlocked(c.packageName)) return

        val m = c.metadata
        var song = m?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        var artist = (m?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty()
        val app = appLabel(c.packageName)
        // لو العنوان لسه ما وصلش، اعرض اسم التطبيق فوراً وهيتحدّث لما العنوان يوصل
        if (song.isBlank()) song = app
        if (artist.isBlank()) artist = if (song == app) "قيد التشغيل" else app

        val bmp = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        t.key = keyOf(t)
        t.hadArt = bmp != null
        val icon = if (bmp != null) BitmapDrawable(resources, bmp)
        else try { packageManager.getApplicationIcon(c.packageName) } catch (e: Exception) { null }

        IslandBus.listener?.invoke(
            IslandData(
                song, artist, icon, c.sessionActivity,
                controller = c, durationMs = 5500, important = true, kind = Kind.MEDIA
            )
        )
    }

    private val takeOver get() = getSharedPreferences("prefs", MODE_PRIVATE).getBoolean("take_over", true)

    // لو التطبيق أعاد نشر نفس الإشعار بعد ما قفلناه، ما نعرضوش تاني (يمنع التكرار اللانهائي)
    private val recent = HashMap<String, Long>()

    /** يقفل إشعار التطبيق الأصلي عشان يظهر من الجزيرة بس */
    private fun takeOverNotification(sbn: StatusBarNotification) {
        try { cancelNotification(sbn.key) } catch (_: Exception) {}
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!IslandBus.running) return
        if (sbn.packageName == packageName) return
        if (isBlocked(sbn.packageName)) return

        val n = sbn.notification
        val isCall = n.category == Notification.CATEGORY_CALL
        // الموسيقى بتتعامل معاها الجلسات (MediaSession) فنتجاهل إشعارها
        if (n.category == Notification.CATEGORY_TRANSPORT) return
        if (sbn.isOngoing && !isCall) return

        // ملخص المجموعة: ما بيتعرضش في الجزيرة، لكن بنقفله عشان ما يفضلش في الشريط لوحده
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            if (takeOver && !isCall) takeOverNotification(sbn)
            return
        }

        // نقفل الأصلي فوراً قبل أي شغل تاني عشان ما يلحقش يظهر فوق الجزيرة
        // (المكالمات بنسيبها زي ما هي عشان شاشة الاتصال تفضل شغّالة)
        val takeIt = takeOver && !isCall
        if (takeIt) takeOverNotification(sbn)

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        if (takeIt) {
            val now = System.currentTimeMillis()
            val sig = sbn.key + "|" + title + "|" + text
            val last = recent[sig]
            recent.values.removeAll { now - it > 3000 }
            recent[sig] = now
            if (last != null && now - last < 1500) return
        }

        val icon = try {
            n.getLargeIcon()?.loadDrawable(this)
                ?: packageManager.getApplicationIcon(sbn.packageName)
        } catch (e: Exception) {
            null
        }

        // أزرار الإشعار (رد/رفض/تعليم كمقروء...) بدون أزرار الرد النصي
        val actions = n.actions
            ?.filter { it.actionIntent != null && it.remoteInputs.isNullOrEmpty() && !it.title.isNullOrBlank() }
            ?.take(2)
            ?.map { ActionItem(it.title.toString(), it.actionIntent) }
            ?: emptyList()

        IslandBus.listener?.invoke(
            IslandData(
                title, text, icon, n.contentIntent, actions,
                durationMs = if (isCall) 30000 else 4500,
                important = isCall,
                kind = if (isCall) Kind.CALL else Kind.NOTIFICATION
            )
        )
    }
}
