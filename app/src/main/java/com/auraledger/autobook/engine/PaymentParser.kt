package com.auraledger.autobook.engine

import android.os.SystemClock
import com.auraledger.autobook.data.model.AppEcosystem
import com.auraledger.autobook.data.model.DetectSource
import com.auraledger.autobook.data.model.ExpenseCategory
import com.auraledger.autobook.data.model.PayChannel
import kotlin.math.roundToLong

data class ParsedPayment(
    val amountCents: Long,
    val merchant: String,
    val channel: PayChannel,
    val source: DetectSource,
    val inferredCategory: ExpenseCategory,
    val appFallbackCategory: ExpenseCategory = ExpenseCategory.OTHER,
    val rawSnippet: String
)

/**
 * 全生态智能解析器（v1.3.0 穿透增强版）：
 * 专项攻克淘宝/天猫（DinamicX 虚拟节点 + 极速收银台 FlyBird + UCWebView 无文本完成页），
 * 同时完整支持支付宝、微信支付、云闪付、手机 NFC 交通卡、京东、拼多多、抖音、红果短剧、美团、大众点评
 */
object PaymentParser {

    private data class PendingCheckoutSnapshot(
        val packageName: String,
        val amountCents: Long,
        val itemOrShopName: String?,
        val channelHint: PayChannel?,
        val submitClicked: Boolean = false,
        val submitClickedAtMs: Long = 0L,
        val createdElapsedMs: Long
    )

    @Volatile
    private var lastPendingCheckout: PendingCheckoutSnapshot? = null

    private val NON_EXPENSE_IGNORE_KEYWORDS = listOf(
        "验证码", "余额宝收益", "理财收益", "红包封面",
        "请求添加你为朋友", "退款成功", "已全额退款", "退款详情",
        "门禁卡", "钥匙卡", "模拟门卡", "车钥匙"
    )

    private val CASHIER_AUTH_STAGE_KEYWORDS = listOf(
        "输入密码", "请输入支付密码", "验证指纹", "请验证指纹", "面容识别", "刷脸支付", "指纹支付", "正在付款", "正在支付"
    )

    // 收银台待确认提交锚点（涵盖淘宝「确认订单 / 提交订单 / 免密支付 / 先用后付」、京东「京东收银台 / 白条支付」、内嵌支付宝「确认付款 / 立即付款」）
    private val CHECKOUT_STAGE_ANCHORS = listOf(
        "确认订单", "填写订单", "提交订单", "京东收银台", "支付宝收银台",
        "立即支付", "立即付款", "确认支付", "确认付款", "确认并支付",
        "白条支付", "打白条", "京东支付", "银行卡支付", "小金库支付",
        "极速支付", "极速付款", "免密支付", "免密付款", "先用后付", "0元下单", "去支付", "确认交易"
    )

    private val CLICK_SUBMIT_BUTTON_WORDS = listOf(
        "提交订单", "立即支付", "立即付款", "确认支付", "确认付款", "确认并支付",
        "免密支付", "免密付款", "极速支付", "极速付款", "先用后付", "0元下单", "白条支付", "京东支付"
    )

    // 放弃支付 / 支付失败 / 待付款未完成状态（一旦命中立即清空预备快照，严防取消付款后误记账！）
    private val UNPAID_ABORT_KEYWORDS = listOf(
        "等待买家付款", "待付款", "未付款", "继续付款", "去付款",
        "付款倒计时", "自动关闭", "交易关闭", "订单已取消",
        "确认要放弃付款", "放弃付款", "暂时放弃",
        "支付失败", "付款失败", "扣款失败", "余额不足", "密码错误", "重新输入"
    )

    private val BROWSING_KEYWORDS = listOf(
        "加入购物车", "领券购买", "发起拼单", "单独购买", "去结算"
    )

    private val HISTORY_DETAIL_PAGE_ANCHORS = listOf(
        "账单详情", "交易详情", "对此订单有疑问", "账单分类",
        "月度账单", "缴费记录", "户号管理"
    )

    private val SECONDARY_RECEIPT_HINTS = listOf(
        "已充值到账", "已销账", "缴费已到账", "燃气充值成功", "电费充值成功", "进站成功"
    )

    private val STRONG_SUCCESS_ANCHORS = listOf(
        "支付成功", "付款成功", "购买成功", "交易成功", "扣款成功", "已支付",
        "订单支付成功", "买单成功", "团购购买成功", "缴费成功",
        "开通成功", "解锁成功", "乘车扣费", "刷卡成功", "出站成功", "消费成功"
    )

    private val ORDER_PLACED_ANCHORS = listOf(
        "下单成功", "拼单成功", "支付完成", "感谢您在京东购物", "恭喜你", "恭喜您"
    )

    private val ORDER_COMPLETE_ACTION_HINTS = listOf(
        "查看订单", "订单详情", "返回首页", "继续逛逛", "继续逛", "再买一单", "完成", "查看券码", "去使用", "返回商家"
    )

    private val POST_CHECKOUT_PAID_STATUS_HINTS = listOf(
        "买家已付款", "等待卖家发货", "商家正在备货", "仓库正在处理", "包裹正在揽收", "预计送达", "正在出库"
    )

