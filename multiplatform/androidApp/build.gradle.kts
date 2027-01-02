import java.io.File
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

val hotfixTest = providers.gradleProperty("androidHotfixTest").orNull == "true"
val hotfixCi = providers.gradleProperty("androidHotfixCi").orNull == "true"
val hotfixUpgrade = providers.gradleProperty("androidHotfixUpgrade").orNull == "true"
require(!hotfixUpgrade || hotfixCi)
require(!(hotfixCi && hotfixTest))
val hotfixSource = when {
    hotfixCi -> "hotfixCi"
    hotfixTest -> "hotfixTest"
    else -> "online"
}
val packageBuild = providers.environmentVariable("BJTU_PACKAGE_BUILD_ID").orElse("local").get()
require(packageBuild.matches(Regex("local|[0-9]+[.][0-9]+")))

android {
    namespace = "team.bjtuss.bjtuselfservice.kmp"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    sourceSets.getByName("main").kotlin.srcDir("src/$hotfixSource/kotlin")

    defaultConfig {
        applicationId = "team.bjtuss.bjtuselfservice.kmp"
        minSdk = 28
        targetSdk = 35
        versionCode = 50
        versionName = "2.0.5-Beta"
        if (hotfixTest) applicationIdSuffix = ".hftest"
        if (hotfixCi) applicationIdSuffix = ".r" + packageBuild.replace('.', '_') + ".hfseries"
        if (hotfixUpgrade) {
            versionCode = 51
            versionName = "2.0.6-ci"
        }
        val hotfixId = "bjtu_${versionCode}_" + packageBuild.replace('.', '_') + when {
            hotfixCi -> "_series"
            hotfixTest -> "_test"
            else -> ""
        }
        manifestPlaceholders["hotfixId"] = hotfixId
        buildConfigField("String", "HOTFIX_ID", "\"$hotfixId\"")
        manifestPlaceholders["appLabel"] = when {
            hotfixCi -> "交大自由行 · 连续更新 " + packageBuild.substringBefore('.').takeLast(4)
            hotfixTest -> "交大自由行 · 修复测试"
            else -> "@string/app_name"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Non-Android Gradle tasks still configure this project. Only Android builds
    // need the keystore to exist; desktop/iOS packaging must not depend on it.
    val androidBuildRequested = gradle.startParameter.taskNames.any { taskName ->
        taskName.contains(":androidApp:", ignoreCase = true) ||
            taskName.substringAfterLast(':').let { task ->
                task.startsWith("assemble", ignoreCase = true) ||
                    task.startsWith("bundle", ignoreCase = true) ||
                    task.contains("Android", ignoreCase = true)
            }
    }
    // One upload keystore for local and CI, so APKs can overlay-install.
    val uploadKeystore = File(
        providers.environmentVariable("BJTU_ANDROID_KEYSTORE")
            .orElse(
                providers.provider {
                    File(System.getProperty("user.home"), ".android/bjtu-kmp-upload.keystore")
                        .absolutePath
                },
            )
            .get(),
    )
    if (androidBuildRequested) {
        require(uploadKeystore.isFile) {
            "Missing Android upload keystore at ${uploadKeystore.absolutePath}. " +
                "Copy the shared key to that path, or set BJTU_ANDROID_KEYSTORE."
        }
    }

    // 签名口令只允许显式注入（环境变量或 ~/.gradle/gradle.properties），
    // 不内置弱口令默认值：keystore 一旦泄露，默认口令等于直接交出签名能力。
    fun requiredSigningSecret(envName: String, propertyName: String): String {
        val fromEnv = providers.environmentVariable(envName).orNull?.takeIf(String::isNotBlank)
        val fromProperty = providers.gradleProperty(propertyName).orNull?.takeIf(String::isNotBlank)
        return fromEnv ?: fromProperty ?: error(
            "Missing Android signing credential: set $envName in the environment, or " +
                "$propertyName in ~/.gradle/gradle.properties (never in the repo's gradle.properties). " +
                "CI provides these as GitHub Secrets.",
        )
    }

    signingConfigs {
        create("shared") {
            storeFile = uploadKeystore
            if (androidBuildRequested) {
                storePassword = requiredSigningSecret("BJTU_ANDROID_STORE_PASSWORD", "bjtuAndroidStorePassword")
                keyAlias = requiredSigningSecret("BJTU_ANDROID_KEY_ALIAS", "bjtuAndroidKeyAlias")
                keyPassword = requiredSigningSecret("BJTU_ANDROID_KEY_PASSWORD", "bjtuAndroidKeyPassword")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            signingConfig = signingConfigs.getByName("shared")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // Align with the original author's v1.7.0 APK: release builds default to
    // arm64 only. A verifier can opt into an emulator ABI without changing
    // the published default, for example BJTU_ANDROID_ABIS=arm64-v8a,x86_64.
    val requestedAbis = providers.environmentVariable("BJTU_ANDROID_ABIS")
        .orNull
        ?.split(',', ';', ' ')
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.distinct()
        ?.takeIf { it.isNotEmpty() }
        ?: listOf("arm64-v8a")
    splits {
        abi {
            isEnable = true
            reset()
            include(*requestedAbis.toTypedArray())
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(kotlin("test-junit"))
    implementation("com.tencent.tinker:tinker-android-lib:1.9.15.5")
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    // 桌面小组件读 shared 的时间模型；与 shared 同一版本，不是新依赖。
    implementation(libs.kotlinx.datetime)
    // 任务持久目录使用 shared 同版本的 Path 类型。
    implementation(libs.kotlinx.io.core)
    debugImplementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
}
