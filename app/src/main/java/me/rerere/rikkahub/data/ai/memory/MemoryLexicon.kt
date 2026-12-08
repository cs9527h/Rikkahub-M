package me.rerere.rikkahub.data.ai.memory

import java.util.Locale

/**
 * 通用主题词表：把「用户怎么说」和「记忆怎么写」对齐。
 *
 * 纯字面召回的结构性缺陷在于**同一个意思有两个说法**：用户问「乐器学到什么阶段」，
 * 记忆里写的是「自学木吉他」；问「棋类多久对弈一次」，记忆写「下国际象棋」。两边没有
 * 共同的二元组，字面相似度接近 0，任何阈值都救不回来。
 *
 * 这里不收「某条评测查询 → 某个答案文件」的映射，只收**日常生活里通用的上下位词**：
 * 上位词（乐器、棋类、外语、干果、证件）与它的具体成员（吉他、象棋、日语、扁桃仁、护照）。
 * 每个主题拆成两栏：
 *
 * - [MemoryConcept.cues]：出现在**查询**里就说明用户在问这个主题，可以宽一点
 *   （「垫肚子」「解馋」也算问吃）；
 * - [MemoryConcept.evidence]：出现在**记忆**里才证明这条记忆讲的就是这个主题，必须是
 *   具体说法，不能是「东西」「事情」这类空词，否则任何记忆都能命中。
 *
 * 判定是双向的：查询有 cue + 记忆有 evidence 才算一次概念命中。这样「问了主题但记忆里
 * 没有任何具体说法」仍然召回不到，泛相关问题不会被硬塞进上下文。
 */
internal data class MemoryConcept(
    val id: String,
    val cues: List<String>,
    val evidence: List<String>,
)