    // 仅在结果页截断下方推荐商品流（移除了容易出现在商品副标题里的通用词）
    private val RECOMMENDATION_CUTOFF_WORDS = listOf(
        "还可以买", "顺手买一件", "买过的人还买了", "你可能还喜欢",
        "猜你喜欢", "为你推荐", "相关推荐", "更多推荐", "看了又看"
    )

    private val NOTIFICATION_EXPENSE_KEYWORDS = listOf(
        "支出", "付款", "已付款", "支付", "消费", "扣费", "扣款", "成功支付",
        "交易提醒", "动账", "缴费", "刷卡", "出站", "过闸", "买单", "下单成功", "购买成功", "免密", "实付"
    )

    private val SPACED_DECIMAL_FIX_REGEX = Regex("""([0-9])\s*\.\s*([0-9]{1,2})""")

    private val BALANCE_NOISE_REGEX = Regex(
        """(?:卡内|卡片|账户|可用|当前)?余额\s*[：:]?\s*-?[¥￥]?\s*[0-9,]+(?:\.[0-9]{1,2})?\s*元?"""
    )

    private val DISCOUNT_NOISE_REGEX = Regex(
        """(?:官方立减|立减|共减|已减|优惠券?|店铺优惠|已优惠|已省|立省|省|返现|淘金币抵扣?|淘金币已抵|红包抵扣?|跨店满减|满减|原价|划线价)\s*[：:]?\s*-?[¥￥]?\s*[0-9,]+(?:\.[0-9]{1,2})?\s*元?"""
    )

    private val TOTAL_LABELED_AMOUNT_REGEX = Regex(
        """(?:实付款?|合计|总计|应付|小计|待支付|需付款|支付金额|付款金额|交易金额|立即支付|立即付款|确认付款|确认支付|免密支付|极速付款|白条支付)\s*[：:]?\s*[¥￥]?\s*([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"""
    )
    private val CURRENCY_PREFIX_REGEX =
        Regex("""(?<![0-9A-Za-z])[¥￥]\s*([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""")
    private val NEGATIVE_CURRENCY_REGEX =
        Regex("""-\s*[¥￥]\s*([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""")
    private val YUAN_SUFFIX_REGEX =
        Regex("""(?:支出|消费|付款|支付|金额|扣费|扣款|实付|缴费|合计|刷卡)[^0-9]{0,8}([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*元""")
    private val SIGNED_YUAN_REGEX =
        Regex("""-\s*([0-9]{1,5}(?:\.[0-9]{1,2})?)\s*元""")
    private val PLAIN_DECIMAL_YUAN_REGEX =
        Regex("""([0-9]{1,6}(?:,[0-9]{3})*\.[0-9]{1,2})\s*元?""")

    private val MERCHANT_LABEL_REGEX = Regex(
        """(?:收款方|商户名称|收款商户|交易对象|商品说明|商品名称|缴费项目|店铺|商家|向)\s*[：:]?\s*([^\n\r，。,；;｜|]{2,26})"""
    )

    /**
     * 记录用户点击了「提交订单 / 免密支付 / 确认付款」按钮（捕获按钮上自带的价格并激活快照）
     */
    fun onViewClicked(packageName: String, clickedTexts: List<String>) {
        if (clickedTexts.isEmpty()) return
        val joined = clickedTexts.joinToString(" ")
        if (CLICK_SUBMIT_BUTTON_WORDS.none { joined.contains(it) }) return

        val nowElapsed = SystemClock.elapsedRealtime()
        val prev = lastPendingCheckout?.takeIf { nowElapsed - it.createdElapsedMs <= 90_000L }
        val profile = AppEcosystem.getProfile(packageName)
        val clickedAmount = extractPrimaryScreenAmountCents(clickedTexts, isNfcWallet = false)
        val finalAmount = clickedAmount ?: prev?.amountCents

        if (finalAmount != null && finalAmount > 0L) {
            lastPendingCheckout = PendingCheckoutSnapshot(
                packageName = packageName,
                amountCents = finalAmount,
                itemOrShopName = prev?.itemOrShopName,
                channelHint = prev?.channelHint ?: profile?.defaultChannel,
                submitClicked = true,
                submitClickedAtMs = nowElapsed,
                createdElapsedMs = nowElapsed
            )
            DiagnosticLogStore.log(
                "点击付款",
                "${profile?.appLabel ?: packageName.substringAfterLast('.')} 锁定待付 ¥${String.format("%.2f", finalAmount / 100.0)}"
            )
        }
    }

    /**
     * 捕获应用内一闪而过的「支付成功 / 付款成功」Toast 浮层
     */
    fun parseToastOrTransientEvent(
        packageName: String,
        className: String,
        eventTexts: List<String>
    ): ParsedPayment? {
        val joined = eventTexts.joinToString(" ")
        if (UNPAID_ABORT_KEYWORDS.any { joined.contains(it) }) return null
        val isSuccessToast = STRONG_SUCCESS_ANCHORS.any { joined.contains(it) } ||
            ORDER_PLACED_ANCHORS.any { joined.contains(it) }
        if (!isSuccessToast) return null

        return parseAccessibilityNodes(packageName, eventTexts, className)
    }

