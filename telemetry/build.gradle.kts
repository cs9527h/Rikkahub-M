plugins {
    id("rikkahub.android.library")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "me.rerere.telemetry"

    defaultConfig {
        // java.util.Base64 与 java.time 都是 API 26 起可用，不引入额外兼容层
        minSdk = 26
    }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}
