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
 * 全生态智能解析器（v1.2）：
 * 覆盖：支付宝、微信支付、云闪付 + 各品牌手机 NFC 交通卡 + 抖音、红果短剧、大众点评、美团、淘宝、京东、拼多多
 */
object PaymentParser {

    /**
     * 收银台预备快照：解决抖音、红果短剧、淘宝、拼多多「免密/极速下单成功页」不重复展示金额数字的痛点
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

    // 未完成支付密码框、退款、收益、门禁卡等绝对排除词
    private val IGNORE_KEYWORDS = listOf(
        "输入密码", "请输入支付密码", "验证码", "余额宝收益", "理财收益",
        "红包封面", "请求添加你为朋友", "退款成功", "已全额退款",
        "门禁卡", "钥匙卡", "模拟门卡", "车钥匙"
    )

    // 商品浏览页 / 购物车 / 待付款订单列表特征词（出现这些词说明用户只是在逛商品，绝不误触发记账！）
    private val BROWSING_UNPAID_KEYWORDS = listOf(
        "加入购物车", "领券购买", "发起拼单", "单独购买", "去结算",
        "待付款", "等待买家付款", "全部订单"
    )

    // 收银台待确认提交按钮（此时仅做预备快照缓存，尚未真正扣款，绝不提前入账）
    private val CHECKOUT_STAGE_ANCHORS = listOf(
        "提交订单", "立即支付", "确认支付", "极速支付", "免密支付", "先用后付", "去支付", "确认交易"
    )

    // 排除历史账单详情页（防止查看旧账单时重复入账）
    private val HISTORY_DETAIL_PAGE_ANCHORS = listOf(
        "账单详情", "交易详情", "对此订单有疑问", "账单分类",
        "月度账单", "创建时间", "缴费记录", "户号管理"
    )

    // 排除二次回执通知与 NFC 进站 0 元通知
    private val SECONDARY_RECEIPT_HINTS = listOf(
        "已充值到账", "已销账", "缴费已到账", "燃气充值成功", "电费充值成功", "进站成功"
    )

    // 强支付成功锚点
    private val STRONG_SUCCESS_ANCHORS = listOf(
        "支付成功", "付款成功", "交易成功", "扣款成功", "已支付",
        "订单支付成功", "买单成功", "团购购买成功", "缴费成功",
        "开通成功", "解锁成功", "乘车扣费", "刷卡成功", "出站成功", "消费成功"
    )

    // 电商免密/先用后付「下单成功」锚点（需搭配订单完成页按钮共同校验，杜绝拼团滚动条误触）
    private val ORDER_PLACED_ANCHORS = listOf(
        "下单成功", "购买成功", "拼单成功", "支付完成"
    )
    private val ORDER_COMPLETE_ACTION_HINTS = listOf(
        "查看订单", "订单详情", "返回首页", "继续逛逛", "完成", "查看券码", "去使用", "返回商家"
    )

    // 截断下方推荐流（防止读取「猜你喜欢」里的商品价格！）
    private val RECOMMENDATION_CUTOFF_WORDS = listOf(
        "猜你喜欢", "为你推荐", "相关推荐", "精选推荐", "大家都在买", "更多推荐", "看了又看"
    )

    // 通知栏消费特征词
    private val NOTIFICATION_EXPENSE_KEYWORDS = listOf(
        "支出", "付款", "支付", "消费", "扣费", "扣款", "成功支付",
        "交易提醒", "动账", "缴费", "刷卡", "出站", "过闸", "买单", "下单成功", "购买成功", "免密"
    )

    // 剥离「余额 ¥48.50」干扰段（尤其针对手机 NFC 交通卡「消费2元，余额48.50元」！）
    private val BALANCE_NOISE_REGEX = Regex(
        """(?:卡内|卡片|账户|可用|当前)?余额\s*[：:]?\s*-?[¥￥]?\s*[0-9,]+(?:\.[0-9]{1,2})?\s*元?"""
    )

    // 金额提取正则
    private val CURRENCY_PREFIX_REGEX =
        Regex("""-?\s*[¥￥]\s*([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""")
    private val YUAN_SUFFIX_REGEX =
        Regex("""(?:支出|消费|付款|支付|金额|扣费|扣款|实付|缴费|合计|刷卡)[^0-9]{0,8}([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*元""")
    private val SIGNED_YUAN_REGEX =
        Regex("""-\s*([0-9]{1,5}(?:\.[0-9]{1,2})?)\s*元?""")
    private val PLAIN_DECIMAL_YUAN_REGEX =
        Regex("""([0-9]{1,6}(?:,[0-9]{3})*\.[0-9]{1,2})\s*元?""")

    private val MERCHANT_LABEL_REGEX = Regex(
        """(?:收款方|商户名称|收款商户|交易对象|商品说明|商品名称|缴费项目|店铺|商家|向)\s*[：:]?\s*([^\n\r，。,；;｜|]{2,26})"""
    )

    /**
     * 一、解析通知栏推送（支付软件 + 手机 NFC 交通卡 + 抖音/红果/美团/点评/淘宝/京东/拼多多）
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
        if (IGNORE_KEYWORDS.any { combined.contains(it) }) return null
        if (SECONDARY_RECEIPT_HINTS.any { combined.contains(it) }) return null
        if (combined.contains("收款到账") || combined.contains("二维码收款")) return null

        // NFC 交通卡充值通知不重复记（买充值金额时支付宝/微信/银行卡已经记过那笔支出了）
        if (isNfcWallet && combined.contains("充值")) return null

        // 微信严格校验：只接受微信支付官方消息，过滤好友聊天与银行公众号回声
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

        // 先剥离「余额 xx.xx 元」干扰，再提取真实消费扣款额！
        val sanitizedForAmount = BALANCE_NOISE_REGEX.replace(combined, " ")
        val amountCents = extractAmountCents(sanitizedForAmount) ?: return null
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
     * 二、解析无障碍页面节点（覆盖支付结果页、NFC刷卡浮层、以及抖音/红果/美团/点评/淘宝/京东/拼多多应用内下单）
     */
    fun parseAccessibilityNodes(
        packageName: String,
        nodeTexts: List<String>
    ): ParsedPayment? {
        val cleanNodes = nodeTexts
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= 70 }
        if (cleanNodes.isEmpty()) return null

