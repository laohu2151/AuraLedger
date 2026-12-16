package com.auraledger.autobook.engine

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
    val rawSnippet: String
)

/**
 * 针对「支付宝 / 微信支付 / 云闪付」深度定制的通知与无障碍节点解析器
 */
object PaymentParser {

    // 排除未完成支付页、验证码、收益播报、聊天误触词
    private val IGNORE_KEYWORDS = listOf(
        "输入密码", "请输入支付密码", "确认付款", "立即支付", "验证码",
        "余额宝收益", "理财收益", "红包封面", "请求添加你为朋友"
    )

    // 支付完成强特征词（无障碍页面必须命中至少一个成功锚点）
    private val SUCCESS_ANCHORS = listOf(
        "支付成功", "付款成功", "交易成功", "扣款成功", "已支付", "乘车扣费", "消费成功"
    )

    // 通知栏支出特征词
    private val NOTIFICATION_EXPENSE_KEYWORDS = listOf(
        "支出", "付款", "支付", "消费", "扣费", "扣款", "成功支付", "交易提醒", "动账"
    )

    // 金额提取正则（优先匹配带 ¥ / ￥ 前缀或 元 后缀的实付金额，支持千分位）
    private val CURRENCY_PREFIX_REGEX =
        Regex("""[¥￥]\s*([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)""")
    private val YUAN_SUFFIX_REGEX =
        Regex("""(?:支出|消费|付款|支付|金额|扣费|实付)[^0-9]{0,6}([0-9]{1,6}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*元?""")
    private val PLAIN_YUAN_REGEX =
        Regex("""([0-9]{1,6}(?:,[0-9]{3})*\.[0-9]{2})\s*元?""")

    // 商户名称提取正则
    private val MERCHANT_LABEL_REGEX = Regex(
        """(?:收款方|商户名称|收款商户|交易对象|商品说明|商家|向)\s*[：:]?\s*([^\n\r，。,；;｜|]{2,24})"""
    )

    /**
     * 解析通知栏文本（支付宝 / 微信支付 / 云闪付）
     */
    fun parseNotification(
        packageName: String,
        title: String,
        text: String,
        bigText: String = ""
    ): ParsedPayment? {
        val channel = PayChannel.fromPackage(packageName) ?: return null
        val combined = listOf(title, text, bigText)
            .filter { it.isNotBlank() }
            .joinToString("\n")
            .trim()

        if (combined.isBlank()) return null
        if (IGNORE_KEYWORDS.any { combined.contains(it) }) return null

        // 过滤纯收款播报（如个人收款码到账）
        if (combined.contains("收款到账") || combined.contains("二维码收款")) return null

        val hasExpenseHint = NOTIFICATION_EXPENSE_KEYWORDS.any { combined.contains(it) } ||
            (channel == PayChannel.WECHAT && title.contains("微信支付") && combined.contains("¥")) ||
            (channel == PayChannel.WECHAT && title.contains("微信支付") && combined.contains("￥"))
        if (!hasExpenseHint) return null

        val amountCents = extractAmountCents(combined) ?: return null
        if (amountCents <= 0L) return null

        val merchant = extractMerchantFromNotification(channel, title, combined)
        val category = ExpenseCategory.inferFromMerchant(merchant, combined)

        return ParsedPayment(
            amountCents = amountCents,
            merchant = merchant,
            channel = channel,
            source = DetectSource.NOTIFICATION,
            inferredCategory = category,
            rawSnippet = combined.take(120)
        )
    }

    /**
     * 解析无障碍页面节点序列（亮屏支付结果页直读）
     */
    fun parseAccessibilityNodes(
        packageName: String,
        nodeTexts: List<String>
    ): ParsedPayment? {
        val channel = PayChannel.fromPackage(packageName) ?: return null
        val cleanNodes = nodeTexts
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= 60 }

        if (cleanNodes.isEmpty()) return null
        val joined = cleanNodes.joinToString("\n")

        // 若当前仍在密码框或确认弹窗，绝不提前误记
        if (IGNORE_KEYWORDS.any { joined.contains(it) }) return null

        // 必须包含支付成功锚点（或微信支付完成页的「支付成功 + 完成」）
        val hasSuccessAnchor = SUCCESS_ANCHORS.any { anchor ->
            cleanNodes.any { it.contains(anchor) }
        }
        if (!hasSuccessAnchor) return null

        // 云闪付/支付宝常有「优惠立减 -¥2.00」，排除带负号立减项，提取主实付金额
        val amountCents = extractPrimaryScreenAmountCents(cleanNodes) ?: return null
        if (amountCents <= 0L) return null

        val merchant = extractMerchantFromNodes(channel, cleanNodes)
        val category = ExpenseCategory.inferFromMerchant(merchant, joined)

