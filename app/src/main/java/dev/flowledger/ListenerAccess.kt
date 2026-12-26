package dev.flowledger

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService

private fun Context.listenerComponent() = ComponentName(this, PaymentListener::class.java)

fun Context.listenerAccess(): Boolean {
    if (connected) return true
    val component = listenerComponent()
    if (Build.VERSION.SDK_INT >= 27 && runCatching {
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component)
    }.getOrDefault(false)) return true
    // Some vendor builds only expose the enabled component list. Never match by app label.
    return runCatching {
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
    }.getOrDefault(false)
}

private var nextAttempt = 0L
fun Context.reconnectListener(manual: Boolean = false): Boolean {
    val now = SystemClock.elapsedRealtime()
    if (connected || (!manual && now < nextAttempt) || !listenerAccess()) return false
    nextAttempt = now + 10000L
    return runCatching {
        NotificationListenerService.requestRebind(listenerComponent())
    }.isSuccess
}

fun MainActivity.openListenerSettings(): Boolean {
    if (Build.VERSION.SDK_INT >= 30 && runCatching {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listenerComponent().flattenToString()))
    }.isSuccess) return true
    return runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.isSuccess
}
