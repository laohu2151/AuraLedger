package com.auraledger.autobook.data.model

import androidx.compose.ui.graphics.Color
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 三大核心支付渠道 + 手动补录
 */
enum class PayChannel(
    val displayName: String,
    val shortTag: String,
    val packageName: String,
    val primaryColor: Color,
    val secondaryColor: Color
) {
    ALIPAY(
        displayName = "支付宝",
        shortTag = "支",
        packageName = "com.eg.android.AlipayGphone",
        primaryColor = Color(0xFF1677FF),
        secondaryColor = Color(0xFF38BDF8)
    ),
    WECHAT(
        displayName = "微信支付",
        shortTag = "微",
        packageName = "com.tencent.mm",
        primaryColor = Color(0xFF07C160),
        secondaryColor = Color(0xFF34D399)
    ),
    UNIONPAY(
        displayName = "云闪付",
        shortTag = "云",
        packageName = "com.unionpay",
        primaryColor = Color(0xFFE11D48),
        secondaryColor = Color(0xFFFB7185)
    ),
    MANUAL(
        displayName = "手动记账",
        shortTag = "记",
        packageName = "",
        primaryColor = Color(0xFF8B5CF6),
        secondaryColor = Color(0xFFC084FC)
    );

    companion object {
        fun fromPackage(pkg: String): PayChannel? = entries.firstOrNull {
            it.packageName.isNotEmpty() && it.packageName == pkg
        }
    }
}

/**
 * 自动记账捕获引擎来源
 */
enum class DetectSource(val label: String) {
    NOTIFICATION("通知栏引擎"),
    ACCESSIBILITY("无障碍直读"),
    DUAL_MERGED("双擎融合校验"),
    SIMULATED("灵动岛演练"),
    MANUAL("手动记录")
}

/**
 * 视觉化账单分类（自带流体渐变色与插画主题预设）
 */
enum class ExpenseCategory(
    val title: String,
    val emoji: String,
    val accentStart: Color,
    val accentEnd: Color,
    val sceneSubtitle: String,
    val keywords: List<String>
) {
    DINING(
        title = "美食餐饮",
        emoji = "🍜",
        accentStart = Color(0xFFFF7A45),
        accentEnd = Color(0xFFFFB347),
        sceneSubtitle = "热气腾腾的人间烟火",
        keywords = listOf("美团", "饿了么", "餐饮", "饭", "面", "火锅", "烧烤", "麦当劳", "肯德基", "必胜客", "海底捞", "餐厅", "小吃")
    ),
    COFFEE(
        title = "咖啡茶饮",
        emoji = "☕",
        accentStart = Color(0xFFC084FC),
        accentEnd = Color(0xFFF472B6),
        sceneSubtitle = "午后微风与醇香拿铁",
        keywords = listOf("星巴克", "瑞幸", "Manner", "喜茶", "霸王茶姬", "奈雪", "咖啡", "奶茶", "古茗", "茶百道", "库迪")
    ),
    SHOPPING(
        title = "潮流购物",
        emoji = "🛍️",
        accentStart = Color(0xFF38BDF8),
        accentEnd = Color(0xFF818CF8),
        sceneSubtitle = "把心动好物带回家",
        keywords = listOf("淘宝", "天猫", "京东", "拼多多", "优衣库", "服饰", "百货", "商场", "Apple", "小米", "得物")
    ),
    TRANSPORT(
        title = "出行交通",
        emoji = "🚇",
        accentStart = Color(0xFF2DD4BF),
        accentEnd = Color(0xFF3B82F6),
        sceneSubtitle = "穿梭城市的光影轨迹",
        keywords = listOf("地铁", "公交", "滴滴", "打车", "出行", "高德", "铁路", "12306", "加油", "停车", "乘车码", "一卡通")
    ),
    GROCERY(
        title = "鲜果超市",
        emoji = "🥑",
        accentStart = Color(0xFF34D399),
        accentEnd = Color(0xFFA3E635),
        sceneSubtitle = "新鲜果蔬填满冰箱",
        keywords = listOf("盒马", "山姆", "超市", "便利", "7-Eleven", "罗森", "全家", "生鲜", "买菜", "水果", "叮咚", "朴朴")
    ),
    ENTERTAINMENT(
        title = "休闲玩乐",
        emoji = "🎬",
        accentStart = Color(0xFFF43F5E),
        accentEnd = Color(0xFFA855F7),
        sceneSubtitle = "沉浸光影与快乐时光",
        keywords = listOf("电影", "猫眼", "淘票票", "Steam", "游戏", "腾讯视频", "网易云", "Bilibili", "KTV", "演出", "泡泡玛特")
    ),
    OTHER(
        title = "生活日常",
        emoji = "✨",
        accentStart = Color(0xFF60A5FA),
        accentEnd = Color(0xFFA78BFA),
        sceneSubtitle = "点滴日常皆有回响",
        keywords = emptyList()
    );

    companion object {
        fun inferFromMerchant(merchant: String, rawText: String = ""): ExpenseCategory {
            val haystack = "$merchant $rawText".lowercase()
            return entries.firstOrNull { cat ->
                cat.keywords.any { kw -> haystack.contains(kw.lowercase()) }
            } ?: OTHER
        }
    }
}

/**
 * Room 数据库实体：每一笔自动/手动账单
 */
@Entity(tableName = "bill_records")
data class BillRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    /** 金额（单位：分，避免浮点精度误差，例如 3250 = ¥32.50） */
    val amountCents: Long,
    val merchant: String,
    val category: ExpenseCategory,
    val channel: PayChannel,
    val detectSource: DetectSource,
    /** 用户实拍或相册选中的配图 URI（为空则渲染流体光影艺术插画卡） */
    val photoUri: String? = null,
    /** 内置艺术贴纸/氛围场景编号 0..5 */
    val sceneArtIndex: Int = 0,
    val note: String = "",
    val timestamp: Long = System.currentTimeMillis()
) {
    val amountYuan: Double
        get() = amountCents / 100.0
}
