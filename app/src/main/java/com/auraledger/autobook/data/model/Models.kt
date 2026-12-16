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
    DUAL_MERGED("双擎融合防重"),
    SIMULATED("灵动岛演练"),
    MANUAL("手动记录")
}

/**
 * 10 大精细消费类型（按优先级匹配：抖音购买、生活缴费、交通、餐饮、茶饮、超市、网购、医疗、娱乐、其他）
 */
enum class ExpenseCategory(
    val title: String,
    val emoji: String,
    val accentStart: Color,
    val accentEnd: Color,
    val defaultSceneIndex: Int,
    val sceneSubtitle: String,
    val keywords: List<String>
) {
    DOUYIN(
        title = "抖音购买",
        emoji = "🎵",
        accentStart = Color(0xFFFE2C55),
        accentEnd = Color(0xFF25F4EE),
        defaultSceneIndex = 2,
        sceneSubtitle = "直播好物与团购心选",
        keywords = listOf(
            "抖音", "抖店", "抖音支付", "抖音月付", "抖音生活", "抖音团购",
            "放心购", "今日头条", "字节跳动", "直播间", "快手小店"
        )
    ),
    UTILITIES(
        title = "生活缴费",
        emoji = "💡",
        accentStart = Color(0xFFF59E0B),
        accentEnd = Color(0xFF38BDF8),
        defaultSceneIndex = 3,
        sceneSubtitle = "水电燃气话费安心守护",
        keywords = listOf(
            "燃气", "煤气", "天然气", "港华", "新奥", "华润燃气",
            "电费", "供电", "电网", "电力", "国网", "南网",
            "水费", "供水", "水务", "自来水", "排水",
            "话费", "流量", "宽带", "中国移动", "中国联通", "中国电信", "中国广电",
            "物业", "暖气", "供暖", "热力", "生活缴费", "水电", "户号"
        )
    ),
    TRANSPORT(
        title = "交通出行",
        emoji = "🚇",
        accentStart = Color(0xFF2DD4BF),
        accentEnd = Color(0xFF3B82F6),
        defaultSceneIndex = 3,
        sceneSubtitle = "穿梭城市的光影轨迹",
        keywords = listOf(
            "地铁", "公交", "乘车", "轨道", "一卡通", "交通卡", "申通", "羊城通", "深圳通",
            "滴滴", "打车", "高德打车", "T3", "曹操", "享道", "哈啰", "青桔", "单车", "出租",
            "12306", "铁路", "高铁", "火车", "机票", "航空", "携程", "飞猪",
            "加油", "石化", "石油", "壳牌", "充电桩", "特来电", "星星充电", "停车", "泊车", "ETC", "高速", "通行费"
        )
    ),
    COFFEE(
        title = "咖啡茶饮",
        emoji = "☕",
        accentStart = Color(0xFFC084FC),
        accentEnd = Color(0xFFF472B6),
        defaultSceneIndex = 1,
        sceneSubtitle = "午后微风与醇香拿铁",
        keywords = listOf(
            "星巴克", "瑞幸", "Manner", "库迪", "M Stand", "喜茶", "霸王茶姬", "奈雪",
            "古茗", "茶百道", "蜜雪冰城", "一点点", "书亦", "沪上阿姨", "益禾堂",
            "咖啡", "拿铁", "美式", "奶茶", "茶饮", "果茶", "柠檬茶", "甜品", "蛋糕", "烘焙", "好利来", "鲍师傅"
        )
    ),
    DINING(
        title = "餐饮美食",
        emoji = "🍜",
        accentStart = Color(0xFFFF7A45),
        accentEnd = Color(0xFFFFB347),
        defaultSceneIndex = 0,
        sceneSubtitle = "热气腾腾的人间烟火",
        keywords = listOf(
            "美团", "饿了么", "餐饮", "美食", "饭", "面", "粉", "粥", "饺", "包", "饼",
            "火锅", "烧烤", "烤肉", "烤鱼", "麻辣烫", "冒菜", "串串",
            "麦当劳", "肯德基", "汉堡王", "塔斯汀", "必胜客", "萨莉亚", "海底捞", "老乡鸡", "大米先生",
            "快餐", "小吃", "餐厅", "酒楼", "菜馆", "食堂", "早餐", "夜宵", "料理", "寿司", "牛排"
        )
    ),
    GROCERY(
        title = "超市生鲜",
        emoji = "🥑",
        accentStart = Color(0xFF34D399),
        accentEnd = Color(0xFFA3E635),
        defaultSceneIndex = 4,
        sceneSubtitle = "新鲜果蔬填满冰箱",
        keywords = listOf(
            "盒马", "山姆", "大润发", "永辉", "沃尔玛", "物美", "华润万家", "联华", "奥乐齐",
            "超市", "便利", "罗森", "全家", "7-Eleven", "711", "美宜佳", "十足",
            "生鲜", "买菜", "叮咚", "朴朴", "小象超市", "水果", "百果园", "鲜丰", "菜场",
            "零食", "良品铺子", "三只松鼠", "赵一鸣", "零食很忙"
        )
    ),
    SHOPPING(
        title = "网购百货",
        emoji = "🛍️",
        accentStart = Color(0xFF38BDF8),
        accentEnd = Color(0xFF818CF8),
        defaultSceneIndex = 2,
        sceneSubtitle = "把心动好物带回家",
        keywords = listOf(
            "淘宝", "天猫", "京东", "拼多多", "唯品会", "得物", "闲鱼", "小红书",
            "优衣库", "ZARA", "服饰", "服装", "女装", "男装", "鞋", "美妆", "护肤",
            "百货", "商场", "万达", "银泰", "奥莱", "名创优品", "无印良品", "数码", "Apple", "小米", "华为"
        )
    ),
    MEDICAL(
        title = "医疗健康",
        emoji = "💊",
        accentStart = Color(0xFF10B981),
        accentEnd = Color(0xFF06B6D4),
        defaultSceneIndex = 4,
        sceneSubtitle = "健康呵护常伴左右",
        keywords = listOf(
            "医院", "门诊", "诊所", "卫生院", "药房", "大药房", "药店",
            "老百姓", "益丰", "一心堂", "海王星辰", "同仁堂", "医保", "挂号", "体检", "牙科", "口腔", "眼科"
        )
    ),
    ENTERTAINMENT(
        title = "休闲娱乐",
        emoji = "🎬",
        accentStart = Color(0xFFF43F5E),
        accentEnd = Color(0xFFA855F7),
        defaultSceneIndex = 5,
        sceneSubtitle = "沉浸光影与快乐时光",
        keywords = listOf(
            "电影", "影城", "影院", "猫眼", "淘票票", "Steam", "游戏", "米哈游",
            "Bilibili", "爱奇艺", "腾讯视频", "优酷", "芒果", "网易云", "QQ音乐", "会员",
            "KTV", "网咖", "台球", "剧本杀", "密室", "电玩", "泡泡玛特", "门票", "景区", "酒店", "民宿"
        )
    ),
    OTHER(
        title = "其他日常",
        emoji = "✨",
        accentStart = Color(0xFF60A5FA),
        accentEnd = Color(0xFFA78BFA),
        defaultSceneIndex = 5,
        sceneSubtitle = "点滴日常皆有回响",
        keywords = emptyList()
    );

    companion object {
        fun inferFromMerchant(
            merchant: String,
            rawText: String = "",
            learnedCategory: ExpenseCategory? = null
        ): ExpenseCategory {
            if (learnedCategory != null) return learnedCategory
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
    /** 金额（单位：分，避免浮点精度误差，例如 1000 = ¥10.00） */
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
