package me.rerere.ai.provider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RM-030 / #320：只有真正能发原生 PDF 文档块的 Provider 才保留附件。
 *
 * 能力位判错会直接造成双路注入：输入转换器抽了文本、Provider 又发一份 base64，
 * 或者转换器没抽、Chat Completions 只能回一句「看不到文档」。
 */
class ProviderDocumentCapabilityTest {

    @Test
    fun `Claude 与 Gemini 原生支持 PDF`() {
        assertTrue(ProviderSetting.Claude().supportsNativePdfDocument)
        assertTrue(ProviderSetting.Google().supportsNativePdfDocument)
    }

    @Test
    fun `Chat Completions 不支持 PDF 文档块`() {
        assertFalse(
            ProviderSetting.OpenAI(
                useResponseApi = false,
                baseUrl = "https://api.openai.com/v1",
            ).supportsNativePdfDocument
        )
    }

    @Test
    fun `OpenAI Responses 支持 input_file`() {
        assertTrue(
            ProviderSetting.OpenAI(
                useResponseApi = true,
                baseUrl = "https://api.openai.com/v1",
            ).supportsNativePdfDocument
        )
    }

    @Test
    fun `Grok 与 ChatGPT 账号不走原生文档块`() {
        assertFalse(ProviderSetting.Grok().supportsNativePdfDocument)
        assertFalse(ProviderSetting.ChatGPT().supportsNativePdfDocument)
    }
}