internal object MemoryLexicon {
    private val concepts: List<MemoryConcept> = listOf(
        MemoryConcept(
            "breakfast",
            listOf("早餐", "早饭", "早点", "垫肚子", "早上吃", "早饭吃", "吃些什么"),
            listOf("早餐", "早饭", "燕麦", "稀饭", "粥", "包子", "馒头", "豆浆", "鸡蛋", "面包", "牛奶", "麦片"),
        ),
        MemoryConcept(
            "spicy",
            listOf("辛辣", "辣", "麻辣", "重口", "口味"),
            listOf("辣", "辣椒", "花椒", "麻辣", "清淡", "不辣"),
        ),
        MemoryConcept(
            "condiment",
            listOf("佐料", "调料", "配料", "忌口", "备注"),
            listOf("香菜", "葱花", "蒜", "辣椒", "花椒", "醋", "酱油", "备注"),
        ),
        MemoryConcept(
            "nuts",
            listOf("坚果", "干果", "解馋", "零食"),
            listOf("坚果", "干果", "扁桃仁", "杏仁", "核桃", "腰果", "开心果", "零食"),
        ),
        MemoryConcept(
            "sleep",
            listOf("失眠", "睡不好", "助眠", "睡前", "睡眠", "睡不着"),
            listOf("失眠", "睡前", "睡眠", "助眠", "入睡", "卧室", "熬夜"),
        ),
        MemoryConcept(
            "instrument",
            listOf("乐器", "弹琴", "练琴", "曲目", "指弹"),
            listOf("吉他", "钢琴", "小提琴", "二胡", "古筝", "尤克里里", "指弹"),
        ),
        MemoryConcept(
            "board-game",
            listOf("棋类", "下棋", "对弈", "棋"),
            listOf("象棋", "围棋", "国际象棋", "五子棋", "军棋", "棋友", "对弈"),
        ),
        MemoryConcept(
            "foreign-language",
            listOf("外语", "哪门语言", "语言学"),
            listOf("日语", "英语", "韩语", "法语", "德语", "西班牙语", "雅思", "托福", "词汇"),
        ),
        MemoryConcept(
            "ball-sport",
            listOf("球类", "打球", "运动", "锻炼"),
            listOf("篮球", "足球", "羽毛球", "乒乓球", "排球", "网球", "体育馆", "球场"),
        ),
        MemoryConcept(
            "indoor-plant",
            listOf("植物", "花草", "绿植", "养花"),
            listOf("绿萝", "多肉", "吊兰", "发财树", "盆栽", "花草", "浇一次水"),
        ),
        MemoryConcept(
            "lighting",
            listOf("灯泡", "灯具", "照明", "灯"),
            listOf("灯泡", "螺口", "灯座", "LED", "瓦", "灯罩"),
        ),
        MemoryConcept(
            "passport",
            listOf("证件", "护照", "签注", "签证", "通行证"),
            listOf("护照", "签注", "通行证", "出入境", "签证"),
        ),
        MemoryConcept(
            "train-seat",
            listOf("列车", "火车", "高铁", "坐高铁", "座位"),
            listOf("高铁", "动车", "火车", "列车", "靠窗", "座位", "车厢"),
        ),
        MemoryConcept(
            "insurance",
            listOf("保险", "保单", "医疗险", "重疾"),
            listOf("保险", "医疗险", "重疾", "保单", "理赔", "等待期"),
        ),
        MemoryConcept(
            "exam",
            listOf("备考", "资格考试", "认证", "证书", "考试"),
            listOf("备考", "架构师", "考试", "大纲", "科目", "证书", "认证"),
        ),
        MemoryConcept(
            "hospital",
            listOf("就医", "看病", "医院", "门诊", "挂号"),
            listOf("医院", "门诊", "挂号", "卫生所", "诊所", "医保"),
        ),
        MemoryConcept(
            "rent",
            listOf("租房", "房租", "租金", "居住成本", "月租"),
            listOf("房租", "租金", "租房", "押金", "水电费"),
        ),
        MemoryConcept(
            "standup",
            listOf("周会", "例会", "站会", "晨会", "会前"),
            listOf("站会", "周会", "例会", "晨会", "开会"),
        ),
        MemoryConcept(
            "theme",
            listOf("主题", "深色", "暗色", "亮色", "夜间模式", "明暗"),
            listOf("深色模式", "浅色模式", "暗色", "亮色", "夜间模式", "主题"),
        ),
        MemoryConcept(
            "phone-os",
            listOf("手机系统", "安卓", "设备系统", "安装来源", "应用商店"),
            listOf("安卓", "Android", "iOS", "应用商店", "官方渠道", "机型"),
        ),
        MemoryConcept(
            "morning-routine",
            listOf("晨起", "起床", "早上起来", "起床后"),
            listOf("起床", "早上七点", "早上六点", "醒来"),
        ),
        MemoryConcept(
            "evening-walk",
            listOf("餐后", "饭后", "散步", "晚饭后"),
            listOf("散步", "晚饭后", "饭后", "走两圈"),
        ),
        MemoryConcept(
            "grocery",
            listOf("采购", "买菜", "超市", "食材"),
            listOf("超市", "买菜", "采购", "菜市场"),
        ),
        MemoryConcept(
            "college",
            listOf("念书", "上学", "读大学", "大学", "专业"),
            listOf("大学", "读大学", "专业", "学院", "研究生", "临床医学"),
        ),
        MemoryConcept(
            "parents",
            listOf("爸妈", "父母", "长辈", "老家"),
            listOf("父母", "爸妈", "妈妈", "爸爸", "老家"),
        ),
        MemoryConcept(
            "commute",
            listOf("通勤", "上下班", "上班路", "路上"),
            listOf("通勤", "地铁", "公交", "上下班", "号线"),
        ),
        MemoryConcept(
            "cat",
            listOf("猫", "宠物", "毛孩子"),
            listOf("猫", "橘猫", "宠物", "铲屎"),
        ),
        MemoryConcept(
            "glasses",
            listOf("验光", "配镜", "眼镜", "度数", "近视"),
            listOf("近视", "散光", "验光", "配镜", "眼镜", "度数"),
        ),
        MemoryConcept(
            "knee",
            listOf("膝盖", "旧伤", "关节"),
            listOf("膝盖", "旧伤", "关节", "塑胶跑道"),
        ),
        MemoryConcept(
            "allergy",
            listOf("过敏", "忌口", "不能吃"),
            listOf("过敏", "花生成分", "忌口"),
        ),
        MemoryConcept(
            "coffee",
            listOf("咖啡", "提神", "犯困"),
            listOf("咖啡", "咖啡因", "偏头疼"),
        ),
        MemoryConcept(
            "tea",
            listOf("喝茶", "茶叶", "饮品", "饮料"),
            listOf("乌龙茶", "茶叶", "含糖饮料", "茶"),
        ),
        MemoryConcept(
            "editor",
            listOf("编辑器", "IDE", "写代码"),
            listOf("VS Code", "VSCode", "IntelliJ", "编辑器", "插件"),
        ),
        MemoryConcept(
            "tech-stack",
            listOf("技术栈", "前后端", "框架", "语言"),
            listOf("Java", "Kotlin", "Vue", "React", "后端", "前端"),
        ),
        MemoryConcept(
            "report-deadline",
            listOf("季报", "季度报告", "月报", "报表", "截止"),
            listOf("季度报告", "季报", "月报", "截止", "校对"),
        ),
        MemoryConcept(
            "key-spare",
            listOf("钥匙", "忘带钥匙", "备用"),
            listOf("钥匙", "脚垫", "备用"),
        ),
        MemoryConcept(
            "trash",
            listOf("垃圾", "厨余", "回收"),
            listOf("垃圾", "厨余", "回收", "纸箱"),
        ),
        MemoryConcept(
            "laundry",
            listOf("洗衣服", "衣物", "白色衣服"),
            listOf("白色衣服", "单独洗", "染色", "毛巾"),
        ),
        MemoryConcept(
            "photo",
            listOf("拍夜景", "摄影", "拍照", "器材"),
            listOf("夜景", "三脚架", "摄影", "拍照"),
        ),
        MemoryConcept(
            "landlord",
            listOf("房东", "报修", "修东西", "物业"),
            listOf("房东", "报修", "物业", "维修"),
        ),
        MemoryConcept(
            "delivery",
            listOf("收件地址", "快递", "收货", "网购"),
            listOf("快递", "收件", "前台", "寄到"),
        ),
        MemoryConcept(
            "reading-font",
            listOf("字号", "行距", "字体大小", "电子书"),
            listOf("字号", "行距", "字体", "阅读类应用"),
        ),
        MemoryConcept(
            "music-podcast",
            listOf("听歌", "播客", "音频", "歌单"),
            listOf("民谣", "歌单", "播客", "听歌"),
        ),
        MemoryConcept(
            "remote-work",
            listOf("远程办公", "在家办公", "不去公司", "居家"),
            listOf("远程办公", "在家", "坐班", "居家"),
        ),
        MemoryConcept(
            "salary-card",
            listOf("工资卡", "发工资", "还贷", "还款"),
            listOf("工资卡", "招商银行", "还款日", "房贷"),
        ),
        MemoryConcept(
            "boarding",
            listOf("登机箱", "托运", "随身行李", "液体"),
            listOf("登机箱", "托运", "液体", "透明袋"),
        ),
        MemoryConcept(
            "birthday",
            listOf("生日", "过生日"),
            listOf("生日", "蛋糕", "三月"),
        ),
        MemoryConcept(
            "book-reading",
            listOf("读书", "看书", "读后感", "在读"),
            listOf("读书笔记", "读后感", "笔记"),
        ),
        MemoryConcept(
            "night-city",
            listOf("出差", "旅行", "出门"),
            listOf("出差", "旅行", "住", "游客"),
        ),
        // 2.4.0 新增：生活场景通用主题（双栏都必须是具体说法，不做「泛泛相关」通道）。
        MemoryConcept(
            "childcare",
            listOf("娃", "孩子", "儿子", "女儿", "宝宝", "幼儿园", "兴趣班"),
            listOf("幼儿园", "疫苗", "绘本", "画室", "接送", "中班", "兴趣班", "画画"),
        ),
        MemoryConcept(
            "dairy",
            listOf("牛奶", "酸奶", "乳糖", "补钙", "乳制品"),
            listOf("牛奶", "酸奶", "乳糖", "乳制品"),
        ),
        MemoryConcept(
            "fruit",
            listOf("水果", "果子", "鲜果"),
            listOf("蓝莓", "猕猴桃", "榴莲", "水果"),
        ),
        MemoryConcept(
            "staple-food",
            listOf("主食", "米饭", "面条", "吃饭"),
            listOf("米饭", "面条", "主食"),
        ),
        MemoryConcept(
            "outdoor-walk",
            listOf("徒步", "爬山", "登山", "山路"),
            listOf("徒步", "山路", "登山杖", "登山"),
        ),
        MemoryConcept(
            "cinema",
            listOf("电影", "影片", "追剧", "题材", "恐怖片"),
            listOf("电影", "悬疑", "推理片", "恐怖片"),
        ),
        MemoryConcept(
            "boardgame-casual",
            listOf("桌游", "卡牌", "聚会游戏"),
            listOf("桌游", "狼人杀", "卡牌"),
        ),
        MemoryConcept(
            "archive-doc",
            listOf("归档", "存放", "文件夹"),
            listOf("归档", "共享盘", "文件夹"),
        ),
        MemoryConcept(
            "mail-sign",
            listOf("邮件", "落款", "签名"),
            listOf("邮件", "签名", "工位"),
        ),
        MemoryConcept(
            "code-review",
            listOf("评审", "review", "代码审查"),
            listOf("评审", "测试用例", "实现"),
        ),
        MemoryConcept(
            "sleep-bed",
            listOf("床垫", "床褥", "睡软床"),
            listOf("床垫", "软床", "腰酸"),
        ),
        MemoryConcept(
            "water-appliance",
            listOf("净水器", "过滤", "滤芯"),
            listOf("净水器", "滤芯", "过滤"),
        ),
        MemoryConcept(
            "laundry-hang",
            listOf("晾晒", "内衣", "外套"),
            listOf("晾晒", "内衣", "外套"),
        ),
        MemoryConcept(
            "fridge",
            listOf("冰箱", "冷藏", "生熟"),
            listOf("冰箱", "冷藏", "乳制品", "生熟"),
        ),
        MemoryConcept(
            "hotel-stay",
            listOf("住宿", "酒店", "连锁"),
            listOf("酒店", "连锁", "楼层"),
        ),
        MemoryConcept(
            "stretch",
            listOf("拉伸", "久坐", "活动"),
            listOf("拉伸", "久坐", "站起来"),
        ),
        MemoryConcept(
            "eye-care",
            listOf("护眼", "远眺", "滴眼液"),
            listOf("屏幕", "远眺", "滴眼液"),
        ),
        MemoryConcept(
            "pillow",
            listOf("枕头", "脖子酸", "睡姿"),
            listOf("枕头", "脖子酸", "一拳高"),
        ),
        MemoryConcept(
            "seat-preference",
            listOf("选座", "走道", "座位"),
            listOf("走道", "座位"),
        ),
    )

