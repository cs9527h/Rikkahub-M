package me.rerere.rikkahub.data.ai.memory

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.data.ai.memory.legacy.LegacyRecallEngine
import me.rerere.rikkahub.data.model.MemoryFile
import me.rerere.rikkahub.data.skills.SkillFrontmatterParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * RM-033 召回准确率基线：100 条标注查询，按 Recall@5 统计。
 *
 * 标注集是本仓库手写的**合成集**（10 个主题 × 10 种问法），不包含任何真实用户聊天内容；
 * 它衡量的是「同一批本地记忆，换一种说法还能不能排进前 5」，不是真实用户分布下的准确率。
 *
 * 本轮用**真实旧引擎**（1156fe70 的 MemoryRecallEngine，逐字副本见
 * [me.rerere.rikkahub.data.ai.memory.legacy.LegacyRecallEngine]）在同一语料上做四组对照：
 * 旧/新 × 10 份/50 份候选。naiveRank 仅作为「简化对照」保留，不再代表旧实现。
 *
 * 2026-12-02 实测（50 份语料，IDF + 同义扩展）：Recall@5 = 85%（85/100）、Recall@1 = 72%、
 * MRR@5 = 0.785、空结果 2 条；旧引擎同语料 Recall@5 = 55%、空结果 30 条。
 * 85% 是**计划建议目标**，且合成集 + 人工同义表意味着真实分布仍未验证，RM-033 不因此「正式验收」。
 * 逐题明细、四组对照与 holdout 结果写到 build/reports/memory-recall/，由 CI 作为产物保留。
 */
class MemoryRecallEvalTest {

    private data class Probe(val kind: String, val query: String, val expected: String?)

    private data class Topic(
        val path: String,
        val name: String,
        val description: String,
        val aliases: List<String>,
        val body: String,
        val queries: List<String>,
    )