        // 截断「猜你喜欢 / 为你推荐」之后的所有商品推荐流节点，杜绝误读推荐商品价格！
        val cutoffIdx = cleanNodes.indexOfFirst { node ->
            RECOMMENDATION_CUTOFF_WORDS.any { kw -> node.contains(kw) }
        }
        val topNodes = if (cutoffIdx > 0) cleanNodes.subList(0, cutoffIdx) else cleanNodes
        val joined = topNodes.joinToString("\n")

        if (IGNORE_KEYWORDS.any { joined.contains(it) }) return null
        if (SECONDARY_RECEIPT_HINTS.any { joined.contains(it) }) return null
        if (HISTORY_DETAIL_PAGE_ANCHORS.any { joined.contains(it) }) return null

        val isNfcWallet = AppEcosystem.isNfcWalletPackage(packageName) ||
            (joined.contains("刷卡成功") && (joined.contains("卡") || joined.contains("余额")))
        val profile = AppEcosystem.getProfile(packageName)
            ?: if (isNfcWallet) {
                AppEcosystem.AppProfile("NFC交通卡", PayChannel.NFC_TRANSIT, ExpenseCategory.TRANSPORT)
            } else {
                AppEcosystem.AppProfile("", PayChannel.PLATFORM_PAY, ExpenseCategory.OTHER)
            }

        // 阶段 A：如果当前页面是「收银台确认页 / 提交订单页」，仅静默缓存待付金额与商品名，绝不提前入账！
        if (CHECKOUT_STAGE_ANCHORS.any { joined.contains(it) }) {
            cachePendingCheckout(packageName, profile, topNodes, joined)
            return null
        }

        // 排除商品浏览详情页与购物车
        if (BROWSING_UNPAID_KEYWORDS.any { joined.contains(it) }) return null

        // NFC 交通卡充值页跳过（由实际支付渠道记录）
        if (isNfcWallet && joined.contains("充值")) return null

        // 阶段 B：校验是否真正到达「支付成功 / 刷卡成功 / 下单成功」完成页
        val hitStrongSuccess = STRONG_SUCCESS_ANCHORS.any { anchor ->
            topNodes.any { it.contains(anchor) }
        }
        val hitOrderPlaced = ORDER_PLACED_ANCHORS.any { anchor ->
            topNodes.any { it.contains(anchor) }
        } && ORDER_COMPLETE_ACTION_HINTS.any { act ->
            topNodes.any { it.contains(act) }
        }

        if (!hitStrongSuccess && !hitOrderPlaced) return null

        // 提取实付金额（优先页面直读，支持 ["¥", "19", ".90"] 三段式拼接；若下单成功页隐藏了金额则回溯刚缓存的收银台快照！）
        val directAmountCents = extractPrimaryScreenAmountCents(topNodes)
        val nowElapsed = SystemClock.elapsedRealtime()
        val snapshot = lastPendingCheckout?.takeIf {
            nowElapsed - it.createdElapsedMs <= 90_000L &&
                (it.packageName == packageName || profile.appLabel.isNotEmpty())
        }

        val amountCents = directAmountCents ?: snapshot?.amountCents ?: return null
        if (amountCents <= 0L) return null

