package com.auraledger.autobook.service

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.data.model.PayChannel
import com.auraledger.autobook.engine.PaymentParser

/**
 * 引擎二：无障碍支付成功页直读服务
 * 解决部分线下扫码无推送通知痛点，亮屏付款完看到「支付成功」瞬间直接捕获！
 */
class PaymentAccessibilityService : AccessibilityService() {

    private var lastScanTimeMs = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (PayChannel.fromPackage(pkg) == null) return

        // 350ms 节流，防止页面动画帧频繁触发节点遍历耗电
        val now = SystemClock.elapsedRealtime()
        if (now - lastScanTimeMs < 350L) return
        lastScanTimeMs = now

        val root = rootInActiveWindow ?: return
        val collectedTexts = ArrayList<String>(48)
        try {
            collectVisibleTexts(root, collectedTexts, depth = 0)
        } finally {
            // Android API 33 以下兼容节点回收，高版本由 GC 自动管理
            @Suppress("DEPRECATION")
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
                root.recycle()
            }
        }

        val parsed = PaymentParser.parseAccessibilityNodes(pkg, collectedTexts) ?: return
        AuraLedgerApp.instance.coordinator.onPaymentCaptured(parsed)
    }

    private fun collectVisibleTexts(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        depth: Int
    ) {
        if (node == null || depth > 18 || out.size >= 80) return
        if (node.isVisibleToUser) {
            node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
            node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
                if (out.lastOrNull() != desc) out.add(desc)
            }
        }
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            collectVisibleTexts(child, out, depth + 1)
        }
    }

    override fun onInterrupt() {
        // 系统中断回调
    }
}
