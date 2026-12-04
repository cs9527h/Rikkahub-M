package me.rerere.rikkahub.di

import me.rerere.feedback.AdminTelemetryClient
import me.rerere.feedback.FeedbackClient
import me.rerere.rikkahub.BuildConfig
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.utils.DeveloperOptions
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * 帮助与反馈的依赖。
 *
 * 反馈客户端与统计/诊断管理客户端共用一颗 OkHttp 实例的配置约定，但各自独立构造：
 * 反馈请求最多 30 秒读超时（上传大图要 90 秒写），管理请求走同一套 HTTPS 与令牌。
 */
val feedbackModule = module {
    single {
        FeedbackClient(
            serverBase = FeedbackRepository.SERVER_BASE,
            credential = { get<FeedbackRepository>().credential() },
        ).apply {
            adminTokenProvider = { DeveloperOptions.adminToken(androidContext()) }
        }
    }

    single {
        FeedbackRepository(
            context = androidContext(),
            client = get(),
            appVersion = BuildConfig.VERSION_NAME,
        )
    }

    single {
        AdminTelemetryClient(
            serverBase = TELEMETRY_BASE,
            token = { DeveloperOptions.adminToken(androidContext()) },
        )
    }
}

/** #638 统计服务与反馈服务同主机、不同前缀。 */
const val TELEMETRY_BASE = "https://8.133.167.195/telemetry"
