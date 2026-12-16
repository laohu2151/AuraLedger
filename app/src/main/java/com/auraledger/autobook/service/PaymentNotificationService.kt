package com.auraledger.autobook.service

import android.app.Notification
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.data.model.AppEcosystem
import com.auraledger.autobook.engine.PaymentParser

/**
 * 引擎一：全生态通知栏监听服务
 * 锁屏/息屏/后台实时捕获：
 * - 支付宝、微信支付、云闪付动账通知
 * - 手机 NFC 交通卡息屏过闸/上车刷卡通知（小米/华为/荣耀/OPPO/vivo/三星钱包及智能卡服务）
 * - 抖音、红果短剧、美团、大众点评、淘宝、京东、拼多多支付成功通知
 */
class PaymentNotificationService : NotificationListenerService() {

    private val recentSignatures = LinkedHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName ?: return

        // 1. 忽略常驻通知与分组汇总摘要（防止单笔交易触发子通知+汇总通知双倍入账）
        if (sbn.isOngoing) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        // 2. 检查是否属于支付软件、手机 NFC 交通卡钱包或主流电商本地生活应用
        if (!AppEcosystem.isSupportedNotificationPackage(pkg)) return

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
            if (recentSignatures.size > 80) {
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
