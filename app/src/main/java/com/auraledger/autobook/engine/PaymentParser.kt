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
 * 全生态智能解析器（v1.2.1 专项攻克淘宝/天猫内嵌支付宝收银台、DinamicX 合并文本与免密/先用后付跳转）：
 * 覆盖：淘宝、天猫、京东、拼多多、抖音、红果短剧、大众点评、美团 + 支付宝、微信支付、云闪付 + 手机 NFC 交通卡
 */
object PaymentParser {

    /**
     * 收银台预备快照：
     * 淘宝下单时通常先在「确认订单 / 支付宝极速收银台」展示实付金额，付款完成后跳回的「支付成功 / 买家已付款」页
     * 往往只显示图片横幅或按钮而不再重复展示金额（且支付宝默认不对淘宝订单发通知栏推送）。
     * 通过此快照可在完成页 100% 精准回溯金额与商品名，并在记账后立即销毁防止二次触发！
     */
    private data class PendingCheckoutSnapshot(
        val packageName: String,
        val amountCents: Long,
        val itemOrShopName: String?,
        val channelHint: PayChannel?,
        val createdElapsedMs: Long
    )

    @Volatile
    private var lastPendingCheckout: PendingCheckoutSnapshot? = null

    // 绝对非消费排除词（门禁卡、收益、退款、聊天加好友）
    private val NON_EXPENSE_IGNORE_KEYWORDS = listOf(
        "验证码", "余额宝收益", "理财收益", "红包封面",
        "请求添加你为朋友", "退款成功", "已全额退款", "退款详情",
        "门禁卡", "钥匙卡", "模拟门卡", "车钥匙"
    )

    // 正在输入密码 / 指纹核身弹窗（此时缓存收银台金额快照，但绝不提前入账）
    private val CASHIER_AUTH_STAGE_KEYWORDS = listOf(
        "输入密码", "请输入支付密码", "验证指纹", "请验证指纹", "面容识别", "刷脸支付", "指纹支付"
    )

    // 收银台待确认提交锚点（涵盖淘宝「提交订单」、京东「填写订单 / 京东收银台 / 白条支付」、内嵌支付宝「确认付款 / 免密支付 / 先用后付」）
    private val CHECKOUT_STAGE_ANCHORS = listOf(
        "确认订单", "填写订单", "提交订单", "京东收银台",
        "立即支付", "立即付款", "确认支付", "确认付款",
        "白条支付", "打白条", "京东支付", "银行卡支付", "小金库支付",
        "极速支付", "极速付款", "免密支付", "免密付款", "先用后付", "0元下单", "去支付", "确认交易"
    )

    // 取消支付 / 待付款未完成页特征词（一旦命中说明用户放弃了付款，绝不误记！）
    private val UNPAID_ABORT_KEYWORDS = listOf(
        "等待买家付款", "待付款", "未付款", "继续付款", "去付款",
        "付款倒计时", "自动关闭", "交易关闭", "订单已取消"
    )

    // 商品浏览页 / 购物车特征词（仅在未命中支付成功锚点时用于排除）
    private val BROWSING_KEYWORDS = listOf(
        "加入购物车", "领券购买", "发起拼单", "单独购买", "去结算"
    )

    // 历史账单列表/详情特征词（当无近期收银台快照时，防止翻看旧账单重复入账）
    private val HISTORY_DETAIL_PAGE_ANCHORS = listOf(
        "账单详情", "交易详情", "对此订单有疑问", "账单分类",
        "月度账单", "缴费记录", "户号管理"
    )

    // 排除二次销账通知与 NFC 进站 0 元通知
    private val SECONDARY_RECEIPT_HINTS = listOf(
        "已充值到账", "已销账", "缴费已到账", "燃气充值成功", "电费充值成功", "进站成功"
    )

    // 强支付成功锚点（含淘宝「支付成功」「购买成功」「付款成功」）
    private val STRONG_SUCCESS_ANCHORS = listOf(
        "支付成功", "付款成功", "购买成功", "交易成功", "扣款成功", "已支付",
        "订单支付成功", "买单成功", "团购购买成功", "缴费成功",
        "开通成功", "解锁成功", "乘车扣费", "刷卡成功", "出站成功", "消费成功"
    )

    // 电商下单完成锚点
    private val ORDER_PLACED_ANCHORS = listOf(
        "下单成功", "拼单成功", "支付完成", "感谢您在京东购物", "恭喜你"
    )

