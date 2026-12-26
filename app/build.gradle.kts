import com.android.build.api.dsl.Packaging
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.baselineprofile)
}

// trigger 4.0.0 release gate rerun after adding real OCR fixture staging
android {
    namespace = "me.rerere.rikkahub"
    testOptions {
        // 下载路径会在成功/失败分支里调用 android.util.Log；JVM 单测默认让这些静态方法抛
        // "not mocked"，把真实的失败语义掩盖成 RuntimeException。返回默认值后，日志是空操作，
        // 被测算例断言的仍是 S3Client 自己的 Result。
        unitTests.isReturnDefaultValues = true
    }
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.rikkahub.mate"
        minSdk = 26
        targetSdk = 37
        versionCode = 121
        versionName = "4.1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            // 1) 开发者本机 local.properties；2) CI 注入的环境变量。两种都不入库。
            val localProperties = Properties()
            val localPropertiesFile = rootProject.file("local.properties")
            if (localPropertiesFile.exists()) {
                localProperties.load(FileInputStream(localPropertiesFile))
            }
            val storePath = localProperties.getProperty("storeFile") ?: System.getenv("MATE_KEYSTORE_PATH")
            val storePasswordValue =
                localProperties.getProperty("storePassword") ?: System.getenv("MATE_KEYSTORE_PASSWORD")
            val keyAliasValue = localProperties.getProperty("keyAlias") ?: System.getenv("MATE_KEY_ALIAS")
            val keyPasswordValue = localProperties.getProperty("keyPassword") ?: System.getenv("MATE_KEY_PASSWORD")
            if (storePath != null && storePasswordValue != null &&
                keyAliasValue != null && keyPasswordValue != null
            ) {
                storeFile = file(storePath)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            optimization {
                enable = true
            }
            // RM3-114 后续：资源缩减。此前一直没开，理由是怕 R8 静态引用分析误删动态取用的资源；
            // 复核结论是全仓没有按名字取资源的代码（唯一的 getIdentifier 取的是 android 系统 dimen），
            // 因此可以开。效果与风险都靠 CI 量：apk-size 流水线给体积数字，
            // release 的 upgrade 作业装包跑一遍冒烟，任何资源缺失都会在那一层炸出来。
            isShrinkResources = true
            // RM-073：R8 额外规则。默认只有 proguard-android-optimize.txt，
            // 规则文件里只放"不会改变功能"的优化开关（见文件头的说明）。
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            buildConfigField("String", "VERSION_NAME", "\"${android.defaultConfig.versionName}\"")
            buildConfigField("String", "VERSION_CODE", "\"${android.defaultConfig.versionCode}\"")
            // #817：统计上报只允许 release 构建。debug（含仪器测试、开发机）一律不发；
            // release 里未正式发布的候选版本由服务端 released_versions 登记表二次丢弃。
            buildConfigField("boolean", "TELEMETRY_ALLOWED", "true")
        }
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("boolean", "TELEMETRY_ALLOWED", "false")
            buildConfigField("String", "VERSION_NAME", "\"${android.defaultConfig.versionName}\"")
            buildConfigField("String", "VERSION_CODE", "\"${android.defaultConfig.versionCode}\"")
        }
    }
    // 按分发渠道区分：github 是 GitHub Release / 每日构建的 APK，play 是上架 Google Play 的 AAB
    // 两个渠道共用同一个 applicationId，Play 版不能自更新，相关入口通过 BuildConfig.IS_PLAY_STORE 关闭
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("boolean", "IS_PLAY_STORE", "false")
        }
        create("play") {
            dimension = "distribution"
            buildConfigField("boolean", "IS_PLAY_STORE", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("androidTest").assets.srcDirs("$projectDir/schemas")
    }
    lint {
        // 只查本模块，不递归检查依赖：CI 上少跑一大批第三方库的分析，本机也更容易跑完
        checkDependencies = false
        abortOnError = true
        warningsAsErrors = false
        // 版本更新类检查在 CI 上没有意义，且会随依赖发布不停变动
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
    androidResources {
        generateLocaleConfig = true
        // 只保留 app 自己翻译过的语言，依赖库（AndroidX、GMS 等）带的其他语言资源不打包
        // 库的简体中文放在 values-zh-rCN，只写 zh 会被滤掉，TalkBack 就会读出英文的 Close sheet、Not selected 等
        localeFilters += listOf("en", "ar", "de", "ja", "ko", "ko-rKR", "ru", "th", "zh", "zh-rCN", "zh-rTW")
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            // BouncyCastle 的 Picnic 后量子签名查找表（约 1.2MB），JSch 用不到
            excludes += "org/bouncycastle/pqc/crypto/picnic/**"
            // RM-073：以下条目只服务于 JVM 打包/开发工具，Android 运行时不会读：
            // jar 类索引、AGP 版本控制信息、GraalVM native-image 配置、
            // AndroidX 库用来标记 AAR 版本的 *.version 文件。第三方 LICENSE/NOTICE 一律保留。
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/version-control-info.textproto"
            excludes += "META-INF/com/android/build/gradle/app-metadata.properties"
            excludes += "META-INF/native-image/**"
            excludes += "META-INF/*.version"
        }
    }
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions.optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
        compilerOptions.optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        compilerOptions.optIn.add("androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi")
        compilerOptions.optIn.add("androidx.compose.animation.ExperimentalAnimationApi")
        compilerOptions.optIn.add("androidx.compose.animation.ExperimentalSharedTransitionApi")
        compilerOptions.optIn.add("androidx.compose.foundation.ExperimentalFoundationApi")
        compilerOptions.optIn.add("androidx.compose.foundation.layout.ExperimentalLayoutApi")
        compilerOptions.optIn.add("kotlin.uuid.ExperimentalUuidApi")
        compilerOptions.optIn.add("kotlin.time.ExperimentalTime")
        compilerOptions.optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
        compilerOptions.optIn.add("androidx.navigation3.runtime.ExperimentalNavigation3Api")
    }
}

