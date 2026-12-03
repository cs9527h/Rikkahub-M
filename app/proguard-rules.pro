# RM-073：只给 release 用的 R8 规则。
#
# 默认规则（proguard-android-optimize.txt）不允许 R8 改动成员的可见性，于是很多
# 跨类的内联、类合并、静态化都做不了。-allowaccessmodification 放开这一限制，
# 只影响 minify 后的 release dex，不改任何行为契约：类名、方法签名对外可见的部分
# 仍由 keep 规则与 AGP 生成规则决定。
-allowaccessmodification

# 明确不加 -repackageclasses：
# document 模块用 `CidToUnicode::class.java.getResourceAsStream("<包相对路径>/cid-*.bin")`
# 读 PDF CID 映射与 glyphlist.txt，类的包路径一挪，这些资源就取不到，PDF 文本提取会
# 静默失效。宁可少省几十 KB。