    private companion object {
        /** 召回目标：前 5 条里出现标注文件 */
        const val TOP_K = 5

        /** 计划书的建议目标，尚未达成 */
        const val TARGET_RECALL = 0.85

        /**
         * 2026-12-02 实测（50 份语料，IDF + 同义扩展，CI 数值以每次运行的测试输出为准）。
         * 这里把它当作**回归闸门**：低于实测值说明召回变差了。
         * 结论分两行写清楚：合成集上 85%（85/100）刚好达到计划建议目标；
         * 但同义表是按观察到的词面缺口人工整理的，holdout 同义改写只有 10/16，真实分布仍未验证。
         */
        const val MEASURED_RECALL_AT5 = 0.85

        /** 10 个有标注查询的主题（100 条问法） */
        val labeledTopics = listOf(
            Topic(
                path = "/topics/project.md",
                name = "project",
                description = "项目技术栈与工程约定",
                aliases = listOf("技术栈", "技术选型", "工程约定"),
                body = """
                    - [stated] 客户端用 Kotlin 写，界面是 Jetpack Compose，本地数据库用 Room
                    - [stated] 架构按 MVVM 分层，对象实例由 Koin 注入
                    - [stated] 构建脚本用 Gradle 版本目录统一管理依赖版本
                """.trimIndent(),
                queries = listOf(
                    "我这个 App 用什么语言和框架写的",
                    "依赖注入是怎么做的",
                    "项目的架构模式是什么",
                    "界面是用什么搭的",
                    "本地数据库选的哪个库",
                    "构建脚本里版本号怎么管的",
                    "代码怎么分层的",
                    "我在做的项目大概是什么技术组合",
                    "对象实例是谁负责提供",
                    "工程整体约定有哪些",
                ),
            ),
            Topic(
                path = "/topics/db.md",
                name = "db",
                description = "数据库版本与迁移约定",
                aliases = listOf("数据库迁移", "迁移", "schema"),
                body = """
                    - [stated] AppDatabase 当前版本 42
                    - [stated] 每次改表都要补一条 Migration，并把生成的 schema json 一起提交
                    - [stated] 迁移用 MigrationTestHelper 写用例，验证旧数据保留
                """.trimIndent(),
                queries = listOf(
                    "数据库版本现在是多少",
                    "改表要做哪些事",
                    "迁移测试怎么写",
                    "schema 文件放哪",
                    "加字段会不会清库",
                    "Room 升级流程是什么",
                    "数据库版本号在哪改",
                    "表结构变更的规矩",
                    "老用户升级数据会丢吗",
                    "怎么验证旧数据还在",
                ),
            ),
            Topic(
                path = "/topics/prompt-cache.md",
                name = "prompt-cache",
                description = "提示词缓存与请求前缀稳定性",
                aliases = listOf("缓存", "前缀", "prompt cache"),
                body = """
                    - [stated] 系统消息和已经发出的历史必须逐字不变，否则前缀失效
                    - [stated] 记忆召回只拼在最新一条用户消息末尾，不写回历史
                    - [stated] 日期占位符按每条消息自己的发送时间渲染，跨天不重写历史
                """.trimIndent(),
                queries = listOf(
                    "为什么两个请求要长得一样",
                    "前缀不变有什么好处",
                    "系统提示词能不能每次改",
                    "缓存命中看什么",
                    "历史消息会不会被重写",
                    "日期占位符跨天怎么办",
                    "召回内容放哪里不影响缓存",
                    "同样的输入要产生同样的请求",
                    "缓存失效的常见原因",
                    "记忆注入位置有讲究吗",
                ),
            ),
            Topic(
                path = "/topics/release.md",
                name = "release",
                description = "发版流程与产物校验",
                aliases = listOf("发版", "打包", "签名"),
                body = """
                    - [stated] 版本号写在 build.gradle.kts，versionName 与 versionCode 一起改
                    - [stated] 发布工作流会校验版本号、包名与证书 SHA-256，只接受一个通用包
                    - [stated] 通用包同时包含 arm64-v8a 与 x86_64，产物附 SHA256SUMS
                """.trimIndent(),
                queries = listOf(
                    "怎么发一个新版本",
                    "包名和签名会不会变",
                    "通用包包含哪些架构",
                    "发布前要检查什么",
                    "证书指纹在哪比",
                    "版本号改哪个文件",
                    "构建产物怎么校验",
                    "为什么只能有一个 APK",
                    "发布的校验和怎么生成",
                    "两个 ABI 怎么打进去",
                ),
            ),
            Topic(
                path = "/topics/update.md",
                name = "update",
                description = "应用内更新检查与下载源",
                aliases = listOf("更新", "升级", "备用源"),
                body = """
                    - [stated] 优先查 GitHub Release，失败再切国内镜像的 manifest.json
                    - [stated] 下载完校验 sha256，支持断点续传与有限次重试
                    - [stated] 安装包放缓存目录，用系统安装器拉起
                """.trimIndent(),
                queries = listOf(
                    "检查更新走哪个地址",
                    "下载失败会重试吗",
                    "断点续传支持吗",
                    "国内下载慢怎么办",
                    "安装包下完怎么验证",
                    "镜像清单里有什么",
                    "下载中断了能接着下吗",
                    "更新源切换逻辑",
                    "APK 校验不通过会怎样",
                    "更新包放哪个目录",
                ),
            ),
            Topic(
                path = "/topics/telemetry.md",
                name = "telemetry",
                description = "匿名使用统计的范围与开关",
                aliases = listOf("统计", "匿名统计", "遥测"),
                body = """
                    - [stated] 只上报随机安装标识、应用版本、Android 版本与活跃日期
                    - [stated] 默认开启，开关在开发者选项里，关掉后立即停止请求
                    - [stated] 可以删除已经上报的数据，服务端只留哈希
                """.trimIndent(),
                queries = listOf(
                    "会上传聊天内容吗",
                    "统计开关在哪",
                    "默认是开还是关",
                    "上报了哪些字段",
                    "能不能删除已经上报的数据",
                    "安装标识是什么",
                    "关掉之后还会发请求吗",
                    "隐私方面收集了什么",
                    "会记录 IP 吗",
                    "统计范围有多大",
                ),
            ),
            Topic(
                path = "/topics/floating.md",
                name = "floating",
                description = "悬浮球交互与手势",
                aliases = listOf("悬浮球", "悬浮窗", "气泡"),
                body = """
                    - [stated] 双击打开聊天窗口，按住拖动改变位置
                    - [stated] 长按收起，拖动到屏幕边缘会吸附
                    - [stated] 变形动画的阴影每帧重建，不能走 Shape 缓存
                """.trimIndent(),
                queries = listOf(
                    "桌面那个小球怎么用",
                    "双击有什么效果",
                    "怎么把它挪位置",
                    "长按会怎样",
                    "悬浮窗打开聊天",
                    "拖到边缘会吸附吗",
                    "小球挡住内容能收起来吗",
                    "手势冲突怎么处理",
                    "悬浮球动画卡顿",
                    "怎么关闭这个浮层",
                ),
            ),
            Topic(
                path = "/topics/asr.md",
                name = "asr",
                description = "语音输入与录音",
                aliases = listOf("语音输入", "录音", "转写"),
                body = """
                    - [stated] 按住说话松开转成文字，需要麦克风权限
                    - [stated] 录音时保持屏幕常亮，避免中途灭屏
                    - [stated] 识别结果写进输入框，不自动发送
                """.trimIndent(),
                queries = listOf(
                    "怎么用语音打字",
                    "录音要什么权限",
                    "说话的时候屏幕会灭吗",
                    "松开之后文字在哪",
                    "录到一半断了怎么办",
                    "麦克风没声音",
                    "长按说话还是点击",
                    "语音输入在哪打开",
                    "识别完会自动发出去吗",
                    "边说边转可以吗",
                ),
            ),
            Topic(
                path = "/topics/backup.md",
                name = "backup",
                description = "本地备份与恢复",
                aliases = listOf("备份", "恢复", "导出"),
                body = """
                    - [stated] 备份包含会话、助手、设置与记忆，打成压缩包
                    - [stated] 恢复前校验完整性，失败不动现有数据
                    - [stated] 备份文件默认留在应用目录，可手动导出
                """.trimIndent(),
                queries = listOf(
                    "换手机怎么把数据搬过去",
                    "备份里有什么",
                    "恢复失败会怎样",
                    "备份文件能加密吗",
                    "怎么导出聊天记录",
                    "恢复会不会覆盖现在的数据",
                    "备份放在哪",
                    "备份文件多大",
                    "能自动备份吗",
                    "恢复前要检查什么",
                ),
            ),
            Topic(
                path = "/topics/theme.md",
                name = "theme",
                description = "外观、深色模式与字号",
                aliases = listOf("主题", "深色模式", "字体"),
                body = """
                    - [stated] 支持跟随系统深色模式与动态取色
                    - [stated] 字号可缩放，布局按比例适配
                    - [stated] 主题设置里可以自定义强调色
                """.trimIndent(),
                queries = listOf(
                    "怎么开夜间模式",
                    "颜色能自己调吗",
                    "字太小怎么放大",
                    "跟随系统主题",
                    "动态取色支持吗",
                    "深色下对比度够吗",
                    "主题在哪设置",
                    "字体大小影响布局吗",
                    "换配色要重启吗",
                    "强调色能换吗",
                ),
            ),
        )

        fun Topic.toMemoryFile(): MemoryFile {
            val aliasText = aliases.joinToString(", ")
            val content = buildString {
                appendLine("---")
                appendLine("name: $name")
                appendLine("description: $description")
                appendLine("aliases: [$aliasText]")
                appendLine("importance: 3")
                appendLine("---")
                appendLine()
                appendLine(body)
            }
            return MemoryFile(path = path, content = content, updatedAt = 1_700_000_000_000)
        }

        /**
         * 40 条没有标注查询的干扰记忆：语料只有 10 份时「返回前 5 条」本身就有一半概率蒙对，
         * Recall@5 会被语料规模放大；补到 50 份之后这个指标才有意义。
         */
        val distractorTopics = listOf(
            Topic(
                path = "/topics/tools.md",
                name = "工具调用与审批",
                description = "模型调用本地工具前的确认流程",
                aliases = listOf("工具", "审批", "tool call"),
                body = """
                    - [stated] 破坏性工具要显式点确认，读操作直接执行
                    - [stated] 工具结果失败时把错误原文回给模型，不吞掉
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/search.md",
                name = "消息搜索",
                description = "跨会话关键字检索",
                aliases = listOf("搜索", "检索", "search"),
                body = """
                    - [stated] 搜索走 FTS，命中高亮片段
                    - [stated] 结果按会话分组，点开跳到对应消息
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/export.md",
                name = "会话导出",
                description = "导出为 Markdown 与 JSON",
                aliases = listOf("导出", "export"),
                body = """
                    - [stated] 导出带时间戳和模型名
                    - [stated] 图片以链接形式保留，不内嵌 base64
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/sync.md",
                name = "多设备同步",
                description = "账号下的配置同步",
                aliases = listOf("同步", "sync"),
                body = """
                    - [stated] 只同步设置和助手配置，不同步聊天记录
                    - [stated] 冲突时以最后修改时间为准
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/notify.md",
                name = "通知与提醒",
                description = "生成完成提醒",
                aliases = listOf("通知", "提醒"),
                body = """
                    - [stated] 后台生成结束时发一条本地通知
                    - [stated] 可以在设置里按会话关掉
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/voice.md",
                name = "语音播报",
                description = "把回复读出来",
                aliases = listOf("播报", "TTS"),
                body = """
                    - [stated] 用系统 TTS，可选语速
                    - [stated] 代码块跳过不读
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/files.md",
                name = "附件与文件",
                description = "聊天里的图片与文档",
                aliases = listOf("附件", "文件"),
                body = """
                    - [stated] 单条消息最多九个附件
                    - [stated] 大文件先压缩再上传
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/models.md",
                name = "模型配置",
                description = "自定义服务商与模型",
                aliases = listOf("模型", "provider"),
                body = """
                    - [stated] 支持 OpenAI 兼容接口
                    - [stated] 每个模型单独设温度
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/cost.md",
                name = "用量与费用",
                description = "Token 统计",
                aliases = listOf("费用", "token"),
                body = """
                    - [stated] 按模型单价估算花费
                    - [stated] 缓存命中的 token 半价
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/errors.md",
                name = "错误提示",
                description = "请求失败的展示",
                aliases = listOf("错误", "重试"),
                body = """
                    - [stated] 网络错误给出重试按钮
                    - [stated] 鉴权失败提示检查密钥
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/longchat.md",
                name = "长对话",
                description = "上下文过长时的处理",
                aliases = listOf("上下文", "裁剪"),
                body = """
                    - [stated] 超出窗口时先裁最早的消息
                    - [stated] 裁掉的部分仍可从数据库翻回
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/markdown.md",
                name = "Markdown 渲染",
                description = "代码块与表格",
                aliases = listOf("渲染", "代码块"),
                body = """
                    - [stated] 代码块带语言标签和复制按钮
                    - [stated] 表格横向可滚动
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/math.md",
                name = "公式渲染",
                description = "LaTeX 显示",
                aliases = listOf("公式", "latex"),
                body = """
                    - [stated] 行内公式用单美元符号
                    - [stated] 渲染失败时退回纯文本
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/shortcut.md",
                name = "快捷指令",
                description = "桌面长按菜单",
                aliases = listOf("快捷方式", "shortcut"),
                body = """
                    - [stated] 长按图标可直接新建对话
                    - [stated] 支持分享文本进来
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/share.md",
                name = "分享会话",
                description = "把对话发给别人",
                aliases = listOf("分享", "share"),
                body = """
                    - [stated] 生成图片长图或纯文本
                    - [stated] 分享前可隐藏模型名
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/import.md",
                name = "导入会话",
                description = "从文件恢复对话",
                aliases = listOf("导入", "import"),
                body = """
                    - [stated] 支持本项目导出的 JSON
                    - [stated] 重复会话按 id 合并
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/privacy.md",
                name = "本地优先",
                description = "数据存放位置",
                aliases = listOf("本地", "privacy"),
                body = """
                    - [stated] 聊天记录只存在本机数据库
                    - [stated] 不经过中转服务器
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/proxy.md",
                name = "网络代理",
                description = "自定义请求出口",
                aliases = listOf("代理", "proxy"),
                body = """
                    - [stated] 支持 HTTP 代理
                    - [stated] 代理只影响模型请求
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/timeout.md",
                name = "超时设置",
                description = "请求多久算失败",
                aliases = listOf("超时", "timeout"),
                body = """
                    - [stated] 默认六十秒
                    - [stated] 流式响应按首字节计时
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/branch.md",
                name = "消息分支",
                description = "同一条消息的多个版本",
                aliases = listOf("分支", "branch"),
                body = """
                    - [stated] 重新生成会产生兄弟分支
                    - [stated] 左右切换保留全部版本
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/prompt.md",
                name = "系统提示词",
                description = "助手人格设定",
                aliases = listOf("提示词", "prompt"),
                body = """
                    - [stated] 每个助手独立一份系统提示词
                    - [stated] 支持变量占位符
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/memory-tool.md",
                name = "记忆工具",
                description = "模型主动读写记忆",
                aliases = listOf("记忆工具", "memory"),
                body = """
                    - [stated] 读记忆走只读工具
                    - [stated] 写入前要用户确认
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/skills.md",
                name = "技能",
                description = "可插拔的能力包",
                aliases = listOf("技能", "skill"),
                body = """
                    - [stated] 技能目录下放 SKILL.md
                    - [stated] 启用后出现在工具列表
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/mcp.md",
                name = "MCP",
                description = "外部工具服务",
                aliases = listOf("mcp", "外部工具"),
                body = """
                    - [stated] 支持 stdio 与 http 两种连接
                    - [stated] 连接失败不影响其它工具
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/terminal.md",
                name = "终端",
                description = "内置命令行",
                aliases = listOf("终端", "shell"),
                body = """
                    - [stated] 只在开发者选项里开启
                    - [stated] 命令输出可折叠
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/webdav.md",
                name = "WebDAV 备份",
                description = "远程备份到网盘",
                aliases = listOf("webdav", "备份"),
                body = """
                    - [stated] 支持断点续传
                    - [stated] 保留最近七份
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/s3.md",
                name = "对象存储",
                description = "S3 兼容备份",
                aliases = listOf("s3", "对象存储"),
                body = """
                    - [stated] 填 endpoint 和桶名
                    - [stated] 密钥只存在本机
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/restore.md",
                name = "恢复备份",
                description = "从备份文件还原",
                aliases = listOf("恢复", "restore"),
                body = """
                    - [stated] 恢复前先做一次本地快照
                    - [stated] 校验不通过直接中止
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/migration.md",
                name = "第三方迁移",
                description = "从别的客户端搬过来",
                aliases = listOf("迁移工具", "第三方"),
                body = """
                    - [stated] 支持常见客户端的导出格式
                    - [stated] 迁移后原文件不动
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/widget.md",
                name = "桌面小组件",
                description = "快速开始对话",
                aliases = listOf("小组件", "widget"),
                body = """
                    - [stated] 四种尺寸
                    - [stated] 点击直接进入新对话
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/desktop.md",
                name = "电脑端",
                description = "在电脑上使用",
                aliases = listOf("桌面端", "desktop"),
                body = """
                    - [stated] 与手机共用同一套数据格式
                    - [stated] 快捷键可自定义
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/keyboard.md",
                name = "输入法",
                description = "中文输入体验",
                aliases = listOf("输入法", "键盘"),
                body = """
                    - [stated] 键盘弹出时列表跟着上移
                    - [stated] 长按发送键换行
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/gesture.md",
                name = "手势",
                description = "侧滑与长按",
                aliases = listOf("手势", "侧滑"),
                body = """
                    - [stated] 侧滑返回会话列表
                    - [stated] 长按消息出菜单
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/theme-color.md",
                name = "配色",
                description = "主题色板",
                aliases = listOf("配色", "主题色"),
                body = """
                    - [stated] 提供十套预设色板
                    - [stated] 也可以从一张图取色
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/font.md",
                name = "字体",
                description = "字号与字形",
                aliases = listOf("字体", "字号"),
                body = """
                    - [stated] 字号跟随系统或手动设置
                    - [stated] 等宽字体用于代码
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/a11y.md",
                name = "无障碍",
                description = "读屏与对比度",
                aliases = listOf("无障碍", "talkback"),
                body = """
                    - [stated] 所有按钮有内容描述
                    - [stated] 支持系统字号放大
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/battery.md",
                name = "省电",
                description = "后台行为",
                aliases = listOf("耗电", "电池"),
                body = """
                    - [stated] 后台不做轮询
                    - [stated] 生成结束立即停掉定时器
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/crash.md",
                name = "崩溃上报",
                description = "本地日志",
                aliases = listOf("崩溃", "crash"),
                body = """
                    - [stated] 崩溃日志只存本地
                    - [stated] 用户可手动导出
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/i18n.md",
                name = "多语言",
                description = "界面语言",
                aliases = listOf("多语言", "i18n"),
                body = """
                    - [stated] 跟随系统语言
                    - [stated] 可手动切换
                """.trimIndent(),
                queries = emptyList(),
            ),
            Topic(
                path = "/topics/perf.md",
                name = "流畅度",
                description = "滚动与渲染",
                aliases = listOf("流畅度", "性能"),
                body = """
                    - [stated] 长列表用分页加载
                    - [stated] 离屏动画暂停
                """.trimIndent(),
                queries = emptyList(),
            ),
        )

        /** 未参与调参的 holdout；只记录，不作为 85% 目标的一部分。 */
        val probes = listOf(
            Probe("paraphrase", "SQLite 表加一列需要做什么", "/topics/db.md"),
            Probe("paraphrase", "数据库改版后老数据还在吗", "/topics/db.md"),
            Probe("paraphrase", "换新机迁移聊天记录", "/topics/backup.md"),
            Probe("paraphrase", "头像和文字大小能调吗", "/topics/theme.md"),
            Probe("paraphrase", "晚上看不清想调暗", "/topics/theme.md"),
            Probe("paraphrase", "悬浮图标挡住屏幕了", "/topics/floating.md"),
            Probe("paraphrase", "录音过程中黑屏", "/topics/asr.md"),
            Probe("paraphrase", "下载到一半断网", "/topics/update.md"),
            Probe("paraphrase", "怎么确认安装包没被篡改", "/topics/update.md"),
            Probe("paraphrase", "发版时版本号在哪个文件", "/topics/release.md"),
            Probe("paraphrase", "统计能不能关掉", "/topics/telemetry.md"),
            Probe("paraphrase", "会不会把我的对话传上去", "/topics/telemetry.md"),
            Probe("paraphrase", "记忆放在提示词哪个位置", "/topics/prompt-cache.md"),
            Probe("paraphrase", "相同前缀为什么能省钱", "/topics/prompt-cache.md"),
            Probe("paraphrase", "项目用了哪些第三方库", "/topics/project.md"),
            Probe("paraphrase", "代码怎么注入依赖", "/topics/project.md"),
            Probe("similar", "数据库升级要写迁移吗", "/topics/db.md"),
            Probe("similar", "应用升级检查地址", "/topics/update.md"),
            Probe("similar", "备份恢复会不会覆盖现在的数据", "/topics/backup.md"),
            Probe("similar", "从备份还原失败怎么办", "/topics/restore.md"),
            Probe("similar", "深色模式对比度", "/topics/theme.md"),
            Probe("similar", "悬浮球和手势冲突", "/topics/floating.md"),
            Probe("noanswer", "怎么修改登录密码", null),
            Probe("noanswer", "支持导出 PDF 吗", null),
            Probe("noanswer", "怎么开启指纹解锁", null),
            Probe("noanswer", "能同步到微信吗", null),
        )

        val allTopics = labeledTopics + distractorTopics
    }