// 两个渠道的启动路径一样，profile 合并到 src/main 共用，不按变体各存一份
baselineProfile {
    mergeIntoMain = true
}

// baselineprofile 插件按 release 复制出 nonMinifiedRelease 时只关掉 isMinifyEnabled，关不掉 optimization，
// 不手动关的话生成用的包会被 R8 内联、合并类，profile 里记下的是优化后的类和方法
androidComponents {
    finalizeDsl { extension ->
        extension.buildTypes.findByName("nonMinifiedRelease")?.optimization?.enable = false
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(
        project.layout.projectDirectory.file("compose_compiler_config.conf")
    )
}

tasks.register("buildAll") {
    dependsOn("assembleGithubRelease", "bundlePlayRelease")
    description = "Build GitHub APK and Play AAB"
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// kotlin-reflect 只由 ktor-server-core 传递引入，用到它的只有按配置加载模块、开发模式热重载等用不到的路径。
// 它在 classpath 上时 stdlib 的 Reflection 会 Class.forName 加载 ReflectionFactoryImpl，R8 因此保留整个实现（约 0.7MB dex）
configurations.matching { it.name.endsWith("RuntimeClasspath") }.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect")
}

// Keep connected-test failures and executed case counts visible even when CI cannot upload reports.
apply(from = rootProject.file("scripts/connected-test-evidence.gradle.kts"))

// App verification must also exercise the real provider/stream/quota contracts.
// Keep this dependency in the build graph so local and CI invocations behave identically.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    dependsOn(":ai:testDebugUnitTest")
    testLogging { events("passed", "failed", "skipped") }
}

// Local JVM tests need the desktop native library instead of the Android AAR.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("io.github.dokar3:quickjs-kt-android"))
            .using(module("io.github.dokar3:quickjs-kt-jvm:${libs.versions.quickjs.get()}"))
    }
}

