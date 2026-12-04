# RM-073：只给 release 用的 R8 规则。
#
# 默认规则（proguard-android-optimize.txt）不允许 R8 改动成员的可见性，于是很多
# 跨类的内联、类合并、静态化都做不了。-allowaccessmodification 放开这一限制，
# 只影响 minify 后的 release dex，不改任何行为契约：类名、方法签名对外可见的部分
# 仍由 keep 规则与 AGP 生成规则决定。
-allowaccessmodification

# 明确不加 -repackageclasses（2026-12-04 RM-073 复核）：
#
# 旧理由已排除：document 模块的 PDF CID 映射 / glyphlist 资源走的是绝对
# classpath 路径（RESOURCE_DIR = "/me/rerere/document/pdf"，见 PdfObjects.kt），
# 类被挪到别的包后绝对路径仍能取到，资源加载并不受 repackageclasses 影响。
#
# 真正的阻塞点是持久化序列化：若干 @Serializable sealed 子类没有显式
# @SerialName，kotlinx.serialization 的多态判别符默认取类的全限定名；
# repackageclasses 会把类统一挪到单一包名，旧数据库 / 备份 JSON 里记录的判别符
# 就对不上，反序列化会静默丢分支（数据兼容约束不允许冒这个险）。已知缺
# @SerialName 的持久化密封类：app/src/main/java/me/rerere/rikkahub/data/model/Avatar.kt。
# 若以后要开：先给所有落库 / 进备份的密封子类补 @SerialName，再在 CI 同口径
# Release 上实测 dex 体积与回归；该开关的体积收益通常只有几十 KB。
