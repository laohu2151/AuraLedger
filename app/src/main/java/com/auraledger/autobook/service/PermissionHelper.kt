package com.auraledger.autobook.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

data class EnginePermissionState(
    val notificationEnabled: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val overlayEnabled: Boolean = false
) {
    val activeCount: Int
        get() = listOf(notificationEnabled, accessibilityEnabled, overlayEnabled).count { it }
}

object PermissionHelper {

    fun checkPermissions(context: Context): EnginePermissionState {
        return EnginePermissionState(
            notificationEnabled = isNotificationListenerEnabled(context),
            accessibilityEnabled = isAccessibilityEnabled(context),
            overlayEnabled = Settings.canDrawOverlays(context)
        )
    }

    private fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val cn = ComponentName(context, PaymentNotificationService::class.java).flattenToString()
        return flat.contains(cn) || flat.contains(context.packageName)
    }

    private fun isAccessibilityEnabled(context: Context): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val cn = ComponentName(context, PaymentAccessibilityService::class.java).flattenToString()
        return enabledServices.contains(cn, ignoreCase = true)
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
