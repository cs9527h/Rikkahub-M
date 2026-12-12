package me.rerere.mediagen.provider

import me.rerere.mediagen.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归上游 b46848bed：百炼默认模型里加入 happywan 视频模型，用户不必手填模型 id。
 */
class AliyunDefaultModelsTest {

    @Test
    fun `aliyun ships happywan video model by default`() {
        val aliyun = MediaGenerationProviderSetting.Aliyun()
        val happywan = aliyun.models.singleOrNull { it.modelId == "happywan" }
        assertTrue("默认模型里应包含 happywan", happywan != null)
        assertEquals(MediaKind.VIDEO, happywan?.kind)
    }

    @Test
    fun `existing aliyun defaults are preserved`() {
        val models = MediaGenerationProviderSetting.Aliyun().models.associateBy { it.modelId }
        assertEquals(MediaKind.IMAGE, models["qwen-image-3.0"]?.kind)
        assertEquals(MediaKind.VIDEO, models["wan3.0-video"]?.kind)
    }
}
