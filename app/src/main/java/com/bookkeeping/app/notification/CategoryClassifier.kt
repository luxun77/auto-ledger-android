package com.bookkeeping.app.notification

import com.bookkeeping.app.data.local.entity.TransactionCategory

// 自动分类器：根据商户名 + 通知/短信/OCR 文本，推测 TransactionCategory。
//
// 四层判断，从准到糙：
//   1. 用户记住过的商户（MerchantRules）——最准，永远优先
//   2. 品牌表（BRAND_RULES）——「瑞幸」「滴滴」这类不会认错的专有名词
//   3. 通用词表（GENERIC_RULES）——「餐厅」「超市」这类行业词
//   4. 都不命中 → OTHER，首页会提醒用户补分类
//
// 品牌表和通用词表都取「命中的最长关键词」：
// 「美团单车」比「美团」长，所以单车归交通而不是餐饮；
// 「话费充值」比「充值」长，所以话费归水电而不是娱乐。
// 以前是按顺序命中第一个就返回，这类词一多就互相抢。
object CategoryClassifier {

    // —— 商家名清洗 ——
    // 同一个商户在不同地方写法不一样：「瑞幸咖啡（国贸店）」「北京瑞幸咖啡股份有限公司」。
    // 清洗之后才能命中用户记住过的映射。
    private val BRACKET = Regex("""[（(【\[][^）)】\]]{0,20}[）)】\]]""")
    private val COMPANY_SUFFIX = Regex("""(股份)?有限公司$|有限责任公司$|集团公司$|分公司$|连锁店$|经营部$|商行$""")
    private val REGION_PREFIX = Regex("""^[\u4e00-\u9fa5]{2,4}(省|市|区|县)""")
    private val PUNCT = Regex("""[\s·・,，。.、_—\-]+""")

    /** 去掉括号后缀、公司后缀、地区前缀。清洗后太短就原样返回，免得把「北京银行」洗成「银行」。 */
    fun cleanMerchant(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        var s = BRACKET.replace(trimmed, "")
        s = COMPANY_SUFFIX.replace(s, "")
        val noRegion = REGION_PREFIX.replace(s, "")
        if (noRegion.length >= 3) s = noRegion
        s = PUNCT.replace(s, " ").trim()
        return s.ifEmpty { trimmed }
    }