    private enum class Engine { New, Legacy, SimplifiedControl }

    private data class Row(
        val query: String,
        val expected: String,
        val top5: List<String>,
        val rank: Int,
    )

    private data class Group(
        val name: String,
        val engine: String,
        val corpusSize: Int,
        val rows: List<Row>,
    ) {
        val hits: Int = rows.count { it.rank in 1..TOP_K }
        val top1: Int = rows.count { it.rank == 1 }
        val empty: Int = rows.count { it.top5.isEmpty() }
        val recallAt5: Double = hits.toDouble() / rows.size
        val recallAt1: Double = top1.toDouble() / rows.size
        val mrr: Double = rows.sumOf { if (it.rank in 1..TOP_K) 1.0 / it.rank else 0.0 } / rows.size
    }

    @Test
    fun labelsCoverOneHundredQueriesAcrossTenTopics() {
        val labeled = labeledTopics.flatMap { topic -> topic.queries.map { it to topic.path } }

        assertEquals(100, labeled.size)
        assertEquals(100, labeled.map { it.first }.distinct().size)
        assertEquals(10, labeledTopics.size)
        assertEquals("40 条干扰记忆让 Recall@5 不再靠小语料蒙对", 50, allTopics.size)
    }

    @Test
    fun fourCorpusMatrixMeetsMeasuredBaselineAndWritesPerQueryReport() {
        val labeled = labeledTopics.flatMap { topic -> topic.queries.map { it to topic.path } }
        val labeledCorpus = labeledTopics.map { it.toMemoryFile() }
        val fullCorpus = allTopics.map { it.toMemoryFile() }

        val new10 = runGroup("new-10", Engine.New, labeledCorpus, labeled)
        val new50 = runGroup("new-50", Engine.New, fullCorpus, labeled)
        val legacy10 = runGroup("legacy-10", Engine.Legacy, labeledCorpus, labeled)
        val legacy50 = runGroup("legacy-50", Engine.Legacy, fullCorpus, labeled)
        // 简化对照：只保留「按命中个数判相关性」的复刻，用来展示改了什么，不代表旧引擎
        val simplified = runGroup("simplified-control-50", Engine.SimplifiedControl, fullCorpus, labeled)

        writeReport(new50, listOf(new10, new50, legacy10, legacy50, simplified))
        println(
            "RM-033 new-50 Recall@$TOP_K = ${percent(new50.recallAt5)}（${new50.hits}/100），" +
                "Recall@1 = ${percent(new50.recallAt1)}，MRR = ${"%.3f".format(Locale.ROOT, new50.mrr)}，" +
                "空结果 ${new50.empty} 条，目标 ${percent(TARGET_RECALL)}",
        )
        println(
            "RM-033 legacy-50（1156fe70 真实旧引擎）Recall@$TOP_K = ${percent(legacy50.recallAt5)}（${legacy50.hits}/100），" +
                "Recall@1 = ${percent(legacy50.recallAt1)}，MRR = ${"%.3f".format(Locale.ROOT, legacy50.mrr)}，空结果 ${legacy50.empty} 条",
        )
        println(
            "RM-033 legacy-10 = ${percent(legacy10.recallAt5)}，new-10 = ${percent(new10.recallAt5)}，" +
                "simplified-control-50 = ${percent(simplified.recallAt5)}（简化对照，非旧引擎）",
        )
        new50.rows.filter { it.rank !in 1..TOP_K }.forEach { row ->
            println("RM-033 MISS 「${row.query}」→ 期望 ${row.expected}，实得 ${row.top5}")
        }
        val gained = new50.rows.filter { row ->
            row.rank in 1..TOP_K && legacy50.rows.first { it.query == row.query }.rank !in 1..TOP_K
        }
        val lost = new50.rows.filter { row ->
            row.rank !in 1..TOP_K && legacy50.rows.first { it.query == row.query }.rank in 1..TOP_K
        }
        println("RM-033 50 份对照：新命中 ${gained.size} 条，新退化 ${lost.size} 条")
        gained.forEach { println("RM-033 GAIN 「${it.query}」rank ${it.rank}") }
        lost.forEach { println("RM-033 REGRESS 「${it.query}」实得 ${it.top5}") }

        assertTrue(
            "Recall@$TOP_K = ${percent(new50.recallAt5)}（${new50.hits}/100），低于实测基线 ${percent(MEASURED_RECALL_AT5)}。" +
                new50.rows.filter { it.rank !in 1..TOP_K }.take(10).joinToString("\n") {
                    "「${it.query}」→ 期望 ${it.expected}，实得 ${it.top5}"
                },
            new50.recallAt5 >= MEASURED_RECALL_AT5,
        )
        assertTrue("空结果不应超过实测的 ${new50.empty} 条", new50.empty <= 2)
        assertTrue("新引擎不应在同一语料上退化", lost.isEmpty())
    }

