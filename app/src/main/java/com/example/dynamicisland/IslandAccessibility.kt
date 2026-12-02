package com.example.dynamicisland

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * خدمة وصول فاضية: مش بتقرا شاشة ولا بتستقبل أحداث.
 * سبب وجودها: نافذة TYPE_ACCESSIBILITY_OVERLAY بتترسم فوق شريط الحالة نفسه،
 * أما TYPE_APPLICATION_OVERLAY العادية فبتترسم "تحته" في معظم الأجهزة (ColorOS / MIUI...)
 * ولذلك الغطاء الأسود ماكانش بيخفي الشريط.
 */
class IslandAccessibility : AccessibilityService() {

    companion object {
        @Volatile var instance: IslandAccessibility? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        // النوافذ اتبنت بالخدمة دي، فلازم الجزيرة تتقفل وتتبني تاني لما الخدمة ترجع
        stopService(Intent(this, IslandService::class.java))
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