    // —— 品牌表：专有名词，认错的可能性很小 ——
    private val BRAND_RULES: List<Pair<TransactionCategory, List<String>>> = listOf(
        TransactionCategory.SALARY to listOf(
            "工资", "薪资", "薪水", "代发工资", "年终奖", "绩效奖金", "津贴", "补贴", "奖金",
        ),
        TransactionCategory.TRANSPORT to listOf(
            "滴滴出行", "滴滴", "高德打车", "T3出行", "曹操出行", "首汽约车", "网约车", "出租车", "打车",
            "12306", "中国铁路", "高铁", "动车", "火车票", "铁路",
            "南方航空", "中国国航", "东方航空", "海南航空", "春秋航空", "吉祥航空", "厦门航空", "机票", "航空",
            "地铁", "公交", "公共交通", "乘车码", "交通卡", "交通出行",
            "ETC", "高速", "过路费", "停车", "加油站", "中国石化", "中国石油", "中石化", "中石油", "壳牌",
            "充电桩", "充电站", "共享单车", "哈啰", "哈罗单车", "美团单车", "青桔", "摩拜", "单车",
        ),
        TransactionCategory.SNACK_DRINK to listOf(
            "星巴克", "Starbucks", "瑞幸咖啡", "瑞幸", "luckin", "库迪", "Cotti", "Costa Coffee",
            "Tims", "Peet", "Manner", "挪瓦咖啡", "幸运咖", "% Arabica", "太平洋咖啡",
            "茶颜悦色", "喜茶", "奈雪", "蜜雪冰城", "霸王茶姬", "古茗", "茶百道", "沪上阿姨", "CoCo",
            "一点点", "书亦烧仙草", "乐乐茶", "茶话弄", "爷爷不泡茶",
            "茉莉奶白", "茉酸奶", "爷爷自在茶", "甜啦啦", "益禾堂", "柠季", "柠檬向右", "茶救星球",
            "良品铺子", "三只松鼠", "来伊份", "百草味", "零食很忙", "赵一鸣", "零食有鸣",
            "零食工坊", "老婆大人零食", "薛记炒货", "好想来零食", "盐津铺子", "鸣鸣很忙",
        ),
        TransactionCategory.FOOD to listOf(
            "麦当劳", "肯德基", "KFC", "汉堡王", "必胜客", "赛百味", "塔斯汀", "华莱士", "德克士",
            "海底捞", "西贝", "外婆家", "呷哺", "南城香", "和府捞面", "眉州东坡", "太二", "九毛九",
            "老乡鸡", "乡村基", "真功夫", "永和大王", "沙县小吃", "兰州拉面", "桂林米粉", "螺蛳粉",
            "美团外卖", "饿了么", "饿了吗", "美团", "大众点评", "抖音团购",
        ),
        TransactionCategory.SHOPPING to listOf(
            "淘宝", "天猫", "京东", "拼多多", "唯品会", "1688", "考拉", "得物", "闲鱼", "网易严选",
            "苹果", "Apple", "华为", "小米", "OPPO", "vivo", "荣耀", "三星",
            "Nike", "Adidas", "优衣库", "无印良品", "MUJI", "宜家", "IKEA", "迪卡侬",
            "屈臣氏", "名创优品", "丝芙兰", "屈臣氏", "调色师", "WOWA",
            "7-11", "7-Eleven", "全家", "FamilyMart", "罗森", "Lawson", "便利蜂", "美宜佳", "十足",
            "永辉", "沃尔玛", "Walmart", "Costco", "山姆", "家乐福", "大润发", "物美", "联华",
            "盒马", "叮咚买菜", "美团买菜", "多多买菜", "朴朴", "钱大妈",
            "顺丰", "中通", "圆通", "韵达", "申通", "极兔", "菜鸟", "京东快递", "快递",
        ),
        TransactionCategory.ENTERTAINMENT to listOf(
            "Steam", "Epic", "PlayStation", "PSN", "Switch", "任天堂", "Xbox", "腾讯游戏", "网易游戏",
            "米哈游", "原神", "王者荣耀", "英雄联盟", "和平精英", "皮肤",
            "腾讯视频", "爱奇艺", "优酷", "芒果TV", "Netflix", "Disney", "HBO", "Spotify",
            "Apple Music", "网易云音乐", "QQ音乐", "酷狗", "酷我",
            "万达影城", "CGV", "UME", "大地影院", "电影院", "电影", "演出", "演唱会", "话剧", "展览",
            "B站", "bilibili", "抖音", "快手", "小红书", "KTV", "唱吧", "剧本杀", "密室",
            "彩票", "体彩", "福彩", "景区", "门票", "旅游", "旅行", "酒店", "宾馆", "民宿", "度假",
        ),
        TransactionCategory.HOUSING to listOf(
            "房租", "租金", "物业费", "物业", "中介费", "押金", "自如", "相寓", "贝壳找房", "链家",
            "我爱我家", "房贷", "按揭", "装修", "家政", "保洁", "搬家",
        ),
        TransactionCategory.UTILITIES to listOf(
            "水费", "电费", "水电费", "燃气费", "燃气", "煤气", "热力", "供暖", "取暖费",
            "网费", "宽带", "话费", "流量充值", "话费充值", "手机充值",
            "中国移动", "中国联通", "中国电信", "移动通信", "供电", "自来水", "自来水公司",
        ),
        TransactionCategory.HEALTH to listOf(
            "医院", "药店", "药房", "挂号", "诊所", "体检", "口腔", "牙科", "眼科", "眼镜",
            "医保", "疫苗", "医药", "医疗", "美团买药", "阿里健康", "京东健康", "叮当快药", "益丰", "老百姓大药房",
        ),
        TransactionCategory.EDUCATION to listOf(
            "学费", "培训", "课程", "网课", "得到", "极客时间", "教材", "书店", "当当", "Kindle",
            "Audible", "新东方", "学而思", "猿辅导", "作业帮", "高途", "知乎盐选", "知识星球", "樊登",
        ),
        TransactionCategory.TRANSFER to listOf(
            "转账", "转入", "转出", "汇款", "红包", "零钱提现", "提现",
        ),
    )