    /**
     * 一、解析通知栏推送
     */
    fun parseNotification(
        packageName: String,
        title: String,
        text: String,
        bigText: String = ""
    ): ParsedPayment? {
        val profile = AppEcosystem.getProfile(packageName) ?: return null
        val isNfcWallet = AppEcosystem.isNfcWalletPackage(packageName)

        val combined = listOf(title, text, bigText)
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .trim()

        if (combined.isBlank()) return null
        if (NON_EXPENSE_IGNORE_KEYWORDS.any { combined.contains(it) }) return null
        if (CASHIER_AUTH_STAGE_KEYWORDS.any { combined.contains(it) }) return null
        if (SECONDARY_RECEIPT_HINTS.any { combined.contains(it) }) return null
        if (UNPAID_ABORT_KEYWORDS.any { combined.contains(it) }) return null
        if (combined.contains("收款到账") || combined.contains("二维码收款")) return null

        if (isNfcWallet && combined.contains("充值")) return null

        if (packageName == PayChannel.WECHAT.packageName) {
            val isOfficialWeChatPay = title.contains("微信支付") ||
                title.contains("微信收款") ||
                combined.contains("微信支付") ||
                combined.contains("扣费凭证") ||
                combined.contains("零钱支付") ||
                combined.contains("付款金额") ||
                combined.contains("免密支付")
            if (!isOfficialWeChatPay) return null
        }

        val hasExpenseHint = NOTIFICATION_EXPENSE_KEYWORDS.any { combined.contains(it) } ||
            (packageName == PayChannel.WECHAT.packageName && title.contains("微信支付") &&
                (combined.contains("¥") || combined.contains("￥")))
        if (!hasExpenseHint) return null

        val fixedSpacing = SPACED_DECIMAL_FIX_REGEX.replace(combined, "$1.$2")
        val sanitized = DISCOUNT_NOISE_REGEX.replace(BALANCE_NOISE_REGEX.replace(fixedSpacing, " "), " ")
        val amountCents = extractAmountCents(sanitized, allowSigned = isNfcWallet) ?: return null
        if (amountCents <= 0L) return null

        val detectedChannel = inferChannelFromText(combined, profile.defaultChannel, isNfcWallet)
        val rawMerchant = extractMerchantFromNotification(profile.appLabel, title, combined, isNfcWallet)
        val merchant = enrichMerchantWithPlatformAndScene(
            extractedMerchant = rawMerchant,
            appLabel = profile.appLabel,
            fullContext = combined,
            isNfcWallet = isNfcWallet
        )
        val category = ExpenseCategory.inferFromMerchant(
            merchant = merchant,
            rawText = combined,
            appFallback = profile.fallbackCategory
        )

        DiagnosticLogStore.log(
            "通知入账",
            "${profile.appLabel} -> $merchant -¥${String.format("%.2f", amountCents / 100.0)}"
        )

        return ParsedPayment(
            amountCents = amountCents,
            merchant = merchant,
            channel = detectedChannel,
            source = DetectSource.NOTIFICATION,
            inferredCategory = category,
            appFallbackCategory = profile.fallbackCategory,
            rawSnippet = combined.take(160)
        )
    }