        // 消费成功后清空预备快照，防止复用
        if (directAmountCents == null && snapshot != null) {
            lastPendingCheckout = null
        }

        val detectedChannel = snapshot?.channelHint
            ?: inferChannelFromText(joined, profile.defaultChannel, isNfcWallet)

        val screenMerchant = extractMerchantFromNodes(profile.appLabel, topNodes, isNfcWallet)
        val baseMerchant = if (isGenericMerchantText(screenMerchant) && !snapshot?.itemOrShopName.isNullOrBlank()) {
            snapshot!!.itemOrShopName!!
        } else {
            screenMerchant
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

    private fun cachePendingCheckout(
        packageName: String,
        profile: AppEcosystem.AppProfile,
        nodes: List<String>,
        joined: String
    ) {
        val cents = extractPrimaryScreenAmountCents(nodes) ?: return
        if (cents <= 0L) return
        val channelHint = inferChannelFromText(joined, profile.defaultChannel, isNfc = false)
        val itemTitle = extractMerchantFromNodes(profile.appLabel, nodes, isNfc = false)
            .takeIf { !isGenericMerchantText(it) }
        lastPendingCheckout = PendingCheckoutSnapshot(
            packageName = packageName,
            amountCents = cents,
            itemOrShopName = itemTitle,
            channelHint = channelHint,
            createdElapsedMs = SystemClock.elapsedRealtime()
        )
    }

    private fun inferChannelFromText(
        text: String,
        defaultChannel: PayChannel,
        isNfc: Boolean
    ): PayChannel {
        if (isNfc || text.contains("NFC") || text.contains("互联互通卡") || text.contains("一卡通") && text.contains("余额")) {
            return PayChannel.NFC_TRANSIT
        }
        return when {
            defaultChannel in listOf(PayChannel.ALIPAY, PayChannel.WECHAT, PayChannel.UNIONPAY) -> defaultChannel
            text.contains("支付宝") || text.contains("花呗") -> PayChannel.ALIPAY
            text.contains("微信支付") || text.contains("微信免密") -> PayChannel.WECHAT
            text.contains("云闪付") -> PayChannel.UNIONPAY
            text.contains("抖音支付") || text.contains("抖音月付") -> PayChannel.DOUYIN_PAY
            else -> defaultChannel
        }
    }

    /**
     * 智能拼接平台前缀与具体消费场景（如：「红果短剧 · 会员解锁」「大众点评 · 团购买单」「NFC交通卡 · 地铁出站」）
     */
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
            return if (!cardName.isNullOrBlank()) {
                "NFC · $cardName"
            } else {
                "NFC交通卡 · $tripType"
            }
        }

        val isGeneric = isGenericMerchantText(extractedMerchant)

        // 水电燃气话费场景优先命名
        val utilityTag = when {
            fullContext.contains("燃气") || fullContext.contains("煤气") || fullContext.contains("天然气") -> "生活缴费 · 燃气费"
            fullContext.contains("电费") || fullContext.contains("电网") || fullContext.contains("供电") -> "生活缴费 · 电费"
            fullContext.contains("水费") || fullContext.contains("水务") || fullContext.contains("供水") -> "生活缴费 · 水费"
            fullContext.contains("话费") || fullContext.contains("流量充值") -> "生活缴费 · 话费充值"
            fullContext.contains("物业费") -> "生活缴费 · 物业费"
            else -> null
        }
        if (utilityTag != null && isGeneric) return utilityTag

        // 为抖音、红果短剧、大众点评、美团、淘宝、京东、拼多多打上清晰来源前缀
        val platformBrands = listOf("红果短剧", "抖音", "大众点评", "美团外卖", "美团", "淘宝", "天猫", "京东", "拼多多", "快手")
        val matchedBrand = platformBrands.firstOrNull { brand ->
            appLabel.contains(brand) || fullContext.contains(brand)
        }

        if (matchedBrand != null) {
            if (isGeneric) return "$matchedBrand · 订单消费"
            if (!extractedMerchant.contains(matchedBrand)) {
                return "$matchedBrand · $extractedMerchant".take(26)
            }
        }

