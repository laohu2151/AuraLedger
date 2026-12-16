package com.auraledger.autobook.service

import android.app.Notification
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

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName ?: return

        // 仅监听三大目标支付 App，零隐私越界、极低功耗
        if (PayChannel.fromPackage(pkg) == null) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        val parsed = PaymentParser.parseNotification(
            packageName = pkg,
            title = title,
            text = text,
            bigText = bigText
        ) ?: return

        AuraLedgerApp.instance.coordinator.onPaymentCaptured(parsed)
    }
}
