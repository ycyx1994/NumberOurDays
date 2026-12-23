plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

import java.util.Properties

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val releaseVersionCode = providers.gradleProperty("versionCode").orNull?.toIntOrNull() ?: 3
val releaseVersionName = providers.gradleProperty("versionName").orNull ?: "1.1.0"

// release-date-fix S2.2: release packaging must fail fast with setup guidance when signing is missing,
// rather than silently producing an unsigned APK. Debug builds and unit tests never require keystore.
gradle.taskGraph.whenReady {
    val packagingTasks = setOf("assembleRelease", "bundleRelease", "packageRelease")
    val packagingRelease = allTasks.any { t ->
        t.project.path == project.path && packagingTasks.contains(t.name)
    }
    if (packagingRelease) {
        val propsFile = rootProject.file("keystore.properties")
        if (!propsFile.isFile) {
            throw GradleException(
                "缺少 keystore.properties：请复制 keystore.properties.example 到项目根目录并填写签名信息后再构建 release（debug 构建与单测无需签名）。",
            )
        }
        val storeProp = keystoreProps.getProperty("storeFile")
        if (storeProp.isNullOrBlank()) {
            throw GradleException("keystore.properties 缺少 storeFile（参考 keystore.properties.example）。")
        }
        if (!project.file(storeProp).isFile) {
            throw GradleException("签名 keystore 文件不存在：${project.file(storeProp).absolutePath}（请检查 storeFile 路径）。")
        }
    }
}

android {
    namespace = "com.numberourdays.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.numberourdays.app"
        minSdk = 26
        targetSdk = 35
        versionCode = releaseVersionCode
        versionName = releaseVersionName
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystoreProps.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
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
    }
}

repositories {
    if (System.getenv("GITHUB_ACTIONS") != "true") {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/central") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
    }
    google()
    mavenCentral()
}

dependencies {
    implementation(project(":shared"))

    val composeBom = platform("androidx.compose:compose-bom:2024.10.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    testImplementation("junit:junit:4.13.2")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.4")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
