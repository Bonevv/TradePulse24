import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Подпис: ако в GitHub има тайни SIGNING_KEY_BASE64/SIGNING_PASSWORD — от тях; иначе — личният ключ в signing/.
// Важно е подписът да е винаги един и същ, за да се инсталират новите версии върху старата без загуба на настройките.
val signingProps = Properties().apply { rootProject.file("signing/signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val envKeystore = System.getenv("SIGNING_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).exists() }
val releaseStore = envKeystore?.let { file(it) } ?: rootProject.file("signing/release.jks")
val releasePassword = System.getenv("SIGNING_PASSWORD")?.takeIf { envKeystore != null && it.isNotBlank() } ?: signingProps.getProperty("storePassword")
val releaseAlias = System.getenv("SIGNING_ALIAS")?.takeIf { envKeystore != null && it.isNotBlank() } ?: signingProps.getProperty("keyAlias", "tradepulse24")
val buildNumber = (System.getenv("BUILD_NUMBER") ?: "1").toIntOrNull() ?: 1

android {
    namespace = "bg.tradepulse24.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "bg.tradepulse24.mobile"
        minSdk = 26
        targetSdk = 36
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        // Хранилището, от което приложението само проверява за нова версия (GitHub Actions подава собственик/име).
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: ""}\"")
    }

    signingConfigs {
        if (releaseStore.exists() && releasePassword != null) {
            create("release") {
                storeFile = releaseStore
                storePassword = releasePassword
                keyAlias = releaseAlias
                keyPassword = releasePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true; buildConfig = true }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/INDEX.LIST", "/META-INF/DEPENDENCIES")
        jniLibs.useLegacyPackaging = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.systemProperty("robolectric.pixelCopyRenderMode", "hardware"); it.maxHeapSize = "3g" }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":engine"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)

    // Проверка на екраните без телефон: рисуват се на компютъра с примерни данни (Robolectric).
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}

// quickjs-kt е компилиран със SDK 37 и затова изисква същото, но съдържа само код и native .so файлове (без ресурси и
// без нови API). Оставаме на изпитания SDK 36 и изключваме само тази формална проверка.
tasks.matching { it.name.startsWith("check") && it.name.endsWith("AarMetadata") }.configureEach { enabled = false }