dependencies {
    // 只抬传递依赖的版本，不新增直接依赖：guava 由 media3-common 引入
    constraints {
        implementation(libs.guava)
    }
    implementation(libs.quickjs)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.termux.terminal.view) {
        // terminal-emulator 由仓库内的 :terminal 模块提供, 不再引入上游 aar
        exclude(group = "com.termux.termux-app", module = "terminal-emulator")
    }

    // Compose
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material3.adaptive)
    implementation(libs.androidx.material3.adaptive.layout)

    // Navigation 3
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.material3.adaptive.navigation3)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // EXIF orientation for picked images
    implementation(libs.androidx.exifinterface)

    // Haze (background blur and glass)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.material3)
    implementation(libs.haze.glass)
    implementation(libs.haze.glass.material3)

    // koin
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.compose)
    implementation(libs.koin.androidx.workmanager)

    // okhttp
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)

    // ktor client
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)

    // pebble (template engine)
    implementation(libs.pebble)

    // java-diff-utils (unified diff)
    implementation(libs.diffutils)

    // coil
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.okhttp)
    implementation(libs.coil.svg)
    implementation(libs.coil.cache.control)

    // serialization
    implementation(libs.kotlinx.serialization.json)

    // YAML front matter
    implementation(libs.snakeyaml)

    // zxing + CameraX (qrcode scanner)
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    baselineProfile(project(":app:baselineprofile"))
    ksp(libs.androidx.room.compiler)

    // Paging3
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    // media3 (video playback)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    // Apache Commons Text
    implementation(libs.commons.text)

    // Reorderable (https://github.com/Calvin-LL/Reorderable/)
    implementation(libs.reorderable)

    // icons
    // hugeicons-compose 的 POM 里挂着 appcompat 与 material 1.13（它只是个 Compose 图标库，
    // 运行时用不到这两套 View 体系）。material 在本仓库只有这一个父依赖，排除后
    // 少 1355 个类以及整套 Material 主题/颜色/尺寸资源；appcompat 若还有别的模块需要，
    // 仍会从那条路径进来，不会真的缺类。
    implementation(libs.huge.icons) {
        exclude(group = "com.google.android.material")
        exclude(group = "androidx.appcompat")
    }

    // image viewer
    implementation(libs.image.viewer)

    // JLatexMath
    // https://github.com/re-ovo/bettertext
    implementation(platform(libs.bettertext.bom))
    implementation(libs.bettertext.text)
    implementation(libs.bettertext.markdown)
    implementation(libs.bettertext.latex)
    implementation(libs.bettertext.highlight)

    // mcp
    implementation(libs.modelcontextprotocol.kotlin.sdk)

    // jmDNS (mDNS/Bonjour for .local hostname)
    // RM3-075：WebView 多 Profile（ProfileStore/Profile），浏览器标签页级会话隔离
    implementation(libs.androidx.webkit)
    implementation(libs.jmdns)

    // SLF4J Android binding — routes Ktor/SLF4J logs to logcat
    implementation(libs.slf4j.api)
    implementation(libs.slf4j.android)

    // sqlite-android (requery SQLite for Android)
    implementation(libs.sqlite.android)

    // modules
    implementation(project(":ai"))
    implementation(project(":web"))
    implementation(project(":document"))
    implementation(project(":search"))
    implementation(project(":speech"))
    implementation(project(":mediagen"))
    implementation(project(":common"))
    implementation(project(":material3"))
    implementation(project(":ui"))
    implementation(project(":workspace"))
    implementation(project(":terminal"))
    implementation(project(":oauth"))
    implementation(project(":telemetry"))
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))

    // Leak Canary：仅 debug 构建启用，用于 RM-006/RM-064 的页面反复进出泄漏排查，不进入 Release。
    debugImplementation(libs.leakcanary.android)

    // tests
    testImplementation(libs.junit)
    // JVM 单元测试也需要 XmlPullParserFactory 实现（DocxParser 成功/取消路径）
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    // Real JSON parser for Mate protocol tests; Android SDK JSON is only a stub on the JVM.
    testImplementation("org.json:json:20240303")
    testImplementation(libs.kotlinx.coroutines.test)
    // RM-067：Web 服务的请求目标闸与安全头要能在 JVM 上真起一个 Ktor 应用来断言，
    // 否则「穿越请求被 SPA 回退成 200」这类问题只能靠人读代码。
    testImplementation(libs.ktor.server.test.host)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.work.testing)
    // 仪器化用例要直接对着本地 HTTP 服务验证下载线程，显式声明避免依赖被测变体传递
    androidTestImplementation(libs.okhttp)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