    /**
     * 二、解析无障碍页面节点（v1.3.0 支持淘宝虚拟节点、Activity 类名判别与多窗口独立输入）
     */
    fun parseAccessibilityNodes(
        packageName: String,
        nodeTexts: List<String>,
        windowClassName: String = ""
    ): ParsedPayment? {
        val cleanNodes = nodeTexts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (cleanNodes.isEmpty() && windowClassName.isEmpty()) return null

        val fullJoined = cleanNodes.joinToString("\n")

        // 排除微信好友聊天界面误触
        if (packageName == PayChannel.WECHAT.packageName &&
            (fullJoined.contains("切换到按住说话") || fullJoined.contains("更多功能按钮"))
        ) {
            return null
        }

        if (NON_EXPENSE_IGNORE_KEYWORDS.any { fullJoined.contains(it) }) return null
        if (SECONDARY_RECEIPT_HINTS.any { fullJoined.contains(it) }) return null

        // 若用户取消支付退回「等待买家付款 / 待付款 / 确认要放弃付款 / 支付失败」，立即清空预备快照并中止！
        if (UNPAID_ABORT_KEYWORDS.any { fullJoined.contains(it) }) {
            lastPendingCheckout = null
            DiagnosticLogStore.log("取消付款", "检测到未完成/放弃付款页面，已清空快照")
            return null
        }

        val isNfcWallet = AppEcosystem.isNfcWalletPackage(packageName) ||
            (fullJoined.contains("刷卡成功") && (fullJoined.contains("卡") || fullJoined.contains("余额")))
        val profile = AppEcosystem.getProfile(packageName)
            ?: if (isNfcWallet) {
                AppEcosystem.AppProfile("NFC交通卡", PayChannel.NFC_TRANSIT, ExpenseCategory.TRANSPORT)
            } else {
                AppEcosystem.AppProfile("", PayChannel.PLATFORM_PAY, ExpenseCategory.OTHER)
            }

        // 阶段 A（不截断推荐词！确保页面最底部的「合计: ￥xx.xx + 提交订单」100% 被读取！）：
        // 检查是否处于「确认订单 / 收银台 / 密码指纹验证框」阶段
        val lowerWindowCls = windowClassName.lowercase()
        val isEmbeddedCashierWindow = lowerWindowCls.contains("mspcontainer") ||
            lowerWindowCls.contains("flybird") ||
            lowerWindowCls.contains("cashier")
        val isAuthDialog = CASHIER_AUTH_STAGE_KEYWORDS.any { fullJoined.contains(it) } ||
            (isEmbeddedCashierWindow && !STRONG_SUCCESS_ANCHORS.any { fullJoined.contains(it) })
        val isCheckoutStage = CHECKOUT_STAGE_ANCHORS.any { fullJoined.contains(it) } &&
            !STRONG_SUCCESS_ANCHORS.any { fullJoined.contains(it) }
        if (isAuthDialog || isCheckoutStage) {
            cachePendingCheckout(
                packageName = packageName,
                profile = profile,
                nodes = cleanNodes,
                joined = fullJoined,
                isNfcWallet = isNfcWallet,
                enteredCashierOrAuth = isAuthDialog || isEmbeddedCashierWindow
            )
            return null
        }

        if (isNfcWallet && fullJoined.contains("充值")) return null

        // 阶段 B：结果页截断下方「还可以买 / 猜你喜欢」推荐流，避免误读推荐商品价格
        val cutoffIdx = cleanNodes.indexOfFirst { node ->
            RECOMMENDATION_CUTOFF_WORDS.any { kw -> node.contains(kw) }
        }
        val topNodes = if (cutoffIdx >= 1) cleanNodes.subList(0, cutoffIdx) else cleanNodes
        val joined = topNodes.joinToString("\n")

        val nowElapsed = SystemClock.elapsedRealtime()
        val snapshot = lastPendingCheckout?.takeIf {
            nowElapsed - it.createdElapsedMs <= 90_000L &&
                isSameShoppingSession(it.packageName, packageName, profile.appLabel)
        }

        if (snapshot == null && HISTORY_DETAIL_PAGE_ANCHORS.any { joined.contains(it) }) {
            return null
        }

        // 5 维支付完成判定（专为淘宝 UCWebView / 极速收银台 / 京东 / 抖音全覆盖打造）：
        // 1) 明确成功文字（「支付成功」「购买成功」「付款成功」等）
        val hitStrongSuccess = STRONG_SUCCESS_ANCHORS.any { anchor ->
            topNodes.any { it.contains(anchor) }
        }
        // 2) 下单完成文字 + 动作按钮
        val hitOrderPlaced = ORDER_PLACED_ANCHORS.any { anchor ->
            topNodes.any { it.contains(anchor) }
        } && (ORDER_COMPLETE_ACTION_HINTS.any { act -> topNodes.any { it.contains(act) } } || snapshot != null)

        // 3) Activity / Window 类名直击（即使淘宝 PaySuccess 的 UCWebView 内部 0 文本节点，类名命中 + 刚过收银台快照即刻捕获！）
        val lowerCls = windowClassName.lowercase()
        val hitPaySuccessClassName = snapshot != null &&
            (lowerCls.contains("paysuccess") || lowerCls.contains("orderpaysuccess") ||
                lowerCls.contains("tradepayresult") || lowerCls.contains("payresult")) &&
            !lowerCls.contains("confirm")

        // 4) 顶部纯图片横幅无字，下方出现「查看订单/订单详情」+「返回首页/继续逛逛/继续逛」按钮
        val hitImageBannerButtons = snapshot != null &&
            topNodes.any { it.contains("查看订单") || it.contains("订单详情") } &&
            topNodes.any { it.contains("返回首页") || it.contains("继续逛") || it.contains("再买一单") }

        // 5) 免密/先用后付直接跳进订单已付款待发货页
        val hitDirectPaidOrderStatus = snapshot != null &&
            POST_CHECKOUT_PAID_STATUS_HINTS.any { status -> topNodes.any { it.contains(status) } }

        // 6) 终极兜底（专克淘宝 UCWebView 0 文本黑盒完成页）：
        // 若用户刚刚明确点击了「提交订单/免密支付」或进入了内嵌支付宝收银台（submitClicked=true），
        // 500ms~25秒内已退出收银台并跳入了淘宝/天猫/京东新结果窗口（非主桌面Tab、非浏览商品、无任何取消/未付/报错词），直接凭快照完成记账！
        val isHomeTabBarVisible = topNodes.contains("首页") &&
            (topNodes.contains("购物车") || topNodes.contains("我的淘宝") || topNodes.contains("我的"))
        val ecommercePkgs = setOf(
            "com.taobao.taobao", "com.tmall.wireless", "com.taobao.litetao",
            "com.alibaba.wireless", "com.jingdong.app.mall", "com.xunmeng.pinduoduo"
        )
        val hitOpaqueWebViewPostSubmit = snapshot != null &&
            snapshot.submitClicked &&
            packageName in ecommercePkgs &&
            (nowElapsed - snapshot.submitClickedAtMs) in 500L..25_000L &&
            !isHomeTabBarVisible &&
            BROWSING_KEYWORDS.none { joined.contains(it) }

        if (!hitStrongSuccess && !hitOrderPlaced && !hitPaySuccessClassName &&
            !hitImageBannerButtons && !hitDirectPaidOrderStatus && !hitOpaqueWebViewPostSubmit
        ) {
            return null
        }

        if (!hitStrongSuccess && !hitPaySuccessClassName && !hitImageBannerButtons &&
            !hitDirectPaidOrderStatus && !hitOpaqueWebViewPostSubmit &&
            BROWSING_KEYWORDS.any { joined.contains(it) }
        ) {
            return null
        }

        val directAmountCents = extractPrimaryScreenAmountCents(topNodes, isNfcWallet)
        val amountCents = when {
            (hitPaySuccessClassName || hitImageBannerButtons || hitDirectPaidOrderStatus || hitOpaqueWebViewPostSubmit) && snapshot != null ->
                if (hitStrongSuccess && directAmountCents != null) directAmountCents else snapshot.amountCents
            directAmountCents != null && directAmountCents > 0L -> directAmountCents
            snapshot != null -> snapshot.amountCents
            else -> return null
        }
        if (amountCents <= 0L) return null

        val consumedSnapshot = snapshot
        if (consumedSnapshot != null) {
            lastPendingCheckout = null
        }

        val detectedChannel = consumedSnapshot?.channelHint
            ?: inferChannelFromText(joined, profile.defaultChannel, isNfcWallet)

        val screenMerchant = extractMerchantFromNodes(profile.appLabel, topNodes, isNfcWallet)
        val baseMerchant = when {
            !consumedSnapshot?.itemOrShopName.isNullOrBlank() && isGenericMerchantText(screenMerchant) ->
                consumedSnapshot!!.itemOrShopName!!
            else -> screenMerchant
        }

        val finalMerchant = enrichMerchantWithPlatformAndScene(
            extractedMerchant = baseMerchant,
            appLabel = profile.appLabel,
            fullContext = joined,
            isNfcWallet = isNfcWallet
        )
        val category = ExpenseCategory.inferFromMerchant(
            merchant = finalMerchant,
            rawText = joined,
            appFallback = profile.fallbackCategory
        )

        return ParsedPayment(
            amountCents = amountCents,
            merchant = finalMerchant,
            channel = detectedChannel,
            source = DetectSource.ACCESSIBILITY,
            inferredCategory = category,
            appFallbackCategory = profile.fallbackCategory,
            rawSnippet = topNodes.take(12).joinToString(" | ")
        )
    }

