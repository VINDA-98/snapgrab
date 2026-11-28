plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "com.vinda98.ytdlp"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vinda98.ytdlp"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.3.0"

        // Chaquopy 要求显式 ABI；arm64-v8a 覆盖现代真机，x86_64 覆盖模拟器
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "x86_64"))
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // ffmpeg 可执行文件必须解压到 nativeLibraryDir 才能被 exec
    // (默认 extractNativeLibs=false 时 so 不落地,nativeLibraryDir 为空)
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Chaquopy：App 内嵌 Python 3.13 运行时，pip 安装 yt-dlp 当库用
// 注意：buildPython 要求与本机 PATH 上的 Python 大小版本一致（本机为 3.13.x）
chaquopy {
    defaultConfig {
        version = "3.13"
        pip {
            install("yt-dlp")
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.coil.compose)
}