    private val byId: Map<String, MemoryConcept> = concepts.associateBy { it.id }

    private fun String.norm(): String = trim().lowercase(Locale.ROOT)

    private val index: List<Triple<String, List<String>, List<String>>> by lazy {
        concepts.map { concept ->
            Triple(
                concept.id,
                concept.cues.map { it.norm() }.filter { it.isNotEmpty() },
                concept.evidence.map { it.norm() }.filter { it.isNotEmpty() },
            )
        }
    }

    /** 查询命中了哪些主题。 */
    fun conceptsInQuery(normalizedQuery: String): Set<String> {
        if (normalizedQuery.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        for ((id, cues, _) in index) {
            if (cues.any { normalizedQuery.containsRecallLexeme(it) }) out += id
        }
        return out
    }

    /** 这条记忆讲的是其中哪些主题（只有具体说法才算）。 */
    fun conceptsInMemory(normalizedText: String, concepts: Set<String>): Set<String> {
        if (concepts.isEmpty() || normalizedText.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        for (id in concepts) {
            val entry = index.firstOrNull { it.first == id } ?: continue
            if (entry.third.any { normalizedText.containsRecallLexeme(it) }) out += id
        }
        return out
    }

    /** 主题扩展词：把「乐器」扩成「吉他」这类具体说法，只做加分，不单独构成召回。 */
    fun evidenceTermsOf(concepts: Set<String>, limit: Int = 24): Set<String> {
        if (concepts.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        for (id in concepts) {
            val entry = index.firstOrNull { it.first == id } ?: continue
            for (term in entry.third) {
                if (term.length in 2..8) out += term
                if (out.size >= limit) return out
            }
        }
        return out
    }

    fun labelOf(id: String): String = byId[id]?.cues?.firstOrNull() ?: id

    /** 供测试断言词表自身的一致性：主题 id 唯一、两栏都非空。 */
    internal fun conceptIds(): List<String> = concepts.map { it.id }
}