    private fun isSameShoppingSession(snapshotPkg: String, currentPkg: String, currentLabel: String): Boolean {
        if (snapshotPkg == currentPkg) return true
        val aliGroup = setOf(
            "com.taobao.taobao", "com.tmall.wireless", "com.taobao.litetao",
            "com.taobao.idlefish", "com.alibaba.wireless", "com.eg.android.AlipayGphone"
        )
        val jdGroup = setOf(
            "com.jingdong.app.mall", "com.jd.jdlite", "com.jd.jrapp",
            "com.tencent.mm", "com.unionpay"
        )
        if (snapshotPkg in aliGroup && currentPkg in aliGroup) return true
        if (snapshotPkg in jdGroup && currentPkg in jdGroup) return true
        return currentLabel.isNotEmpty() && snapshotPkg.isNotEmpty()
    }

    private fun cachePendingCheckout(
        packageName: String,
        profile: AppEcosystem.AppProfile,
        nodes: List<String>,
        joined: String,
        isNfcWallet: Boolean,
        enteredCashierOrAuth: Boolean = false
    ) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val prev = lastPendingCheckout?.takeIf { nowElapsed - it.createdElapsedMs <= 75_000L }

        val cents = extractPrimaryScreenAmountCents(nodes, isNfcWallet) ?: prev?.amountCents ?: return
        if (cents <= 0L) return

        val channelHint = inferChannelFromText(joined, profile.defaultChannel, isNfc = false)
        val extractedItem = extractMerchantFromNodes(profile.appLabel, nodes, isNfc = false)
            .takeIf { !isGenericMerchantText(it) }
        val preservedItem = extractedItem ?: prev?.itemOrShopName
        val isSubmitted = (prev?.submitClicked == true) || enteredCashierOrAuth
        val submittedAt = when {
            enteredCashierOrAuth -> nowElapsed
            prev?.submitClicked == true -> prev.submitClickedAtMs
            else -> 0L
        }

        lastPendingCheckout = PendingCheckoutSnapshot(
            packageName = packageName,
            amountCents = cents,
            itemOrShopName = preservedItem,
            channelHint = channelHint,
            submitClicked = isSubmitted,
            submitClickedAtMs = submittedAt,
            createdElapsedMs = nowElapsed
        )

