import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// COUI 2.1.0 的 AAR 元数据要求：minCompileSdk=37（全部 6 个产物），
// coui-blur-android 的 minSdk=33（其余产物 minSdk=23）。原版的
// compileSdk=36 / minSdk=26 装 COUI 会在 AGP 元数据检查时失败，
// 所以这里上调到 37 / 33；phase9 APK 本身的 minSdk 也已经是 33。
// 见 PORTING_NOTES.md「COUI 版本」一节。
android {
    namespace = "com.hongguo.android"
    compileSdk {
        version = release(37) { minorApiLevel = 0 }
    }
    defaultConfig {
        applicationId = "com.hongguo.android"
        minSdk = 33
        targetSdk = 36
        // 上游同步至 da69d7b（v0.9.3-beta.4 + #94）后的 COUI 版本；versionCode 必须高于上一版才能覆盖安装（sync1 = 62，COUI 第二十二轮 sync2 = 63，第二十三轮 sync3 = 64，第二十四轮 sync4 = 65，第二十五轮 sync5 = 66，第二十六轮 sync6 = 67，第二十七轮 sync7 = 68，第二十八轮 sync8 = 69，第二十九轮 sync9 = 70，第三十轮 sync10 = 71，第三十一轮 sync11 = 72，第三十二轮 sync12 = 73，第三十三轮 sync13 = 74，第三十四轮 sync14 = 75，第三十五轮 sync15 = 76，第三十六轮 sync16 = 77，第三十七轮 sync17 = 78，改名叠幕 rebrand1 = 79，rebrand2 = 80，rebrand2-d7 = 81，d8 = 83，d9 = 84，d10 = 85，d11 = 86，d12 = 87，d13 = 88，d14 = 89，d15 = 90，d16 = 91，d17 = 92，d18 = 93，d19 = 94，d20 = 95，d21 = 96，d22 = 97；97/98/99 已被测试版占用，叠幕正式版从 100 起）。
        versionCode = providers.gradleProperty("appVersionCode").orElse("97").get().toInt()
        versionName = providers.gradleProperty("appVersionName").orElse("0.9.3-beta.4-COUI").get()
        buildConfigField("String", "UPDATE_REPOSITORY", "\"yuansora/diemu-android\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"https://github.com/yuansora/diemu-android/releases/latest/download/update.json\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // beta 10（用户 20:51 / 20:52 同意）：Sentry 崩溃 / ANR / 解析失败上报。DSN 只放本机 local.properties（已被 git 忽略），
        // 不进源码；没填就是空串，App 里整个不初始化。
        val sentryDsn = rootProject.file("local.properties").takeIf { it.exists() }?.readLines()
            ?.firstOrNull { it.trim().startsWith("SENTRY_DSN=") }?.substringAfter("=")?.trim().orEmpty()
        buildConfigField("String", "SENTRY_DSN", "\"" + sentryDsn.replace("\"", "") + "\"")
        // 下一包：TMDB / Supabase 的密钥同样只从本机 local.properties 注入 BuildConfig（不进 git）；
        // 没有配置时为空串，App 里对应功能优雅隐藏 / 提示，不崩溃。
        fun localProperty(name: String): String = rootProject.file("local.properties").takeIf { it.exists() }?.readLines()
            ?.firstOrNull { it.trim().startsWith("$name=") }?.substringAfter("=")?.trim().orEmpty()
        fun buildConfigString(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        buildConfigField("String", "TMDB_ACCESS_TOKEN", buildConfigString(localProperty("TMDB_ACCESS_TOKEN")))
        buildConfigField("String", "SUPABASE_URL", buildConfigString(localProperty("SUPABASE_URL")))
        buildConfigField("String", "SUPABASE_ANON_KEY", buildConfigString(localProperty("SUPABASE_ANON_KEY")))
    }
    // 改名「叠幕」：同一份源码出两个 App。
    // hongguo = 红果桥接版（原包名，覆盖安装保留数据，多一个只给同签名叠幕读的记录导出 provider）；
    // diemu   = 叠幕（新包名 com.diemu.android，首次启动从同签名的红果导入记录）。
    // 代码 namespace 仍是 com.hongguo.android，只改 applicationId。
    flavorDimensions += "brand"
    productFlavors {
        create("hongguo") {
            dimension = "brand"
            applicationId = "com.hongguo.android"
            buildConfigField("String", "APP_DISPLAY_NAME", "\"红果独立版\"")
            buildConfigField("String[]", "LEGACY_PACKAGES", "{}")
            manifestPlaceholders["libraryExportEnabled"] = "true"
            buildConfigField("boolean", "LAUNCH_SPLASH", "false")
            buildConfigField("boolean", "TV_UI", "true")
            buildConfigField("boolean", "DIEMU_BRAND", "false")
            versionNameSuffix = "-d14"
        }
        create("diemu") {
            dimension = "brand"
            applicationId = "com.diemu.android"
            buildConfigField("String", "APP_DISPLAY_NAME", "\"叠幕\"")
            buildConfigField("String[]", "LEGACY_PACKAGES", "{\"com.hongguo.android\"}")
            manifestPlaceholders["libraryExportEnabled"] = "false"
            buildConfigField("boolean", "LAUNCH_SPLASH", "true")
            // d11「把TV模式删了」：叠幕只有手机界面（不跳 TvActivity、设置里没有「界面模式」），也不拿红果的 release 做更新比较。
            buildConfigField("boolean", "TV_UI", "false")
            // d12：叠幕品牌（我的/关于/空状态等不再出现红果 logo 与「红果账号」文案）。
            buildConfigField("boolean", "DIEMU_BRAND", "true")
            // d13（用户 15:03「改版本号为0.01 …版本号后加上 beta N 的后缀」）：叠幕自己的版本号。
            // 用户 2027-01-01 规则：推送到 GitHub 就是正式版，去掉 beta；小改动 +0.0.1（如 0.0.11、0.0.12），大改动 +0.1。
            // versionCode 不能降，否则无法覆盖安装；97/98/99 已被测试版占用，叠幕正式版从 100 起。
            versionCode = providers.gradleProperty("diemuVersionCode").orElse("100").get().toInt()
            versionName = providers.gradleProperty("diemuVersionName").orElse("0.0.12").get()
        }
    }
    // 正式签名：keystore 文件只由环境变量 HONGGUO_KEYSTORE_FILE 指定（GitHub Actions 从唯一的 secret
    // HONGGUO_KEYSTORE_BASE64 解码到临时目录，见 .github/workflows/release.yml），keystore 本身不进仓库。
    // 钥匙库 / 钥匙密码按维护者的选择设为固定公开值，不是机密；保护靠的是 keystore 文件不公开。
    // 没设这个变量时 release 回落到本机 debug 签名，PR、fork 和本地构建也能编过——但这种包不能发布
    // （工作流会校验证书指纹）。
    val releaseKeystoreFile = providers.environmentVariable("HONGGUO_KEYSTORE_FILE").orNull
    val hasReleaseSigning = !releaseKeystoreFile.isNullOrEmpty()
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystoreFile!!)
                storePassword = "hongguo-release"
                keyAlias = "hongguo"
                keyPassword = "hongguo-release"
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName(if (hasReleaseSigning) "release" else "debug")
        }
        debug {
            applicationIdSuffix = ".uipreview"
            // d13：叠幕不再显示 d 轮次；红果 bridge 包仍靠 hongguo flavor 的后缀区分。
        }
        // 仅本地预览：与 release 同样的编译优化（不可调试、ART 正常 JIT/AOT、无 Live Literals），
        // 用本机 debug 证书签名、.uipreview 包名，便于与正式版共存地测真实流畅度。随 release 一起开 R8（上游配置）。
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".uipreview"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    // sync17-d7：插件源。电视直播多为 HLS（m3u8），Media3 的 HLS 模块；动漫规则的 XPath 用 jsoup（HTML → W3C DOM）
    // + 平台自带的 javax.xml.xpath（XPath 1.0）。
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    // 播放器 Phase 2：动漫超清锐化（Media3 SeparableConvolution 轻量锐化 shader，默认关，开关打开才创建 GL 后期）。
    implementation("androidx.media3:media3-effect:1.8.0")
    implementation("org.jsoup:jsoup:1.18.3")
    // beta 10：Sentry（只用 sentry-android-core：Java/Kotlin 崩溃、ANR、自定义事件、性能 span；不带 NDK 原生库，包体只加几百 KB）。
    implementation("io.sentry:sentry-android-core:8.69.1")
    // d21：推荐外文标题的本机翻译（可选，默认关；模型首次使用时从 Google 下载）。
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // d17：TVBox jar 爬虫插件普遍直接用宿主的 Gson。
    implementation("com.google.code.gson:gson:2.11.0") {
        exclude(group = "com.google.errorprone", module = "error_prone_annotations") // 只是注解，运行期不需要
    }
    // 上游 v0.9.x 已不再使用 BouncyCastle（bcprov），随上游移除。
    // COUI 的控件、材质和导航同步升级，避免不同模块混用版本。
    val couiVersion = "2.3.0"
    implementation("io.github.suqi8.coui.kmp:coui-ui-android:$couiVersion")
    implementation("io.github.suqi8.coui.kmp:coui-preference-android:$couiVersion")
    implementation("io.github.suqi8.coui.kmp:coui-icons-android:$couiVersion")
    implementation("io.github.suqi8.coui.kmp:coui-blur-android:$couiVersion")
    implementation("io.github.suqi8.coui.kmp:coui-squircle-android:$couiVersion")
    // COUI 第二十四轮：页面栈改用 COUI 官方示例 app 同款的 coui-navigation3-ui NavDisplay
    // （example/shared/build.gradle.kts:71–74，版本同 gradle/libs.versions.toml:10–11）。
    implementation("io.github.suqi8.coui.kmp:coui-navigation3-ui-android:$couiVersion")
    // sync10：预测性返回用 COUI 自带的 PredictiveBackHandler（coui-nav gesture/PredictiveBackHandler.kt），
    // 供 NavDisplay 管不到的更新卡全屏收起、继续追剧播放器容器变换使用。
    implementation("io.github.suqi8.coui.kmp:coui-nav-android:$couiVersion")
    implementation("androidx.navigation3:navigation3-runtime-android:1.1.4")
    implementation("androidx.navigationevent:navigationevent-compose-android:1.1.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    // d21：卡片视图截图对照（Robolectric 原生图形渲染 Compose，和卡皮巴拉参考帧并排自查）。
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.08.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}
