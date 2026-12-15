import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.multiplatform.library)
    `maven-publish`
}

group = providers.gradleProperty("group").getOrElse("com.github.ljwx.mediaplayer")
version = providers.gradleProperty("version").getOrElse("1.0.0-SNAPSHOT")

kotlin {
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    jvmToolchain(17)
    android {
        namespace = "com.jdcr.jdcrmediaplayer.sdk"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 24
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
        withHostTest {}
    }
    iosArm64()
    iosSimulatorArm64()
    sourceSets {
        commonMain.dependencies { api(libs.coroutines.core) }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
        androidMain.dependencies {
            api(libs.jdcr.log)
            api(libs.media3.exoplayer)
            api(libs.media3.ui)
            implementation(libs.media3.exoplayer.hls)
            implementation(libs.media3.exoplayer.dash)
            implementation(libs.coroutines.android)
        }
        named("androidHostTest") {
            dependencies {
                implementation(libs.junit)
            }
        }
    }
}

// JitPack 会去掉 iOS 元数据 URL 中的 classifier，两个文件名均提供相同内容。
publishing.publications.withType<MavenPublication>().configureEach {
    if (name == "android") artifactId = "mediaplayer"
    if (name.startsWith("ios")) {
        val metadata = "${name}MetadataElements"
        artifact(providers.provider { tasks.getByName(metadata).outputs.files.singleFile }) {
            extension = "jar"
            builtBy(providers.provider { tasks.getByName(metadata) })
        }
        pom.packaging = "klib"
    }
}
