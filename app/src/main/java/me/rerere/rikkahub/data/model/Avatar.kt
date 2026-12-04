package me.rerere.rikkahub.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 会话 / 助手 / 显示设置里持久化的头像。
 *
 * 三个子类都显式写了 [SerialName]，取值就是**历史默认判别符**（子类的全限定名）。
 * 判别符默认由 kotlinx.serialization 用类的全限定名生成，R8 开
 * `-repackageclasses` 后全限定名会变，旧数据库 / 备份 JSON 里的判别符就对不上，
 * 反序列化会静默丢分支。显式写死等于把线上契约钉在源码里：
 * 见 `AvatarSerializationCompatTest` 与 `app/proguard-rules.pro` 的 RM-073 说明。
 */
@Serializable
sealed class Avatar {
    @Serializable
    @SerialName("me.rerere.rikkahub.data.model.Avatar.Dummy")
    data object Dummy : Avatar()

    @Serializable
    @SerialName("me.rerere.rikkahub.data.model.Avatar.Emoji")
    data class Emoji(val content: String) : Avatar()

    @Serializable
    @SerialName("me.rerere.rikkahub.data.model.Avatar.Image")
    data class Image(val url: String) : Avatar()
}
