# RM-073：只给 release 用的 R8 规则。
#
# 默认规则（proguard-android-optimize.txt）不允许 R8 改动成员的可见性，于是很多
# 跨类的内联、类合并、静态化都做不了。-allowaccessmodification 放开这一限制，
# 只影响 minify 后的 release dex，不改任何行为契约：类名、方法签名对外可见的部分
# 仍由 keep 规则与 AGP 生成规则决定。
-allowaccessmodification

# -repackageclasses（2026-12-04 RM-073）：把所有类搬进单字母包 `o`，dex 里的全限定名字符串
# 变短，同时让包内可见性合并更容易生效。
#
# 之前不敢开的唯一原因是**持久化序列化的多态判别符**：若干 @Serializable 密封子类没有显式
# @SerialName，kotlinx.serialization 默认拿子类全限定名当判别符，repackage 之后旧数据库 /
# 备份 JSON 里的判别符就对不上，反序列化会静默丢分支。
#
# 2026-12-04 全仓核对后该阻塞点已清除：
#   * 唯一缺 @SerialName 的落库层级是 `data/model/Avatar.kt`，已补成历史全限定名，
#     由 `AvatarSerializationCompatTest` 钉住（编码出的判别符、旧 JSON 解码、写回再读）；
#   * 其余落库 / 进备份的多态层级（UIMessagePart、ProviderSetting、SearchServiceOptions、
#     TTSProviderSetting、ASRProviderSetting、MediaGeneration*、McpServerConfig、
#     LocalToolOption、BuiltInTools、InputSchema、PromptInjection、ToolApprovalState、
#     UIMessageAnnotation、StreamChunk）原本就逐个写了 @SerialName；
#   * `scripts/check_polymorphic_serial_names.py`（含 `scripts/test_polymorphic_serial_names.py`）
#     会在有人新增多态子类却忘写 @SerialName 时直接失败，避免这条红线再次被踩到。
#
# document 模块的 PDF CID 映射 / glyphlist 走绝对 classpath 路径（PdfObjects.kt 的
# RESOURCE_DIR），类被挪包后路径仍能取到资源，不受 repackage 影响。
# （A/B 测量分支：本行故意注释掉，用于同口径对比 -repackageclasses 的真实收益）
# -repackageclasses 'o'
