import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
}

kotlin {
    android {
        namespace = "cash.p.terminal.core.testfixtures"
        compileSdk = rootProject.ext.get("compile_sdk_version") as Int
        minSdk = rootProject.ext.get("min_sdk_version") as Int

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    sourceSets {
        commonMain {
            dependencies {
                api(project(":core:common"))
                api(project(":core:wallet"))
                api(project(":core:storage"))
                implementation(project(":core:ui-compose"))
                api(libs.mockk)
                api(libs.kotlinx.coroutines.core)

                implementation(project.dependencies.platform(libs.koin.bom))
                implementation(libs.koin.core)
            }
        }
        androidMain {
            dependencies {
                api(project(":core:core"))
            }
        }
        getByName("desktopMain") {
            dependencies {
                api(libs.trezor.kit.core)
                implementation(libs.hd.wallet.kit)
                implementation(libs.kotlinx.serialization.json)
            }
        }
    }
}