    // —— 通用词表：行业词，命中说明是哪一类生意 ——
    private val GENERIC_RULES: List<Pair<TransactionCategory, List<String>>> = listOf(
        TransactionCategory.SNACK_DRINK to listOf(
            "零食", "休闲食品", "炒货", "薯片", "坚果", "瓜子", "果脯", "辣条", "巧克力", "果冻",
            "糖果", "饼干", "小卖部零食", "奶茶", "茶饮", "果茶", "柠檬茶", "饮品", "饮料",
            "咖啡", "拿铁", "冷萃", "卡布奇诺", "摩卡咖啡", "Coffee", "奶盖", "鲜榨果汁", "冰淇淋",
            "雪糕", "汽水", "可口可乐", "百事可乐", "气泡水", "果汁", "酸奶",
        ),
        TransactionCategory.FOOD to listOf(
            "餐厅", "酒楼", "饭店", "餐饮", "面馆", "食品", "美食",
            "烘焙", "蛋糕", "面包", "早餐", "午餐", "晚餐", "夜宵", "外卖", "小吃", "快餐",
            "自助餐", "料理", "寿司", "烤肉", "串串", "米线", "馄饨", "饺子", "包子", "粥",
            "豆浆", "火锅", "烧烤", "麻辣烫", "食堂", "茶馆",
            // 店铺后缀：个体户小店的名字里只要带这些字，就能认出是干什么的
            "包子铺", "包子店", "面馆", "粉馆", "饭馆", "粥铺", "汤馆", "卤味", "熟食", "炸鸡",
            "汉堡店", "披萨", "煎饼", "锅贴", "烧饼", "油条", "豆花", "糖水", "甜品", "冰室",
            "茶餐厅", "烤鸭", "烧腊", "肠粉", "点心", "饺子馆", "馄饨店", "抄手", "刀削面",
            "牛肉面", "热干面", "凉皮", "肉夹馍", "砂锅", "煲仔", "焖锅", "烤鱼", "酸菜鱼",
            "麻辣香锅", "干锅", "冒菜", "钵钵鸡", "关东煮", "串串香", "牛排", "自助餐厅",
        ),
        TransactionCategory.TRANSPORT to listOf(
            "交通", "出行", "乘车", "车费", "油费", "加油", "充电", "停车费", "通行费", "票务", "车票", "船票",
            "停车场", "洗车", "修车", "汽修", "汽车维修", "轮胎", "地铁站", "公交站", "充电桩",
        ),
        TransactionCategory.SHOPPING to listOf(
            "超市", "便利店", "商场", "百货", "商贸", "购物", "网店", "旗舰店", "专营店",
            "服饰", "服装", "鞋店", "箱包", "美妆", "化妆品", "数码", "电器", "家电", "家居",
            "家具", "建材", "母婴", "宠物", "玩具", "文具", "鲜花", "水果", "蔬菜", "生鲜", "买菜",
            "五金", "日用", "杂货", "烟酒", "茶叶",
            "副食店", "杂货店", "批发部", "经营部", "商行", "门市部", "商店", "专卖店",
            "五金店", "文具店", "花店", "水果店", "粮油店", "烟酒店", "服装店", "鞋店",
            "箱包店", "美妆店", "数码店", "电器店", "家电店", "家居店", "家具店", "建材店",
            "母婴店", "宠物店", "玩具店", "蔬菜店", "生鲜店", "蛋糕店", "面包店",
        ),
        TransactionCategory.ENTERTAINMENT to listOf(
            "娱乐", "游戏", "充值", "会员", "订阅", "视频会员", "音乐会员", "健身", "游泳", "球馆", "滑雪",
            "影院", "影城", "剧院", "网吧", "游戏厅", "电玩城", "桌游", "密室", "剧本杀", "温泉",
            "游乐园", "动物园", "植物园", "博物馆", "展览馆", "羽毛球馆", "游泳馆", "篮球场",
            "足球场", "网球场", "台球厅", "保龄球", "瑜伽", "轰趴",
        ),
        TransactionCategory.HOUSING to listOf("住房", "租房", "物业", "维修", "物业服务"),
        TransactionCategory.UTILITIES to listOf("水电", "燃气", "供暖", "宽带", "话费", "流量", "公用事业"),
        TransactionCategory.HEALTH to listOf(
            "药房", "诊所", "体检", "牙科", "眼科", "医疗", "护理",
            "卫生站", "眼镜店", "口腔", "中医馆", "推拿", "理疗",
        ),
        TransactionCategory.EDUCATION to listOf("教育", "学校", "图书", "学习", "考试", "报名费"),
        TransactionCategory.TRANSFER to listOf("转账", "汇款", "红包"),
    )