        DiagnosticLogStore.log(
            "预备快照",
            "${profile.appLabel.ifBlank { "收银台" }} 实付=¥${String.format("%.2f", cents / 100.0)} 商品=${preservedItem ?: "待补全"}"
        )
    }

    private fun inferChannelFromText(
        text: String,
        defaultChannel: PayChannel,
        isNfc: Boolean
    ): PayChannel {
        if (isNfc || text.contains("NFC") || text.contains("互联互通卡") ||
            (text.contains("一卡通") && text.contains("余额"))
        ) {
            return PayChannel.NFC_TRANSIT
        }
        return when {
            defaultChannel in listOf(PayChannel.ALIPAY, PayChannel.WECHAT, PayChannel.UNIONPAY) &&
                !text.contains("微信支付") && !text.contains("云闪付") -> defaultChannel
            text.contains("微信支付") || text.contains("微信免密") -> PayChannel.WECHAT
            text.contains("云闪付") -> PayChannel.UNIONPAY
            text.contains("支付宝") || text.contains("花呗") -> PayChannel.ALIPAY
            text.contains("抖音支付") || text.contains("抖音月付") -> PayChannel.DOUYIN_PAY
            else -> defaultChannel
        }
    }

    private fun enrichMerchantWithPlatformAndScene(
        extractedMerchant: String,
        appLabel: String,
        fullContext: String,
        isNfcWallet: Boolean
    ): String {
        if (isNfcWallet) {
            val cardName = Regex("""([^\s，。,：:0-9¥￥]{2,12}(?:通|交通卡|互联互通卡|乘车卡))""")
                .find(fullContext)?.groupValues?.get(1)
            val tripType = when {
                fullContext.contains("地铁") || fullContext.contains("轨道") || fullContext.contains("出站") -> "地铁刷卡"
                fullContext.contains("公交") -> "公交刷卡"
                else -> "刷卡出行"
            }
            return if (!cardName.isNullOrBlank()) "NFC · $cardName" else "NFC交通卡 · $tripType"
        }

        val isGeneric = isGenericMerchantText(extractedMerchant)

        val utilityTag = when {
            fullContext.contains("燃气") || fullContext.contains("煤气") || fullContext.contains("天然气") -> "生活缴费 · 燃气费"
            fullContext.contains("电费") || fullContext.contains("电网") || fullContext.contains("供电") -> "生活缴费 · 电费"
            fullContext.contains("水费") || fullContext.contains("水务") || fullContext.contains("供水") -> "生活缴费 · 水费"
            fullContext.contains("话费") || fullContext.contains("流量充值") -> "生活缴费 · 话费充值"
            fullContext.contains("物业费") -> "生活缴费 · 物业费"
            else -> null
        }
        if (utilityTag != null && isGeneric) return utilityTag

        val platformBrands = listOf(
            "红果短剧", "抖音", "大众点评", "美团外卖", "美团",
            "淘宝", "天猫", "淘特", "1688", "闲鱼", "京东", "拼多多", "唯品会", "小红书", "快手"
        )
        val matchedBrand = platformBrands.firstOrNull { brand ->
            appLabel.contains(brand) || fullContext.contains(brand)
        }

        if (matchedBrand != null) {
            if (isGeneric) return "$matchedBrand · 购物订单"
            if (!extractedMerchant.contains(matchedBrand)) {
                return "$matchedBrand · $extractedMerchant".take(26)
            }
        }

        return extractedMerchant
    }

    private fun extractAmountCents(sanitizedText: String, allowSigned: Boolean): Long? {
        val rawNumber = TOTAL_LABELED_AMOUNT_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: CURRENCY_PREFIX_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: YUAN_SUFFIX_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: (if (allowSigned) NEGATIVE_CURRENCY_REGEX.find(sanitizedText)?.groupValues?.get(1) else null)
            ?: (if (allowSigned) SIGNED_YUAN_REGEX.find(sanitizedText)?.groupValues?.get(1) else null)
            ?: PLAIN_DECIMAL_YUAN_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: return null
        return parseYuanStringToCents(rawNumber)
    }

    /**
     * 提取页面主实付金额：
     * 1. 修复 `["合计：", "￥29.90"]` 相邻整串价格此前未命中标签优先级的漏洞！
     * 2. 修复 `"29 . 90"` 小数点带空格、以及 `["￥", "29", ".", "90"]` 四段拆分。
     * 3. 从底部往上优先查找「实付款 / 合计 / 立即支付 / 免密支付」紧邻的最终结算额，避开上方商品划线单价。
     */
    private fun extractPrimaryScreenAmountCents(nodes: List<String>, isNfcWallet: Boolean): Long? {
        val scrubbedNodes = nodes
            .map { raw ->
                val fixedDec = SPACED_DECIMAL_FIX_REGEX.replace(raw, "$1.$2")
                val noBalance = BALANCE_NOISE_REGEX.replace(fixedDec, " ")
                val noDiscount = DISCOUNT_NOISE_REGEX.replace(noBalance, " ")
                val cleaned = if (!isNfcWallet) {
                    noDiscount.replace(Regex("""-\s*[¥￥]\s*[0-9,]+(?:\.[0-9]{1,2})?"""), " ")
                } else {
                    noDiscount
                }
                cleaned.trim()
            }
            .filter { it.isNotEmpty() }

        // 1. 最高优先级：从页面底部往上匹配「实付款 / 合计 / 应付 / 立即支付 / 免密支付」所在处或紧邻后续节点的价格！
        val totalLabels = listOf(
            "实付款", "实付", "合计", "应付", "总计", "小计", "待支付", "需付款",
            "支付金额", "付款金额", "交易金额", "立即支付", "立即付款", "确认付款", "确认支付", "免密支付", "极速付款", "白条支付"
        )
        for (i in scrubbedNodes.indices.reversed()) {
            val cur = scrubbedNodes[i]
            if (totalLabels.any { cur.contains(it) }) {
                extractAmountNearLabel(scrubbedNodes, i)?.let { return it }
            }
        }

        // 2. 扫描货币符号价格（支持 ["￥", "29", ".", "90"] / ["¥", "29", ".90"] / "¥29.90"）
        for (i in scrubbedNodes.indices) {
            stitchSplitPriceAt(scrubbedNodes, i)?.let { return it }
            CURRENCY_PREFIX_REGEX.find(scrubbedNodes[i])?.groupValues?.get(1)?.let { num ->
                val stitched = tryAppendSplitDecimal(num, scrubbedNodes, i + 1)
                parseYuanStringToCents(stitched)?.let { return it }
            }
            if (isNfcWallet) {
                NEGATIVE_CURRENCY_REGEX.find(scrubbedNodes[i])?.groupValues?.get(1)?.let { num ->
                    parseYuanStringToCents(num)?.let { return it }
                }
            }
        }

        // 3. 兼容 "消费 2.00 元" 或 NFC "-4.00元"
        for (node in scrubbedNodes) {
            YUAN_SUFFIX_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                parseYuanStringToCents(num)?.let { return it }
            }
            if (isNfcWallet) {
                SIGNED_YUAN_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                    parseYuanStringToCents(num)?.let { return it }
                }
            }
            PLAIN_DECIMAL_YUAN_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                parseYuanStringToCents(num)?.let { return it }
            }
        }
        return null
    }

    /**
     * 在「合计 / 实付款」节点本身或其紧随的 1~3 个相邻节点中提取金额：
     * 全面覆盖：
     * - ["合计: ￥29.90"]
     * - ["合计：", "￥29.90"] （此前漏掉的高频布局！）
     * - ["合计", "：", "￥29.90"]
     * - ["实付款", "29.90"]
     * - ["合计:", "￥", "29", ".", "90"]
     */
    private fun extractAmountNearLabel(nodes: List<String>, labelIdx: Int): Long? {
        val cur = nodes[labelIdx]
        TOTAL_LABELED_AMOUNT_REGEX.find(cur)?.groupValues?.get(1)?.let { num ->
            val stitched = tryAppendSplitDecimal(num, nodes, labelIdx + 1)
            parseYuanStringToCents(stitched)?.let { return it }
        }
        CURRENCY_PREFIX_REGEX.find(cur)?.groupValues?.get(1)?.let { num ->
            val stitched = tryAppendSplitDecimal(num, nodes, labelIdx + 1)
            parseYuanStringToCents(stitched)?.let { return it }
        }

        for (offset in 1..2) {
            val idx = labelIdx + offset
            if (idx !in nodes.indices) break
            val target = nodes[idx]
            // 若隔了一个冒号 ":" 继续往后看
            if (target == ":" || target == "：") continue

            stitchSplitPriceAt(nodes, idx)?.let { return it }
            CURRENCY_PREFIX_REGEX.find(target)?.groupValues?.get(1)?.let { num ->
                val stitched = tryAppendSplitDecimal(num, nodes, idx + 1)
                parseYuanStringToCents(stitched)?.let { return it }
            }
            if (target.matches(Regex("""^[0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?\s*元?$"""))) {
                val cleanNum = target.removeSuffix("元").trim()
                val stitched = tryAppendSplitDecimal(cleanNum, nodes, idx + 1)
                parseYuanStringToCents(stitched)?.let { return it }
            }
        }
        return null
    }

    private fun tryAppendSplitDecimal(baseNum: String, nodes: List<String>, nextIndex: Int): String {
        if (baseNum.contains(".") && !baseNum.endsWith(".")) return baseNum
        val next1 = nodes.getOrNull(nextIndex)?.trim() ?: return baseNum.trimEnd('.')
        val next2 = nodes.getOrNull(nextIndex + 1)?.trim()
        return when {
            !baseNum.contains(".") && next1.matches(Regex("""^\.[0-9]{1,2}$""")) -> "$baseNum$next1"
            !baseNum.contains(".") && next1 == "." && next2 != null && next2.matches(Regex("""^[0-9]{1,2}$""")) ->
                "$baseNum.$next2"
            baseNum.endsWith(".") && next1.matches(Regex("""^[0-9]{1,2}$""")) -> "$baseNum$next1"
            else -> baseNum.trimEnd('.')
        }
    }

    private fun stitchSplitPriceAt(nodes: List<String>, index: Int): Long? {
        if (index !in nodes.indices) return null
        val sym = nodes[index].replace("-", "").trim()
        if (sym != "¥" && sym != "￥") return null

        val intPart = nodes.getOrNull(index + 1)?.trim() ?: return null
        if (!intPart.matches(Regex("""^[0-9]{1,6}(?:,[0-9]{3})*\.?(?:[0-9]{1,2})?$"""))) return null

        val stitched = tryAppendSplitDecimal(intPart, nodes, index + 2)
        return parseYuanStringToCents(stitched)
    }

    private fun parseYuanStringToCents(raw: String): Long? {
        val normalized = raw.replace(",", "").trim()
        val value = normalized.toDoubleOrNull() ?: return null
        if (value <= 0.0 || value > 5_000_000.0) return null
        return (value * 100.0).roundToLong()
    }

    private fun extractMerchantFromNotification(
        appLabel: String,
        title: String,
        combined: String,
        isNfc: Boolean
    ): String {
        if (isNfc) return title.ifBlank { "NFC交通卡" }

        MERCHANT_LABEL_REGEX.find(combined)?.groupValues?.get(1)?.trim()?.let { matched ->
            val cleaned = cleanMerchantText(matched)
            if (cleaned.isNotEmpty()) return cleaned
        }

        Regex("""在\s*([^\s，。,：:0-9¥￥]{2,20})\s*(?:消费|付款|支付|买单)""")
            .find(combined)?.groupValues?.get(1)?.let {
                return cleanMerchantText(it)
            }

        val cleanTitle = title.trim()
        val genericTitles = listOf("支付宝", "微信支付", "云闪付", "交易提醒", "动账通知", "订单支付成功", "支付成功")
        if (cleanTitle.isNotEmpty() && genericTitles.none { cleanTitle == it || cleanTitle.contains("动账") }) {
            return cleanMerchantText(cleanTitle)
        }

        return "${appLabel.ifBlank { "自动" }}消费"
    }

    private fun extractMerchantFromNodes(
        appLabel: String,
        nodes: List<String>,
        isNfc: Boolean
    ): String {
        if (isNfc) {
            val cardNode = nodes.firstOrNull {
                it.contains("通") || it.contains("交通卡") || it.contains("乘车")
            }
            return cardNode?.take(20) ?: "NFC交通卡"
        }

        val labelKeys = setOf("收款方", "商户名称", "收款商户", "商家名称", "商品说明", "商品名称", "缴费项目", "店铺名称", "交易对象")
        for (i in 0 until nodes.size - 1) {
            val key = nodes[i].removeSuffix("：").removeSuffix(":")
            if (key in labelKeys) {
                val candidate = cleanMerchantText(nodes[i + 1])
                if (isPlausibleMerchantNode(candidate)) return candidate
            }
            MERCHANT_LABEL_REGEX.find(nodes[i])?.groupValues?.get(1)?.let { inlineVal ->
                val candidate = cleanMerchantText(inlineVal)
                if (isPlausibleMerchantNode(candidate)) return candidate
            }
        }

        val skipUiWords = setOf(
            "确认订单", "填写订单", "提交订单", "支付成功", "付款成功", "交易成功", "缴费成功", "下单成功", "购买成功",
            "订单支付成功", "买单成功", "买家已付款", "等待卖家发货", "京东收银台", "支付宝收银台",
            "完成", "返回商家", "查看账单", "查看详情", "查看订单", "订单详情", "继续逛逛", "继续逛", "返回首页", "再买一单",
            "付款方式", "支付方式", "零钱", "花呗", "云闪付", "微信支付", "支付宝", "抖音支付", "抖音月付", "多多支付", "先用后付",
            "立即支付", "立即付款", "确认付款", "确认支付", "免密支付", "白条支付", "京东支付",
            "¥", "￥", ".", ":", "：", "关闭", "返回", "实付金额", "实付款", "实付", "合计", "去使用", "查看券码", "默认"
        )
        val candidate = nodes.firstOrNull { node ->
            node !in skipUiWords &&
                isPlausibleMerchantNode(node) &&
                !CURRENCY_PREFIX_REGEX.containsMatchIn(node) &&
                !PLAIN_DECIMAL_YUAN_REGEX.containsMatchIn(node)
        }
        return candidate?.let { cleanMerchantText(it) } ?: "${appLabel.ifBlank { "快捷" }}消费"
    }

    private fun isGenericMerchantText(text: String): Boolean {
        val genericHints = listOf("自动入账", "消费", "支付成功", "下单成功", "购买成功", "交易提醒", "动账", "购物订单")
        return text.length <= 2 || genericHints.any { text.endsWith(it) && text.length <= 8 }
    }

    private fun isPlausibleMerchantNode(text: String): Boolean {
        if (text.length !in 2..28) return false
        if (text.all { it.isDigit() || it == '.' || it == '-' || it == ':' || it == ' ' }) return false
        if (Regex("""1[3-9][0-9*]{5}[0-9]{4}""").containsMatchIn(text)) return false
        val noise = listOf(
            "优惠", "立减", "共减", "已省", "淘金币", "积分", "红包", "广告", "摇一摇", "关注",
            "查看", "完成", "银行卡", "预计", "发货", "送达", "客服", "分享", "运费险", "退货运费",
            "收货人", "默认地址", "省", "街道", "自治区", "输入密码", "验证指纹", "共1件", "共2件"
        )
        return noise.none { text.contains(it) }
    }

    private fun cleanMerchantText(raw: String): String {
        return raw
            .replace(Regex("""(付款|消费|支付|缴费)[0-9.,]+元?.*$"""), "")
            .trim(' ', '：', ':', '-', '—', '·')
            .take(26)
    }
}
