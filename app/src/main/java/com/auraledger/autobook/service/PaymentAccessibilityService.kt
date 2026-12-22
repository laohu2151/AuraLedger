package com.auraledger.autobook.service

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.auraledger.autobook.AuraLedgerApp
import com.auraledger.autobook.data.model.AppEcosystem
import com.auraledger.autobook.engine.DiagnosticLogStore
import com.auraledger.autobook.engine.PaymentParser

/**
 * 引擎二：全场景无障碍支付、淘宝 DinamicX/UCWebView 虚拟节点与 NFC 刷卡直读引擎（v1.3.0 穿透增强版）
 * 核心突破：
 * 1. 解锁虚拟无障碍节点（Virtual Node）：淘宝 DinamicX、Weex、UCWebView 与内嵌支付宝 FlyBird
 *    创建的虚拟节点常默认 isVisibleToUser = false，现改用屏幕物理坐标区域（BoundsInScreen）智能判别，不再漏读！
 * 2. 多窗口独立隔离解析：前景半屏收银台弹窗与底层商品详情页分开独立解析，杜绝底层「加入购物车/推荐价格」干扰前景弹窗。
 * 3. 捕获事件自带文本与类名（event.text / event.className / Toast）：即便淘宝支付成功 H5 为纯画布无节点，
 *    也能通过窗口标题、Toast 或 PaySuccess Activity 类名配合确认订单快照 100% 完成入账！
 */
class PaymentAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastScanTimeMs = 0L
    private var lastObservedPkg: String = ""
    private var lastWindowClassName: String = ""
    private val tempRect = Rect()

    private val pulse1Runnable = Runnable { performMultiWindowScan(lastObservedPkg, lastWindowClassName, emptyList()) }
    private val pulse2Runnable = Runnable { performMultiWindowScan(lastObservedPkg, lastWindowClassName, emptyList()) }
    private val pulse3Runnable = Runnable { performMultiWindowScan(lastObservedPkg, lastWindowClassName, emptyList()) }
    private val trailingRunnable = Runnable { performMultiWindowScan(lastObservedPkg, lastWindowClassName, emptyList()) }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (shouldSkipSystemPackage(pkg)) return

        lastObservedPkg = pkg
        val eventType = event.eventType
        val clsName = event.className?.toString().orEmpty()
        val eventTexts = extractEventTexts(event)

        when (eventType) {
            // 1. 捕获点击提交/支付按钮（如点击淘宝「提交订单 / 免密支付 / 立即支付 / 确认付款」）
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                PaymentParser.onViewClicked(pkg, eventTexts)
                mainHandler.removeCallbacks(trailingRunnable)
                performMultiWindowScan(pkg, lastWindowClassName, eventTexts)
                scheduleFollowUpPulses()
            }

            // 2. 捕获应用内 Toast 弹窗（如淘宝/内嵌支付宝一闪而过的「支付成功 / 付款成功」Toast）
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                // 状态栏 Notification 已由 PaymentNotificationService 处理，这里专门捕获轻量 Toast 浮层
                if (event.parcelableData !is Notification && eventTexts.isNotEmpty()) {
                    PaymentParser.parseToastOrTransientEvent(pkg, clsName, eventTexts)?.let { parsed ->
                        AuraLedgerApp.instance.coordinator.onPaymentCaptured(parsed)
                        return
                    }
                    scheduleFollowUpPulses()
                }
            }

            // 3. 页面 / 弹窗切换（Activity / Dialog 打开或关闭）
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (clsName.isNotEmpty()) {
                    lastWindowClassName = clsName
                }
                performMultiWindowScan(pkg, lastWindowClassName, eventTexts)
                scheduleFollowUpPulses()
            }

            // 4. 页面局部刷新（带尾随防丢帧保护）
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastScanTimeMs
                if (elapsed >= 220L) {
                    mainHandler.removeCallbacks(trailingRunnable)
                    performMultiWindowScan(pkg, lastWindowClassName, eventTexts)
                } else {
                    mainHandler.removeCallbacks(trailingRunnable)
                    mainHandler.postDelayed(trailingRunnable, (230L - elapsed).coerceAtLeast(60L))
                }
            }
        }
    }

    private fun scheduleFollowUpPulses() {
        mainHandler.removeCallbacks(pulse1Runnable)
        mainHandler.removeCallbacks(pulse2Runnable)
        mainHandler.removeCallbacks(pulse3Runnable)
        // 多脉冲采样：覆盖 200ms 极速免密弹窗、550ms Weex 首屏、1200ms 异步 H5 完成页
        mainHandler.postDelayed(pulse1Runnable, 220L)
        mainHandler.postDelayed(pulse2Runnable, 600L)
        mainHandler.postDelayed(pulse3Runnable, 1250L)
    }

    private fun extractEventTexts(event: AccessibilityEvent): List<String> {
        val result = ArrayList<String>(6)
        event.text?.forEach { cs ->
            cs?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { result.add(it) }
        }
        event.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
            if (desc !in result) result.add(desc)
        }
        val src = runCatching { event.source }.getOrNull()
        if (src != null) {
            try {
                src.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it !in result }?.let { result.add(it) }
                src.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() && it !in result }?.let { result.add(it) }
            } finally {
                recycleLegacyNode(src)
            }
        }
        return result
    }

    /**
     * 逐窗口独立隔离扫描（前景弹窗与背景主页面互不污染，深度达 60 层、单窗口容量 600 节点）
     */
    private fun performMultiWindowScan(
        fallbackPkg: String,
        windowClassName: String,
        eventTexts: List<String>
    ) {
        lastScanTimeMs = SystemClock.elapsedRealtime()
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(720)
        val screenH = dm.heightPixels.coerceAtLeast(1280)

        val candidateWindows = ArrayList<Pair<String, List<String>>>(4)

        // 1. 遍历多交互窗口（按系统 Z 序从顶层浮层弹窗往下收集，每个窗口独立成组！）
        val interactiveWindows = runCatching { windows }.getOrNull()
        var activeRootCovered = false
        if (!interactiveWindows.isNullOrEmpty()) {
            for (win in interactiveWindows) {
                val root = win.root ?: continue
                val rootPkg = root.packageName?.toString().orEmpty()
                if (rootPkg.isEmpty() || shouldSkipSystemPackage(rootPkg)) {
                    recycleLegacyNode(root)
                    continue
                }
                if (win.isActive) activeRootCovered = true
                val nodes = ArrayList<String>(200)
                if (win.isActive && eventTexts.isNotEmpty()) {
                    nodes.addAll(eventTexts)
                }
                try {
                    collectWindowTexts(root, nodes, depth = 0, screenW = screenW, screenH = screenH)
                } finally {
                    recycleLegacyNode(root)
                }
                if (nodes.isNotEmpty()) {
                    candidateWindows.add(rootPkg to nodes)
                }
            }
        }

        // 2. 兜底读取 rootInActiveWindow（部分机型关闭多窗口列表时保证 100% 可读）
        if (!activeRootCovered || candidateWindows.isEmpty()) {
            val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
            if (activeRoot != null) {
                val rootPkg = activeRoot.packageName?.toString().orEmpty().ifEmpty { fallbackPkg }
                if (rootPkg.isNotEmpty() && !shouldSkipSystemPackage(rootPkg)) {
                    val nodes = ArrayList<String>(250)
                    if (eventTexts.isNotEmpty()) nodes.addAll(eventTexts)
                    try {
                        collectWindowTexts(activeRoot, nodes, depth = 0, screenW = screenW, screenH = screenH)
                    } finally {
                        recycleLegacyNode(activeRoot)
                    }
                    if (nodes.isNotEmpty()) {
                        candidateWindows.add(0, rootPkg to nodes)
                    }
                } else {
                    recycleLegacyNode(activeRoot)
                }
            } else if (eventTexts.isNotEmpty() && fallbackPkg.isNotEmpty() && !shouldSkipSystemPackage(fallbackPkg)) {
                candidateWindows.add(fallbackPkg to eventTexts)
            }
        }

        // 3. 逐个窗口送入解析器（一旦捕获成功立即入账返回）
        for ((winPkg, winNodes) in candidateWindows) {
            val parsed = PaymentParser.parseAccessibilityNodes(
                packageName = winPkg,
                nodeTexts = winNodes,
                windowClassName = windowClassName
            )
            if (parsed != null) {
                DiagnosticLogStore.log(
                    "无障碍入账",
                    "${parsed.merchant} -¥${String.format("%.2f", parsed.amountCents / 100.0)} (${parsed.inferredCategory.title})"
                )
                AuraLedgerApp.instance.coordinator.onPaymentCaptured(parsed)
                return
            }

            // 对重点电商/支付 App 记录简短扫描摘要，方便在「双擎中枢」实时观测
            if (AppEcosystem.isSupportedNotificationPackage(winPkg) && winNodes.size >= 2) {
                val label = AppEcosystem.getProfile(winPkg)?.appLabel ?: winPkg.substringAfterLast('.')
                val preview = winNodes.take(5).joinToString(" | ").take(60)
                val shortCls = windowClassName.substringAfterLast('.').take(22)
                DiagnosticLogStore.log("扫描[$label]", "窗=$shortCls 节点=${winNodes.size} [$preview]")
            }
        }
    }

    private fun shouldSkipSystemPackage(pkg: String): Boolean {
        if (pkg == packageName) return true
        val lower = pkg.lowercase()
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

    /**
     * 深度收集窗口文本（支持高达 60 层嵌套、600 节点容量，完美穿透淘宝 DinamicX / Weex / UCWebView 虚拟节点！）
     */
    private fun collectWindowTexts(
        node: AccessibilityNodeInfo?,
        out: MutableList<String>,
        depth: Int,
        screenW: Int,
        screenH: Int
    ) {
        if (node == null || depth > 60 || out.size >= 600) return

        if (isNodeOnScreenOrVirtual(node, screenW, screenH)) {
            appendCleanSegments(node.text?.toString(), out)
            appendCleanSegments(node.contentDescription?.toString(), out)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                appendCleanSegments(node.stateDescription?.toString(), out)
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            collectWindowTexts(child, out, depth + 1, screenW, screenH)
            if (node !== child) {
                recycleLegacyNode(child)
            }
            if (out.size >= 600) break
        }
    }

    /**
     * 关键兼容逻辑：
     * Android 原生 ViewGroup 已经排除了 View.GONE / INVISIBLE 的子控件；
     * 但淘宝 DinamicX、Weex、UCWebView 与支付宝 FlyBird 引擎生成的虚拟节点经常未调用 setVisibleToUser(true)，
     * 只要节点位于屏幕可视坐标范围内（或属于 WebView/虚拟节点），一律读取其文本！
     */
    private fun isNodeOnScreenOrVirtual(
        node: AccessibilityNodeInfo,
        screenW: Int,
        screenH: Int
    ): Boolean {
        if (node.isVisibleToUser) return true
        node.getBoundsInScreen(tempRect)
        if (tempRect.width() > 0 && tempRect.height() > 0) {
            return tempRect.right > 0 &&
                tempRect.bottom > 0 &&
                tempRect.left < screenW &&
                tempRect.top < screenH
        }
        val cls = node.className?.toString()?.lowercase().orEmpty()
        return cls.contains("webview") || cls.contains("uc") || cls.contains("weex") || cls.contains("dx")
    }

    private fun appendCleanSegments(raw: String?, out: MutableList<String>) {
        if (raw.isNullOrBlank()) return
        val lines = raw.split('\n', '\r')
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val clipped = if (trimmed.length > 240) trimmed.take(240) else trimmed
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