    /** 命中的最长关键词所属的分类；一个都没命中返回 null。 */
    private fun longestMatch(
        text: String,
        rules: List<Pair<TransactionCategory, List<String>>>,
    ): TransactionCategory? {
        var best: TransactionCategory? = null
        var bestLen = 0
        for ((category, keywords) in rules) {
            for (keyword in keywords) {
                if (keyword.length > bestLen && text.contains(keyword, ignoreCase = true)) {
                    best = category
                    bestLen = keyword.length
                }
            }
        }
        return best
    }

    private fun remembered(name: String): TransactionCategory? {
        val v = MerchantRules.categoryFor(name) ?: return null
        return runCatching { TransactionCategory.valueOf(v) }.getOrNull()
    }

    private val coffeeGoods = Regex("""咖啡(?:机|杯|色|壶|磨豆器|滤纸|器具)|Coffee (?:Machine|Maker|Cup)""", RegexOption.IGNORE_CASE)
    private val drinkOrSnack = (GENERIC_RULES + BRAND_RULES)
        .filter { it.first == TransactionCategory.SNACK_DRINK }
        .flatMap { it.second }
    private val deliveryPlatforms = listOf("美团", "饿了么", "饿了吗", "大众点评", "抖音团购")

    // 输入：商户名 + 上下文文本（如通知正文、短信正文）
    // 输出：匹配到的分类，没有就 OTHER
    fun classify(merchant: String, contextText: String = ""): TransactionCategory {
        val cleaned = cleanMerchant(merchant)
        // 1. 用户记住过的商户永远优先：原名 → 清洗后的名字 → 记住的名字是新名字的一部分
        remembered(merchant)?.let { return it }
        if (cleaned != merchant) remembered(cleaned)?.let { return it }
        MerchantRules.findContaining(merchant)?.let { v ->
            runCatching { return TransactionCategory.valueOf(v) }
        }
        // 2. 品牌表：先只看商家名（最准），没命中再看全文
        val nameHaystack = coffeeGoods.replace(cleaned.ifEmpty { merchant }, "")
        val full = coffeeGoods.replace("$merchant $contextText", "")
        val named = longestMatch(nameHaystack, BRAND_RULES)
        // 优先采用专门店的名称。便利店和外卖平台只有在明确写出商品时才细分。
        if (named != null && named != TransactionCategory.SHOPPING &&
            !(named == TransactionCategory.FOOD && deliveryPlatforms.any { it in nameHaystack })
        ) return named
        if (drinkOrSnack.any { full.contains(it, ignoreCase = true) }) return TransactionCategory.SNACK_DRINK
        if (named != null) return named
        longestMatch(full, BRAND_RULES)?.let { return it }
        // 3. 通用词表
        longestMatch(full, GENERIC_RULES)?.let { return it }
        return TransactionCategory.OTHER
    }
}