        return extractedMerchant
    }

    private fun extractAmountCents(sanitizedText: String): Long? {
        val rawNumber = CURRENCY_PREFIX_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: YUAN_SUFFIX_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: SIGNED_YUAN_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: PLAIN_DECIMAL_YUAN_REGEX.find(sanitizedText)?.groupValues?.get(1)
            ?: return null
        return parseYuanStringToCents(rawNumber)
    }

    /**
     * 提取页面主实付金额：
     * - 剔除「余额」「立减」「优惠」「原价」「共减」干扰节点
     * - 完美支持抖音/淘宝/京东/拼多多常见的三段拆字价格：["¥", "19", ".90"] 或 ["¥", "19.", "9"]
     */
    private fun extractPrimaryScreenAmountCents(nodes: List<String>): Long? {
        val cleanList = nodes
            .map { BALANCE_NOISE_REGEX.replace(it, "").trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.contains("立减") &&
                    !it.contains("共减") &&
                    !it.contains("已减") &&
                    !it.contains("优惠") &&
                    !it.contains("原价") &&
                    !it.contains("省") &&
                    !it.contains("返现") &&
                    !it.contains("余额")
            }

        // 1. 优先找「实付 / 合计 / 支付金额」紧邻的价格
        for (i in cleanList.indices) {
            val cur = cleanList[i]
            if (cur.contains("实付") || cur.contains("合计") || cur.contains("支付金额") || cur.contains("交易金额")) {
                CURRENCY_PREFIX_REGEX.find(cur)?.groupValues?.get(1)?.let { num ->
                    parseYuanStringToCents(num)?.let { return it }
                }
                stitchSplitPriceAt(cleanList, i + 1)?.let { return it }
            }
        }

        // 2. 扫描三段式拆字价格 ["¥" / "-¥", "19", ".90"] 或单节点 "¥19.90"
        for (i in cleanList.indices) {
            stitchSplitPriceAt(cleanList, i)?.let { return it }
            CURRENCY_PREFIX_REGEX.find(cleanList[i])?.groupValues?.get(1)?.let { num ->
                // 检查下一个节点是否是被拆出去的小数位（例如 cur="¥19", next=".90"）
                val nextPart = cleanList.getOrNull(i + 1)
                val combinedNum = if (nextPart != null && !num.contains(".") && nextPart.matches(Regex("""^\.[0-9]{1,2}$"""))) {
                    "$num$nextPart"
                } else if (nextPart != null && num.endsWith(".") && nextPart.matches(Regex("""^[0-9]{1,2}$"""))) {
                    "$num$nextPart"
                } else {
                    num
                }
                parseYuanStringToCents(combinedNum)?.let { return it }
            }
        }

        // 3. 兼容 NFC 刷卡页 "-4.00元" 或 "消费 2.00 元"
        for (node in cleanList) {
            YUAN_SUFFIX_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                parseYuanStringToCents(num)?.let { return it }
            }
            SIGNED_YUAN_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                parseYuanStringToCents(num)?.let { return it }
            }
            PLAIN_DECIMAL_YUAN_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                parseYuanStringToCents(num)?.let { return it }
            }
        }
        return null
    }

    /**
     * 拼接 ["¥", "19", ".90"] 或 ["¥", "19.", "90"] 或 ["¥", "19"]
     */
    private fun stitchSplitPriceAt(nodes: List<String>, index: Int): Long? {
        if (index !in nodes.indices) return null
        val sym = nodes[index].replace("-", "").trim()
        if (sym != "¥" && sym != "￥") return null

        val intPart = nodes.getOrNull(index + 1)?.trim() ?: return null
        if (!intPart.matches(Regex("""^[0-9]{1,6}(?:,[0-9]{3})*\.?(?:[0-9]{1,2})?$"""))) return null

        val decCandidate = nodes.getOrNull(index + 2)?.trim()
        val stitched = when {
            !intPart.contains(".") && decCandidate != null && decCandidate.matches(Regex("""^\.[0-9]{1,2}$""")) ->
                "$intPart$decCandidate"
            intPart.endsWith(".") && decCandidate != null && decCandidate.matches(Regex("""^[0-9]{1,2}$""")) ->
                "$intPart$decCandidate"
            else -> intPart.trimEnd('.')
        }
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
            "支付成功", "付款成功", "交易成功", "缴费成功", "下单成功", "购买成功", "订单支付成功", "买单成功",
            "完成", "返回商家", "查看账单", "查看详情", "查看订单", "订单详情", "继续逛逛", "返回首页",
            "付款方式", "零钱", "花呗", "云闪付", "微信支付", "支付宝", "抖音支付", "抖音月付", "多多支付",
            "¥", "￥", "关闭", "实付金额", "实付款", "去使用", "查看券码"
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
        val genericHints = listOf("自动入账", "消费", "支付成功", "下单成功", "购买成功", "交易提醒", "动账")
        return text.length <= 2 || genericHints.any { text.endsWith(it) && text.length <= 7 }
    }

    private fun isPlausibleMerchantNode(text: String): Boolean {
        if (text.length !in 2..28) return false
        if (text.all { it.isDigit() || it == '.' || it == '-' || it == ':' || it == ' ' }) return false
        val noise = listOf(
            "优惠", "立减", "积分", "红包", "广告", "摇一摇", "关注",
            "查看", "完成", "银行卡", "预计", "发货", "送达", "客服", "分享"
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