    // 淘宝/天猫/拼多多/京东完成页标志按钮
    private val ORDER_COMPLETE_ACTION_HINTS = listOf(
        "查看订单", "订单详情", "返回首页", "继续逛逛", "继续逛", "再买一单", "完成", "查看券码", "去使用", "返回商家"
    )

    // 淘宝/京东免密或先用后付直接跳入「已付款待发货/待收货」状态词（仅在刚经过收银台快照 75 秒内生效！）
    private val POST_CHECKOUT_PAID_STATUS_HINTS = listOf(
        "买家已付款", "等待卖家发货", "商家正在备货", "仓库正在处理", "包裹正在揽收", "预计送达", "正在出库"
    )

    // 截断下方商品推荐流（新增淘宝专属「还可以买」「顺手买一件」「买过的人还买了」等标题！）
    private val RECOMMENDATION_CUTOFF_WORDS = listOf(
        "还可以买", "顺手买一件", "买过的人还买了", "你可能还喜欢",
        "猜你喜欢", "为你推荐", "相关推荐", "精选推荐", "大家都在买", "更多推荐", "看了又看", "热卖推荐"
    )

    // 通知栏消费特征词
    private val NOTIFICATION_EXPENSE_KEYWORDS = listOf(
        "支出", "付款", "已付款", "支付", "消费", "扣费", "扣款", "成功支付",
        "交易提醒", "动账", "缴费", "刷卡", "出站", "过闸", "买单", "下单成功", "购买成功", "免密", "实付"
    )

    // 精准剥离「余额 ¥48.50」干扰段（保留同一行里的消费金额）
    private val BALANCE_NOISE_REGEX = Regex(
        """(?:卡内|卡片|账户|可用|当前)?余额\s*[：:]?\s*-?[¥￥]?\s*[0-9,]+(?:\.[0-9]{1,2})?\s*元?"""
    )

    // 精准剥离淘宝 DinamicX 同行拼接的「共减￥5.00 / 已省￥3.00 / 立减￥2.00」，绝不误删同行里的「合计: ￥29.90」！
    private val DISCOUNT_NOISE_REGEX = Regex(
        """(?:官方立减|立减|共减|已减|优惠券?|已优惠|已省|立省|省|返现|淘金币抵扣?|红包抵扣?|跨店满减|满减|原价|划线价)\s*[：:]?\s*-?[¥￥]?\s*[0-9,]+(?:\.[0-9]{1,2})?\s*元?"""
    )

