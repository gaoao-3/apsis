import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val releaseKeystoreProps =
    Properties().apply {
        val candidates =
            listOf(
                rootProject.file("keystore.properties"),
                file("${System.getProperty("user.home")}/.apsis/keystore.properties"),
                file("${System.getProperty("user.home")}/.keycode/keystore.properties"),
            )
        candidates.firstOrNull { it.isFile }?.inputStream()?.use { load(it) }
    }
val releaseStorePath = System.getenv("APSIS_KEYSTORE_PATH") ?: System.getenv("KEYCODE_KEYSTORE_PATH") ?: releaseKeystoreProps.getProperty("storeFile")
val releaseStorePassword = System.getenv("APSIS_KEYSTORE_PASSWORD") ?: System.getenv("KEYCODE_KEYSTORE_PASSWORD") ?: releaseKeystoreProps.getProperty("storePassword")
val releaseKeyAlias = System.getenv("APSIS_KEY_ALIAS") ?: System.getenv("KEYCODE_KEY_ALIAS") ?: releaseKeystoreProps.getProperty("keyAlias")
val releaseKeyPassword = System.getenv("APSIS_KEY_PASSWORD") ?: System.getenv("KEYCODE_KEY_PASSWORD") ?: releaseKeystoreProps.getProperty("keyPassword")
val hasReleaseSigning =
    !releaseStorePath.isNullOrBlank() &&
        file(releaseStorePath).isFile &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "dev.keycode.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.apsis.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 127
        versionName = "0.10.2"
        buildConfigField("Boolean", "HAS_GOOGLE_SERVICES", file("google-services.json").isFile.toString())
        vectorDrawables { useSupportLibrary = true }
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig =
                if (hasReleaseSigning) {
                    signingConfigs.getByName("release")
                } else {
                    signingConfigs.getByName("debug")
                }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // 内置 Tailscale 的 libgojni.so 未压缩有 30MB；压缩打包后 APK 体积减半以上，
        // 代价是首次安装时解压一次（个人项目，值得）。
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // 内置 Tailscale（tsnet）：由 tsnetbridge/ 目录用 gomobile bind 生成，不入库。
    implementation(files("libs/tsnetbridge.aar"))
    // 端侧离线语音识别引擎（sherpa-onnx v2.0.3，静态链接 ONNX Runtime，仅打包 arm64-v8a，不入库）。
    implementation(files("libs/sherpa-onnx.aar"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.zxing.android.embedded)
    implementation(libs.backdrop)
    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.gfm.strikethrough)
    implementation(libs.commonmark.ext.task.list.items)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidsvg)
    implementation(libs.firebase.messaging)
}

// 若本地或 CI 已放入 google-services.json，自动启用 Firebase 插件；公开仓库缺省时仍可正常编译。
// debug 变体带 .debug 后缀，若 google-services.json 未登记 debug 包名则仅对 release 启用，避免单测/调试构建失败。
val googleServicesFile = file("google-services.json")
if (googleServicesFile.isFile) {
    apply(plugin = "com.google.gms.google-services")
    val hasDebugClient = googleServicesFile.readText().contains("\"dev.apsis.app.debug\"")
    if (!hasDebugClient) {
        tasks.configureEach {
            if (name == "processDebugGoogleServices") {
                enabled = false
            }
        }
    }
}
