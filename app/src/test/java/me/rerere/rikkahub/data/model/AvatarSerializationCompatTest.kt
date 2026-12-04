package me.rerere.rikkahub.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RM-073：`Avatar` 的判别符是**数据兼容契约**，不是实现细节。
 *
 * `Avatar` 会随助手 / 显示设置写进 DataStore 与备份文件，反序列化靠多态判别符选分支。
 * 判别符默认是子类全限定名，R8 开 `-repackageclasses` 后全限定名会变，旧数据里的判别符
 * 就对不上，反序列化会静默丢分支（头像变默认）。所以每个子类都显式写了 `@SerialName`，
 * 取值固定成历史默认的全限定名；本用例把这个契约钉住：
 *
 *  1. 编码出来的判别符必须还是历史那个字符串，不能随包名/重命名漂移；
 *  2. 旧版本写出的 JSON（判别符是全限定名）必须仍能解出对应分支；
 *  3. 交叉读：写成新 JSON 再按旧 JSON 解，结果相同，保证升级后重启不丢头像。
 */
class AvatarSerializationCompatTest {
    private val json = JsonInstant

    private fun discriminatorOf(value: Avatar): String =
        json.encodeToString(Avatar.serializer(), value).let { Json.parseToJsonElement(it).jsonObject }
            .getValue("type")
            .jsonPrimitive
            .content

    @Test
    fun everySubtypeKeepsTheHistoricalFullyQualifiedDiscriminator() {
        assertEquals(
            "me.rerere.rikkahub.data.model.Avatar.Dummy",
            discriminatorOf(Avatar.Dummy),
        )
        assertEquals(
            "me.rerere.rikkahub.data.model.Avatar.Emoji",
            discriminatorOf(Avatar.Emoji("🐟")),
        )
        assertEquals(
            "me.rerere.rikkahub.data.model.Avatar.Image",
            discriminatorOf(Avatar.Image("upload/avatar.png")),
        )
    }

    @Test
    fun legacyJsonWrittenBeforeTheSerialNamesStillDecodes() {
        // 旧版本（无显式 @SerialName）写出的三种 JSON：判别符是子类全限定名。
        val legacy = listOf(
            """{"type":"me.rerere.rikkahub.data.model.Avatar.Dummy"}""" to Avatar.Dummy,
            """{"type":"me.rerere.rikkahub.data.model.Avatar.Emoji","content":"🐟"}""" to
                Avatar.Emoji("🐟"),
            """{"type":"me.rerere.rikkahub.data.model.Avatar.Image","url":"upload/avatar.png"}""" to
                Avatar.Image("upload/avatar.png"),
        )
        for ((payload, expected) in legacy) {
            assertEquals("旧判别符必须仍能解出分支：$payload", expected, json.decodeFromString(Avatar.serializer(), payload))
        }
    }

    @Test
    fun reEncodingProducesJsonThatOldBuildsCanStillRead() {
        // 新写出的 JSON 判别符与旧版本一致：升级后写回的设置/备份，旧版本也能读回。
        val cases = listOf(
            Avatar.Dummy to "me.rerere.rikkahub.data.model.Avatar.Dummy",
            Avatar.Emoji("🐟") to "me.rerere.rikkahub.data.model.Avatar.Emoji",
            Avatar.Image("upload/avatar.png") to "me.rerere.rikkahub.data.model.Avatar.Image",
        )
        for ((value, legacyDiscriminator) in cases) {
            val encoded = json.encodeToString(Avatar.serializer(), value)
            assertEquals("写出的判别符必须是历史全限定名：$encoded", legacyDiscriminator, discriminatorOf(value))
            assertEquals(value, json.decodeFromString(Avatar.serializer(), encoded))
        }
    }
}