    // 金额提取正则
    private val TOTAL_LABELED_AMOUNT_REGEX = Regex(
        """(?:实付款?|合计|总计|应付|支付金额|付款金额|交易金额)\s*[：:]?\s*[¥￥]?\s*([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"""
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

        val sanitized = DISCOUNT_NOISE_REGEX.replace(BALANCE_NOISE_REGEX.replace(combined, " "), " ")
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
     * 二、解析无障碍页面节点
     */
    fun parseAccessibilityNodes(
        packageName: String,
        nodeTexts: List<String>
    ): ParsedPayment? {
        val cleanNodes = nodeTexts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (cleanNodes.isEmpty()) return null

        // 截断「还可以买 / 顺手买一件 / 猜你喜欢」之后的所有推荐商品价格
        val cutoffIdx = cleanNodes.indexOfFirst { node ->
            RECOMMENDATION_CUTOFF_WORDS.any { kw -> node.contains(kw) }
        }
        val topNodes = if (cutoffIdx > 0) cleanNodes.subList(0, cutoffIdx) else cleanNodes
        val joined = topNodes.joinToString("\n")

        if (NON_EXPENSE_IGNORE_KEYWORDS.any { joined.contains(it) }) return null
        if (SECONDARY_RECEIPT_HINTS.any { joined.contains(it) }) return null

        // 若用户放弃支付退回到了「等待买家付款 / 待付款 / 付款倒计时」，立即终止并清空待付快照！
        if (UNPAID_ABORT_KEYWORDS.any { joined.contains(it) }) {
            return null
        }

        val isNfcWallet = AppEcosystem.isNfcWalletPackage(packageName) ||
            (joined.contains("刷卡成功") && (joined.contains("卡") || joined.contains("余额")))
        val profile = AppEcosystem.getProfile(packageName)
            ?: if (isNfcWallet) {
                AppEcosystem.AppProfile("NFC交通卡", PayChannel.NFC_TRANSIT, ExpenseCategory.TRANSPORT)
            } else {
                AppEcosystem.AppProfile("", PayChannel.PLATFORM_PAY, ExpenseCategory.OTHER)
            }

        // 阶段 A：收银台 / 提交订单页 / 密码指纹验证弹窗 -> 实时缓存（或更新）实付金额与商品名，绝不提前入账！
        val isAuthDialog = CASHIER_AUTH_STAGE_KEYWORDS.any { joined.contains(it) }
        val isCheckoutStage = CHECKOUT_STAGE_ANCHORS.any { joined.contains(it) }
        if (isAuthDialog || isCheckoutStage) {
            cachePendingCheckout(packageName, profile, topNodes, joined, isNfcWallet)
            return null
        }

        if (isNfcWallet && joined.contains("充值")) return null

        val nowElapsed = SystemClock.elapsedRealtime()
        val snapshot = lastPendingCheckout?.takeIf {
            nowElapsed - it.createdElapsedMs <= 75_000L &&
                isSameShoppingSession(it.packageName, packageName, profile.appLabel)
        }

        // 若没有刚刚经过收银台快照，遇到历史账单详情页直接跳过，防止翻看旧订单误记
        if (snapshot == null && HISTORY_DETAIL_PAGE_ANCHORS.any { joined.contains(it) }) {
            return null
        }

        // 阶段 B：判定是否到达「支付完成」状态（支持淘宝 4 种真实完成形态！）
        // 形态 1：页面包含明确成功文字（如「支付成功」「购买成功」「付款成功」）
        val hitStrongSuccess = STRONG_SUCCESS_ANCHORS.any { anchor ->
            topNodes.any { it.contains(anchor) }
        }
        // 形态 2：免密下单显示「下单成功 / 支付完成」+ 订单操作按钮
        val hitOrderPlaced = ORDER_PLACED_ANCHORS.any { anchor ->
            topNodes.any { it.contains(anchor) }
        } && ORDER_COMPLETE_ACTION_HINTS.any { act ->
            topNodes.any { it.contains(act) }
        }
        // 形态 3：淘宝/京东活动期顶部「支付成功」为纯图片横幅无文字，但下方并排出现「查看订单/订单详情」+「返回首页/继续逛逛/继续逛」，且 75 秒内刚点过提交订单/收银台！
        val hitTaobaoImageBannerSuccess = snapshot != null &&
            topNodes.any { it == "查看订单" || it == "订单详情" } &&
            topNodes.any { it == "返回首页" || it == "继续逛逛" || it == "继续逛" || it == "再买一单" }
        // 形态 4：淘宝先用后付 / 极速付直接跳进订单状态页（「买家已付款 / 等待卖家发货」），且 75 秒内刚经过收银台！
        val hitDirectPaidOrderStatus = snapshot != null &&
            POST_CHECKOUT_PAID_STATUS_HINTS.any { status -> topNodes.any { it.contains(status) } }

        if (!hitStrongSuccess && !hitOrderPlaced && !hitTaobaoImageBannerSuccess && !hitDirectPaidOrderStatus) {
            return null
        }

        // 若只是逛商品页（无强成功词且包含「加入购物车 / 去结算」），拦截过滤
        if (!hitStrongSuccess && !hitTaobaoImageBannerSuccess && !hitDirectPaidOrderStatus &&
            BROWSING_KEYWORDS.any { joined.contains(it) }
        ) {
            return null
        }

        // 提取实付金额：若当前成功页展示了金额则优先取当前页金额（除非当前页已进入订单推荐混排态且已有精准收银台快照）
        val directAmountCents = extractPrimaryScreenAmountCents(topNodes, isNfcWallet)
        val amountCents = when {
            hitTaobaoImageBannerSuccess && snapshot != null -> snapshot.amountCents
            directAmountCents != null && directAmountCents > 0L -> directAmountCents
            snapshot != null -> snapshot.amountCents
            else -> return null
        }
        if (amountCents <= 0L) return null

        // 成功匹配后立即消费清空预备快照，杜绝停留在完成页或点进查看订单时二次触发！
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
        // 兼容阿里系（淘宝/天猫/支付宝）与京东系（京东/京喜/京东金融/微信/云闪付）收银台切换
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
        isNfcWallet: Boolean
    ) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val prev = lastPendingCheckout?.takeIf { nowElapsed - it.createdElapsedMs <= 60_000L }

        val cents = extractPrimaryScreenAmountCents(nodes, isNfcWallet) ?: prev?.amountCents ?: return
        if (cents <= 0L) return

        val channelHint = inferChannelFromText(joined, profile.defaultChannel, isNfc = false)
        val extractedItem = extractMerchantFromNodes(profile.appLabel, nodes, isNfc = false)
            .takeIf { !isGenericMerchantText(it) }

        // 当从「淘宝确认订单（含商品名）」弹出「支付宝密码框（不含商品名）」时，保留确认订单页抓到的真实商品名！
        val preservedItem = extractedItem ?: prev?.itemOrShopName

        lastPendingCheckout = PendingCheckoutSnapshot(
            packageName = packageName,
            amountCents = cents,
            itemOrShopName = preservedItem,
            channelHint = channelHint,
            createdElapsedMs = nowElapsed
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
     * 提取页面主实付金额（深度兼容淘宝 DinamicX 同行含优惠词、以及 2/3/4 段拆字价格控件）：
     * - 例如淘宝确认订单底栏单节点 `"共1件 合计: ￥29.90 共减￥5.00"` -> 剥离 `"共减￥5.00"` 后精准提取 `29.90`！
     * - 例如淘宝艺术字价格拆成 4 个节点 `["合计：", "￥", "29", ".", "90"]` -> 精准拼接 `29.90`！
     */
    private fun extractPrimaryScreenAmountCents(nodes: List<String>, isNfcWallet: Boolean): Long? {
        val scrubbedNodes = nodes
            .map { raw ->
                val noBalance = BALANCE_NOISE_REGEX.replace(raw, " ")
                val noDiscount = DISCOUNT_NOISE_REGEX.replace(noBalance, " ")
                // 非 NFC 场景剔除带负号的立减金额（如 "-¥3.00"），保留正数实付金额
                val cleaned = if (!isNfcWallet) {
                    noDiscount.replace(Regex("""-\s*[¥￥]\s*[0-9,]+(?:\.[0-9]{1,2})?"""), " ")
                } else {
                    noDiscount
                }
                cleaned.trim()
            }
            .filter { it.isNotEmpty() }

        // 1. 最高优先级：带「实付款 / 实付 / 合计 / 应付 / 支付金额」标签的价格（从后往前找，兼容淘宝底栏合计在页面底部！）
        val totalLabels = listOf("实付款", "实付", "合计", "应付", "总计", "支付金额", "付款金额", "交易金额")
        for (i in scrubbedNodes.indices.reversed()) {
            val cur = scrubbedNodes[i]
            if (totalLabels.any { cur.contains(it) }) {
                TOTAL_LABELED_AMOUNT_REGEX.find(cur)?.groupValues?.get(1)?.let { num ->
                    val stitched = tryAppendSplitDecimal(num, scrubbedNodes, i + 1)
                    parseYuanStringToCents(stitched)?.let { return it }
                }
                CURRENCY_PREFIX_REGEX.find(cur)?.groupValues?.get(1)?.let { num ->
                    val stitched = tryAppendSplitDecimal(num, scrubbedNodes, i + 1)
                    parseYuanStringToCents(stitched)?.let { return it }
                }
                stitchSplitPriceAt(scrubbedNodes, i + 1)?.let { return it }
            }
        }

        // 2. 扫描独立或拆字货币符号价格（支持 ["￥", "29", ".", "90"] / ["¥", "29", ".90"] / "¥29.90"）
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

    /**
     * 拼接 2~4 段拆字价格：
     * - ["¥", "29", ".90"]
     * - ["¥", "29.", "90"]
     * - ["¥", "29", ".", "90"] （淘宝自定义字体最常见 4 段拆分）
     * - ["¥", "29"]
     */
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
            "确认订单", "提交订单", "支付成功", "付款成功", "交易成功", "缴费成功", "下单成功", "购买成功",
            "订单支付成功", "买单成功", "买家已付款", "等待卖家发货",
            "完成", "返回商家", "查看账单", "查看详情", "查看订单", "订单详情", "继续逛逛", "返回首页", "再买一单",
            "付款方式", "支付方式", "零钱", "花呗", "云闪付", "微信支付", "支付宝", "抖音支付", "抖音月付", "多多支付", "先用后付",
            "立即支付", "立即付款", "确认付款", "确认支付", "免密支付",
            "¥", "￥", ".", "关闭", "实付金额", "实付款", "实付", "合计", "去使用", "查看券码", "默认"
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
        // 过滤收货地址电话号码行（如 "138****1234" 或 "省/市/区/街道"）
        if (Regex("""1[3-9][0-9*]{5}[0-9]{4}""").containsMatchIn(text)) return false
        val noise = listOf(
            "优惠", "立减", "共减", "已省", "淘金币", "积分", "红包", "广告", "摇一摇", "关注",
            "查看", "完成", "银行卡", "预计", "发货", "送达", "客服", "分享", "运费险", "退货运费",
            "收货人", "默认地址", "省", "街道", "自治区", "输入密码", "验证指纹"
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