    /**
     * 未参与调参的 holdout：换一种说法、相似主题、无答案。
     * 这些题只记录、不参与同义表设计，用来暴露「85% 有多少是拟合」。
     */
    @Test
    fun holdoutProbesAreRecordedWithoutBeingUsedAsGate() {
        val corpus = allTopics.map { it.toMemoryFile() }
        val results = probes.map { probe ->
            val top5 = MemoryRecallEngine
                .rank(corpus, MemoryRecallEngine.analyze(probe.query), limit = TOP_K)
                .map { it.file.path }
            val rank = probe.expected?.let { top5.indexOf(it) + 1 } ?: 0
            Triple(probe, top5, rank)
        }
        writeProbes(results)
        results.forEach { (probe, top5, rank) ->
            val mark = when {
                probe.expected == null -> if (top5.isEmpty()) "empty" else "answered:${top5.first()}"
                rank in 1..TOP_K -> "hit@$rank"
                else -> "MISS"
            }
            println("RM-033 PROBE ${probe.kind} 「${probe.query}」$mark ${top5.take(3)}")
        }
        val paraphrase = results.filter { it.first.kind == "paraphrase" }
        val similar = results.filter { it.first.kind == "similar" }
        val paraphraseHits = paraphrase.count { it.third in 1..TOP_K }
        val similarHits = similar.count { it.third in 1..TOP_K }
        println("RM-033 holdout paraphrase $paraphraseHits/${paraphrase.size}，similar $similarHits/${similar.size}")

        val noAnswerAnswered = results.count { it.first.expected == null && it.second.isNotEmpty() }
        // #558 之后应用语料仍是 4/4（改密码、PDF、指纹解锁、同步微信），
        // 由密码/生物识别属性与点名对象补齐后应为 0；闸门只允许留 1 条，避免数字回潮。
        assertTrue(
            "应用语料无答案误召回 $noAnswerAnswered/4，不得回到 4/4",
            noAnswerAnswered <= 1,
        )

        // 闸门只压住「明显退化」，不把 holdout 当第二套训练集：
        assertTrue("同义改写 holdout 不应低于 9/16（实测 10/16）", paraphraseHits >= 9)
        assertTrue("相似主题 holdout 不应低于 5/6（实测 6/6）", similarHits >= 5)
    }

