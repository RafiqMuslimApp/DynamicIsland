package com.example.dynamicisland

import android.app.PendingIntent
import android.graphics.drawable.Drawable
import android.media.session.MediaController

data class ActionItem(val label: String, val intent: PendingIntent?)

enum class Kind { NOTIFICATION, CALL, MEDIA, CHARGING, TORCH }

data class IslandData(
    val title: String,
    val text: String,
    val icon: Drawable?,
    val intent: PendingIntent? = null,
    val actions: List<ActionItem> = emptyList(),
    val controller: MediaController? = null,
    val durationMs: Long = 4500,
    val important: Boolean = false,
    val kind: Kind = Kind.NOTIFICATION
)

object IslandBus {
    /** حدث جديد يتعرض (إشعار / مكالمة / موسيقى بدأت...) */
    var listener: ((IslandData) -> Unit)? = null

    /** حالة التشغيل: (المتحكم, شغّال؟) */
    var mediaListener: ((android.media.session.MediaController?, Boolean) -> Unit)? = null

    /** تخلّي NotifListener يعيد إعلان الموسيقى الشغّالة حالياً (لما الجزيرة تتشغّل بعد بدء الموسيقى) */
    var resync: (() -> Unit)? = null

    var running = false
}
