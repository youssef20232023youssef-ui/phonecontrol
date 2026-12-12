package com.phonecontrol.service

import android.service.notification.NotificationListenerService

class PhoneNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var instance: PhoneNotificationListener? = null
        val enabled: Boolean get() = instance != null
    }
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }
    override fun onDestroy() { instance = null; super.onDestroy() }
}