    @Test
    fun reportJsonStillParsesWhenDefaultLocaleUsesDecimalComma() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val labeled = labeledTopics.flatMap { topic -> topic.queries.map { it to topic.path } }
            val group = runGroup("new-50", Engine.New, allTopics.map { it.toMemoryFile() }, labeled)
            val localeDir = File("build/reports/memory-recall-locale")
            writeReport(group, listOf(group), localeDir)

            val text = File(localeDir, "report.json").readText()
            val root = Json.parseToJsonElement(text).jsonObject
            assertEquals(100, root["perQuery"]!!.jsonArray.size)
            assertEquals(100, root["queries"]!!.jsonPrimitive.content.toInt())
            assertFalse("小数逗号会生成非法 JSON", text.contains("0,85"))
            assertTrue(root["groups"]!!.jsonArray.isNotEmpty())
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun duplicateTitlesCollapseToTheBestScoringCopy() {
        fun notes(path: String, body: String) = MemoryFile(
            path,
            SkillFrontmatterParser.compose(mapOf("name" to "notes", "title" to "项目笔记"), body),
            1_700_000_000_000L,
        )
        val ranked = MemoryRecallEngine.rank(
            listOf(notes("/topics/a.md", "Kotlin Compose 项目，用 Gradle 构建"), notes("/topics/b.md", "Kotlin Compose 项目，用 Gradle 构建")),
            MemoryRecallEngine.analyze("Kotlin Compose 项目怎么构建"),
            limit = TOP_K,
        )
        assertEquals("同一标题只保留一份，避免把重复笔记占满前五", 1, ranked.size)
    }

