package com.auraledger.autobook.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.engine.PaymentParser

/**
 * 引擎二：全场景无障碍支付与 NFC 刷卡直读引擎
 * 支持：
 * - 支付宝 / 微信支付 / 云闪付 支付结果页
 * - 手机 NFC 交通卡刷卡弹出页（小米智能卡/华为钱包/OPPO/vivo 等刷卡动画浮层）
 * - 抖音、红果短剧、大众点评、美团、淘宝、京东、拼多多 应用内免密下单与半屏收银台弹窗
 */
class PaymentAccessibilityService : AccessibilityService() {

    private var lastScanTimeMs = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return

        // 快速跳过本软件自身、系统桌面、锁屏状态栏与输入法，零无谓耗电
        if (shouldSkipSystemPackage(pkg)) return

        // 280ms 节流保护，兼顾响应速度与省电
        val now = SystemClock.elapsedRealtime()
        if (now - lastScanTimeMs < 280L) return
        lastScanTimeMs = now

        val collectedTexts = ArrayList<String>(96)

        // 优先遍历所有交互窗口（解决抖音直播间、红果短剧、拼多多半屏弹窗 BottomSheet 不在主窗口的痛点！）
        val interactiveWindows = runCatching { windows }.getOrNull()
        if (!interactiveWindows.isNullOrEmpty()) {
            for (win in interactiveWindows) {
                val root = win.root ?: continue
                val rootPkg = root.packageName?.toString() ?: pkg
                if (shouldSkipSystemPackage(rootPkg)) continue
                try {
                    collectVisibleTexts(root, collectedTexts, depth = 0)
                } finally {
                    recycleLegacyNode(root)
                }
                if (collectedTexts.size >= 140) break
            }
        } else {
            val root = rootInActiveWindow ?: return
            try {
                collectVisibleTexts(root, collectedTexts, depth = 0)
            } finally {
                recycleLegacyNode(root)
            }
        }

        if (collectedTexts.isEmpty()) return

        val parsed = PaymentParser.parseAccessibilityNodes(pkg, collectedTexts) ?: return
        AuraLedgerApp.instance.coordinator.onPaymentCaptured(parsed)
    }

    private fun shouldSkipSystemPackage(pkg: String): Boolean {
        if (pkg == packageName) return true
        val lower = pkg.lowercase()
        // 注意：绝不跳过包含 wallet / nfc / tsmclient 的系统钱包应用！
        if (lower.contains("wallet") || lower.contains("nfc") || lower.contains("tsmclient")) {
            return false
        }
        return lower == "com.android.systemui" ||
            lower.contains("launcher") ||
            lower.contains("inputmethod") ||
            lower.contains(".ime") ||
            lower.contains("sohu.inputmethod") ||
            lower.contains("baidu.input") ||
            lower.contains("iflytek.inputmethod")
    }

    private fun collectVisibleTexts(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        depth: Int
    ) {
        if (node == null || depth > 28 || out.size >= 150) return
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

    private fun recycleLegacyNode(node: AccessibilityNodeInfo) {
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }

    override fun onInterrupt() {
        // 系统中断回调
    }
}
