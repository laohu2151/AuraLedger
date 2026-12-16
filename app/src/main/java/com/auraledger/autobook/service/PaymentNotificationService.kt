package com.auraledger.autobook.service

import android.app.Notification
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.data.model.PayChannel
import com.auraledger.autobook.engine.PaymentParser

/**
 * 引擎一：系统通知栏监听服务
 * 锁屏、后台或横幅弹出支付宝 / 微信支付 / 云闪付消费通知时毫秒级解析入账
 */
class PaymentNotificationService : NotificationListenerService() {

    // 拦截系统短时间重复刷新同一条通知（如分组摘要更新、进度刷新）
    private val recentSignatures = LinkedHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName ?: return

        // 1. 忽略常驻通知与分组汇总摘要通知（防止一条动账触发子通知+汇总通知双倍入账！）
        if (sbn.isOngoing) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        // 2. 仅监听三大目标支付 App
        if (PayChannel.fromPackage(pkg) == null) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().trim()

        val sig = "$pkg|$title|$text|$bigText"
        val nowElapsed = SystemClock.elapsedRealtime()
        synchronized(recentSignatures) {
            val prevTime = recentSignatures[sig]
            if (prevTime != null && nowElapsed - prevTime < 30_000L) {
                return
            }
            recentSignatures[sig] = nowElapsed
            if (recentSignatures.size > 60) {
                val oldestKey = recentSignatures.keys.firstOrNull()
                if (oldestKey != null) recentSignatures.remove(oldestKey)
            }
        }

        val parsed = PaymentParser.parseNotification(
            packageName = pkg,
            title = title,
            text = text,
            bigText = bigText
        ) ?: return

        AuraLedgerApp.instance.coordinator.onPaymentCaptured(parsed)
    }
}