    private fun runGroup(name: String, engine: Engine, files: List<MemoryFile>, labeled: List<Pair<String, String>>): Group {
        val rows = labeled.map { (query, expected) ->
            val ranked = when (engine) {
                Engine.New -> MemoryRecallEngine.rank(files, MemoryRecallEngine.analyze(query), limit = TOP_K)
                    .map { it.file.path }

                Engine.Legacy -> LegacyRecallEngine.rank(files, LegacyRecallEngine.analyze(query), TOP_K)
                    .map { it.file.path }

                Engine.SimplifiedControl -> naiveRank(files, MemoryRecallEngine.analyze(query))
            }
            val position = ranked.indexOf(expected)
            Row(query, expected, ranked, if (position >= 0) position + 1 else 0)
        }
        val engineName = when (engine) {
            Engine.New -> "current"
            Engine.Legacy -> "legacy-1156fe70"
            Engine.SimplifiedControl -> "simplified-control"
        }
        return Group(name, engineName, files.size, rows)
    }

    /**
     * 简化对照：只复刻「命中个数门槛 + 不加权 + 无兜底」的判定。
     * 真实旧引擎的成绩由 [LegacyRecallEngine] 给出，二者不要混为一谈。
     */
    private fun naiveRank(files: List<MemoryFile>, query: RecallQuery, limit: Int = TOP_K): List<String> {
        data class Scored(val path: String, val score: Int)
        val scored = files.mapNotNull { file ->
            if (file.isOutdated || file.isDeleted) return@mapNotNull null
            val heading = file.headingText
            val body = file.recallBody.lowercase(Locale.ROOT)
            var score = 0
            for (phrase in query.phrases) {
                when {
                    phrase in heading -> score += 36 + phrase.length
                    phrase in body -> score += 20 + phrase.length
                }
            }
            var headingHits = 0
            var bodyHits = 0
            for (term in query.terms) {
                if (term in heading) {
                    headingHits++
                    score += 8
                } else if (term in body) {
                    bodyHits++
                    score += 3
                }
            }
            val sparse = query.terms.size <= 6
            val threshold = if (sparse) 2 else 3
            val relevant = query.phrases.any { it in heading || it in body } ||
                file.aliases.any { it.trim().length >= 2 && it.lowercase(Locale.ROOT) in query.raw.lowercase(Locale.ROOT) } ||
                headingHits >= 1 && headingHits + bodyHits >= 2 ||
                bodyHits >= threshold
            if (!relevant || score < if (sparse) 6 else 8) return@mapNotNull null
            if (headingHits + bodyHits == 0) return@mapNotNull null
            Scored(file.path, score + file.importance * 3)
        }.sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.path })
        return scored.take(limit).map { it.path }
    }

    private fun writeReport(
        primary: Group,
        groups: List<Group>,
        dir: File = File("build/reports/memory-recall"),
    ) {
        dir.mkdirs()
        val perTopic = linkedMapOf<String, Pair<Int, Int>>()
        primary.rows.forEach { row ->
            val (hits, total) = perTopic[row.expected] ?: (0 to 0)
            perTopic[row.expected] = (hits + if (row.rank in 1..TOP_K) 1 else 0) to (total + 1)
        }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"synthetic-labeled-set\",")
            appendLine("  \"topK\": $TOP_K,")
            appendLine("  \"queries\": 100,")
            appendLine("  \"corpusSize\": ${primary.corpusSize},")
            appendLine("  \"hits\": ${primary.hits},")
            appendLine("  \"recallAt5\": ${num(primary.recallAt5)},")
            appendLine("  \"recallAt1\": ${num(primary.recallAt1)},")
            appendLine("  \"mrr\": ${num(primary.mrr)},")
            appendLine("  \"emptyResults\": ${primary.empty},")
            appendLine("  \"measuredBaseline\": ${num(MEASURED_RECALL_AT5)},")
            appendLine("  \"target\": ${num(TARGET_RECALL)},")
            appendLine("  \"targetMet\": ${primary.recallAt5 >= TARGET_RECALL},")
            appendLine("  \"note\": \"合成集，不代表真实用户分布；85% 目标达成不等于 RM-033 正式验收\",")
            appendLine("  \"naiveRankLabel\": \"simplified-control（非旧引擎）\",")
            appendLine("  \"perTopic\": {")
            append(perTopic.entries.joinToString(",\n") { (path, pair) ->
                "    \"${escape(path)}\": ${num(pair.first.toDouble() / pair.second)}"
            })
            appendLine()
            appendLine("  },")
            appendLine("  \"perQuery\": [")
            append(primary.rows.joinToString(",\n") { row ->
                "    {\"query\": \"${escape(row.query)}\", \"expected\": \"${escape(row.expected)}\", " +
                    "\"top5\": [${row.top5.joinToString(", ") { "\"${escape(it)}\"" }}], " +
                    "\"rank\": ${row.rank}, \"hit\": ${row.rank in 1..TOP_K}}"
            })
            appendLine()
            appendLine("  ],")
            appendLine("  \"misses\": [")
            append(primary.rows.filter { it.rank !in 1..TOP_K }.joinToString(",\n") { row ->
                "    {\"query\": \"${escape(row.query)}\", \"expected\": \"${escape(row.expected)}\", " +
                    "\"top5\": [${row.top5.joinToString(", ") { "\"${escape(it)}\"" }}], \"rank\": 0}"
            })
            appendLine()
            appendLine("  ],")
            appendLine("  \"groups\": [")
            append(groups.joinToString(",\n") { group ->
                "    {\"name\": \"${escape(group.name)}\", \"engine\": \"${escape(group.engine)}\", " +
                    "\"corpusSize\": ${group.corpusSize}, \"hits\": ${group.hits}, " +
                    "\"recallAt5\": ${num(group.recallAt5)}, \"recallAt1\": ${num(group.recallAt1)}, " +
                    "\"mrr\": ${num(group.mrr)}, \"emptyResults\": ${group.empty}, " +
                    "\"perQuery\": [${group.rows.joinToString(", ") { row ->
                        "{\"query\": \"${escape(row.query)}\", \"expected\": \"${escape(row.expected)}\", " +
                            "\"top5\": [${row.top5.joinToString(", ") { "\"${escape(it)}\"" }}], \"rank\": ${row.rank}}"
                    }}]}"
            })
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "report.json").writeText(json)
        File(dir, "misses.txt").writeText(
            primary.rows.filter { it.rank !in 1..TOP_K }
                .joinToString("\n") { "「${it.query}」→ 期望 ${it.expected}，实得 ${it.top5}" },
        )
        File(dir, "per-query.tsv").writeText(
            buildString {
                appendLine("query\texpected\trank\ttop5")
                primary.rows.forEach { appendLine("${it.query}\t${it.expected}\t${it.rank}\t${it.top5.joinToString(" | ")}") }
            },
        )
    }

    private fun writeProbes(results: List<Triple<Probe, List<String>, Int>>) {
        val dir = File("build/reports/memory-recall").apply { mkdirs() }
        val json = buildString {
            appendLine("{")
            appendLine("  \"kind\": \"holdout-probes\",")
            appendLine("  \"note\": \"未参与同义表调参；仅记录，不作为 85% 目标的一部分\",")
            appendLine("  \"probes\": [")
            append(results.joinToString(",\n") { (probe, top5, rank) ->
                "    {\"kind\": \"${escape(probe.kind)}\", \"query\": \"${escape(probe.query)}\", " +
                    "\"expected\": ${probe.expected?.let { "\"${escape(it)}\"" } ?: "null"}, " +
                    "\"top5\": [${top5.joinToString(", ") { "\"${escape(it)}\"" }}], \"rank\": $rank}"
            })
            appendLine()
            appendLine("  ]")
            appendLine("}")
        }
        File(dir, "probes.json").writeText(json)
    }

    private fun num(value: Double): String = String.format(Locale.ROOT, "%.4f", value)

    private fun escape(value: String): String = buildString {
        for (ch in value) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
    }

    private fun percent(value: Double) = "${(value * 1000).roundToInt() / 10.0}%"
}