        return ParsedPayment(
            amountCents = amountCents,
            merchant = merchant,
            channel = channel,
            source = DetectSource.ACCESSIBILITY,
            inferredCategory = category,
            rawSnippet = cleanNodes.take(8).joinToString(" | ")
        )
    }

    private fun extractAmountCents(text: String): Long? {
        val rawNumber = CURRENCY_PREFIX_REGEX.find(text)?.groupValues?.get(1)
            ?: YUAN_SUFFIX_REGEX.find(text)?.groupValues?.get(1)
            ?: PLAIN_YUAN_REGEX.find(text)?.groupValues?.get(1)
            ?: return null
        return parseYuanStringToCents(rawNumber)
    }

    private fun extractPrimaryScreenAmountCents(nodes: List<String>): Long? {
        // 跳过「立减」「优惠」「原价」所在行，优先取带 ¥/￥ 的主金额节点
        val candidateNodes = nodes.filterNot {
            it.contains("立减") || it.contains("优惠") || it.contains("原价") || it.contains("余额")
        }

        for (node in candidateNodes) {
            CURRENCY_PREFIX_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                val cents = parseYuanStringToCents(num)
                if (cents != null && cents > 0L) return cents
            }
        }
        // 兼容「¥」与「32.50」分成两个相邻 TextView 的布局（微信/支付宝常见）
        for (i in candidateNodes.indices) {
            val cur = candidateNodes[i]
            if ((cur == "¥" || cur == "￥") && i + 1 < candidateNodes.size) {
                val next = candidateNodes[i + 1]
                val cents = parseYuanStringToCents(next)
                if (cents != null && cents > 0L) return cents
            }
        }
        for (node in candidateNodes) {
            PLAIN_YUAN_REGEX.find(node)?.groupValues?.get(1)?.let { num ->
                val cents = parseYuanStringToCents(num)
                if (cents != null && cents > 0L) return cents
            }
        }
        return null
    }

    private fun parseYuanStringToCents(raw: String): Long? {
        val normalized = raw.replace(",", "").trim()
        val value = normalized.toDoubleOrNull() ?: return null
        if (value <= 0.0 || value > 5_000_000.0) return null
        return (value * 100.0).roundToLong()
    }

    private fun extractMerchantFromNotification(
        channel: PayChannel,
        title: String,
        combined: String
    ): String {
        MERCHANT_LABEL_REGEX.find(combined)?.groupValues?.get(1)?.trim()?.let { matched ->
            val cleaned = cleanMerchantText(matched)
            if (cleaned.isNotEmpty()) return cleaned
        }

        // 支付宝常见格式：「在星巴克消费32.00元」或标题即为商户名
        Regex("""在\s*([^\s，。,：:0-9¥￥]{2,20})\s*(?:消费|付款|支付)""")
            .find(combined)?.groupValues?.get(1)?.let {
                return cleanMerchantText(it)
            }

        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty() &&
            !cleanTitle.contains("支付宝") &&
            !cleanTitle.contains("微信支付") &&
            !cleanTitle.contains("云闪付") &&
            !cleanTitle.contains("交易提醒")
        ) {
            return cleanMerchantText(cleanTitle)
        }

        return "${channel.displayName}自动入账"
    }

    private fun extractMerchantFromNodes(channel: PayChannel, nodes: List<String>): String {
        // 1. 先找显式 key-value 相邻节点（如 ["收款方", "喜茶上海静安店"] 或 ["商户名称", "山姆会员商店"]）
        val labelKeys = setOf("收款方", "商户名称", "收款商户", "商家名称", "商品说明", "交易对象")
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

        // 2. 微信支付/支付宝结果页经典结构：「支付成功」下方或主金额正上方的独立短文本即为商户名
        val skipUiWords = setOf(
            "支付成功", "付款成功", "交易成功", "完成", "返回商家", "查看账单", "查看详情",
            "付款方式", "零钱", "花呗", "云闪付", "微信支付", "支付宝", "¥", "￥", "关闭", "实付金额"
        )
        val candidate = nodes.firstOrNull { node ->
            node !in skipUiWords &&
                isPlausibleMerchantNode(node) &&
                !CURRENCY_PREFIX_REGEX.containsMatchIn(node) &&
                !PLAIN_YUAN_REGEX.containsMatchIn(node)
        }
        return candidate?.let { cleanMerchantText(it) } ?: "${channel.displayName}消费"
    }

    private fun isPlausibleMerchantNode(text: String): Boolean {
        if (text.length !in 2..26) return false
        if (text.all { it.isDigit() || it == '.' || it == '-' || it == ':' || it == ' ' }) return false
        val noise = listOf("优惠", "立减", "积分", "红包", "广告", "摇一摇", "关注", "查看", "完成", "银行卡")
        return noise.none { text.contains(it) }
    }

    private fun cleanMerchantText(raw: String): String {
        return raw
            .replace(Regex("""(付款|消费|支付)[0-9.,]+元?.*$"""), "")
            .trim(' ', '：', ':', '-', '—', '·')
            .take(24)
    }
}
