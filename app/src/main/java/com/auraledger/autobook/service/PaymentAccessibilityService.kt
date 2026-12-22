package com.auraledger.autobook.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.engine.PaymentParser

/**
 * 引擎二：全场景无障碍支付、淘宝/电商收银台与 NFC 刷卡直读引擎（v1.2.1 深度适配淘宝 DinamicX / Weex）
 * 核心增强：
 * 1. 尾随防丢帧扫描（Trailing-Edge Debounce）+ 页面切换延迟双补扫（+380ms / +950ms），
 *    彻底解决淘宝从「正在付款」切到「支付成功 / 买家已付款」时因动画帧节流漏扫最终画面的问题！
 * 2. 监听 TYPE_VIEW_CLICKED：点击「提交订单 / 立即付款 / 确认付款 / 免密支付」瞬间锁定实付金额快照。
 * 3. 支持高达 45 层深层视图树与阿里 DinamicX 合并长 contentDescription 拆解。
 */
class PaymentAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastScanTimeMs = 0L
    private var lastObservedAppPackage: String = ""

    private val trailingScanRunnable = Runnable {
        performWindowScan(lastObservedAppPackage)
    }
    private val delayedFollowUpShort = Runnable {
        performWindowScan(lastObservedAppPackage)
    }
    private val delayedFollowUpLong = Runnable {
        performWindowScan(lastObservedAppPackage)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (shouldSkipSystemPackage(pkg)) return

        lastObservedAppPackage = pkg
        val eventType = event.eventType
        val now = SystemClock.elapsedRealtime()

        when (eventType) {
            // 点击按钮（如淘宝点击「提交订单 / 立即支付 / 确认付款」）或页面切换：立即扫描不丢帧！
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                mainHandler.removeCallbacks(trailingScanRunnable)
                performWindowScan(pkg)
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                mainHandler.removeCallbacks(trailingScanRunnable)
                mainHandler.removeCallbacks(delayedFollowUpShort)
                mainHandler.removeCallbacks(delayedFollowUpLong)
                performWindowScan(pkg)
                // 淘宝 Weex / DinamicX / 内嵌支付宝结果页常在窗口打开后 300~900ms 才异步渲染出文字节点
                mainHandler.postDelayed(delayedFollowUpShort, 380L)
                mainHandler.postDelayed(delayedFollowUpLong, 950L)
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val elapsed = now - lastScanTimeMs
                if (elapsed >= 240L) {
                    mainHandler.removeCallbacks(trailingScanRunnable)
                    performWindowScan(pkg)
                } else {
                    // 冷却期内绝不直接丢弃，挂起一次尾随扫描确保画面静止后的最终状态 100% 被读取！
                    mainHandler.removeCallbacks(trailingScanRunnable)
                    mainHandler.postDelayed(trailingScanRunnable, (250L - elapsed).coerceAtLeast(60L))
                }
            }
        }
    }

    private fun performWindowScan(fallbackPkg: String) {
        lastScanTimeMs = SystemClock.elapsedRealtime()
        val collectedTexts = ArrayList<String>(160)
        var effectivePkg = fallbackPkg

        // 1. 优先读取当前主活动窗口（确保顶部标题与核心金额排在最前）
        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        val activePkg = activeRoot?.packageName?.toString().orEmpty()
        if (activeRoot != null) {
            if (activePkg.isNotEmpty() && !shouldSkipSystemPackage(activePkg)) {
                effectivePkg = activePkg
                try {
                    collectVisibleTexts(activeRoot, collectedTexts, depth = 0)
                } finally {
                    recycleLegacyNode(activeRoot)
                }
            } else {
                recycleLegacyNode(activeRoot)
            }
        }

        // 2. 补充遍历其他浮层交互窗口（覆盖淘宝内嵌支付宝半屏收银台、抖音/红果/拼多多 BottomSheet）
        val interactiveWindows = runCatching { windows }.getOrNull()
        if (!interactiveWindows.isNullOrEmpty() && collectedTexts.size < 240) {
            for (win in interactiveWindows) {
                val root = win.root ?: continue
                val rootPkg = root.packageName?.toString().orEmpty()
                if (rootPkg.isEmpty() || shouldSkipSystemPackage(rootPkg)) {
                    recycleLegacyNode(root)
                    continue
                }
                if (effectivePkg.isEmpty() || shouldSkipSystemPackage(effectivePkg)) {
                    effectivePkg = rootPkg
                }
                try {
                    collectVisibleTexts(root, collectedTexts, depth = 0)
                } finally {
                    recycleLegacyNode(root)
                }
                if (collectedTexts.size >= 260) break
            }
        }

        if (collectedTexts.isEmpty() || effectivePkg.isEmpty() || shouldSkipSystemPackage(effectivePkg)) {
            return
        }

        val parsed = PaymentParser.parseAccessibilityNodes(effectivePkg, collectedTexts) ?: return
        AuraLedgerApp.instance.coordinator.onPaymentCaptured(parsed)
    }

    private fun shouldSkipSystemPackage(pkg: String): Boolean {
        if (pkg == packageName) return true
        val lower = pkg.lowercase()
        // 绝不跳过手机 NFC 钱包与智能卡服务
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
        if (node == null || depth > 45 || out.size >= 260) return
        if (node.isVisibleToUser) {
            appendCleanSegments(node.text?.toString(), out)
            appendCleanSegments(node.contentDescription?.toString(), out)
        }
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            collectVisibleTexts(child, out, depth + 1)
        }
    }

    /**
     * 兼容阿里淘宝 DinamicX 引擎将整块视图合并进单条超长 contentDescription 的特性：
     * 按换行符或空白安全切分保留，不再因超过 70 字而误丢「合计: ￥xx.xx 提交订单」！
     */
    private fun appendCleanSegments(raw: String?, out: MutableList<String>) {
        if (raw.isNullOrBlank()) return
        val lines = raw.split('\n', '\r')
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val clipped = if (trimmed.length > 220) trimmed.take(220) else trimmed
            if (out.lastOrNull() != clipped) {
                out.add(clipped)
            }
        }
    }

    private fun recycleLegacyNode(node: AccessibilityNodeInfo) {
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() {
        mainHandler.removeCallbacksAndMessages(null)
    }
}
