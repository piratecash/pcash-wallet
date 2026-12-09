import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    android {
        namespace = "cash.p.terminal.trezor"
        compileSdk = rootProject.ext.get("compile_sdk_version") as Int
        minSdk = rootProject.ext.get("min_sdk_version") as Int

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }

        withHostTest { }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // jvmCommon: everything that touches the JVM-only trezor-kit, shared by both JVM targets.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("jvmCommon") {
                withJvm()
                withCompilations { it.platformType == KotlinPlatformType.androidJvm }
            }
        }
    }

    sourceSets {
        commonMain {
            dependencies {
                implementation(project(":core:common"))
                implementation(project(":core:wallet"))
                implementation(project(":core:navigation"))
                implementation(project(":core:ui-compose"))
                implementation(project(":core:resources"))

                implementation(libs.compose.multiplatform.runtime)
                implementation(libs.compose.multiplatform.ui)
                implementation(libs.compose.multiplatform.foundation)
                implementation(libs.compose.multiplatform.material3)
                implementation(libs.compose.multiplatform.resources)
                implementation(libs.compose.multiplatform.ui.tooling.preview)
                implementation(libs.jetbrains.lifecycle.viewmodel)
                implementation(libs.jetbrains.lifecycle.viewmodel.compose)

                implementation(project.dependencies.platform(libs.koin.bom))
                implementation(libs.koin.core)
                implementation(libs.koin.compose.viewmodel)

                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kermit)
            }
        }

        getByName("jvmCommonMain") {
            dependencies {
                // api: app-level code (e.g. CreateTrezorWalletUseCase) references ITrezorClient/DTOs directly.
                api(libs.trezor.kit.core)
                implementation(libs.ktor.client.core)
                implementation(libs.ethereum.kit)
                implementation(libs.web3j.crypto)
                implementation(libs.solanakt)
                implementation(libs.stellar.kit)
                implementation(libs.tron.kit)
                implementation(libs.bitcoin.core)
                implementation(libs.hd.wallet.kit)
            }
        }

        androidMain {
            dependencies {
                api(libs.trezor.kit)
            }
        }

        getByName("desktopMain") {
            dependencies {
                implementation(libs.usb4java)
            }
        }

        getByName("jvmCommonTest") {
            dependencies {
                implementation(libs.junit)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.mockk)
                implementation(libs.ktor.client.mock)
            }
        }

        getByName("androidHostTest") {
            dependencies {
                runtimeOnly(libs.secp256k1.jni.jvm)
            }
        }

        getByName("desktopTest") {
            dependencies {
                implementation(project(":core:test-fixtures"))
                runtimeOnly(libs.secp256k1.jni.jvm)
            }
        }
    }
}

extra["trezorEmulatorScenarios"] = listOf(
    "TrezorEmulatorBitcoinTest.signFullTransaction_p2wpkhSpendWithChange_matchesMnemonicSignature",
    "TrezorEmulatorBitcoinTest.signStandardMessage_p2wpkhKey_matchesMnemonicSignature",
    "TrezorEmulatorBitcoinTest.signBitcoin_zcashV5Transparent_verifiesAgainstZip244Digest",
    "TrezorEmulatorChainsTest.sign_solanaTransfer_verifiesAgainstAccountKey",
    "TrezorEmulatorChainsTest.sign_tronTransfer_matchesMnemonicSignature",
    "TrezorEmulatorChainsTest.signTransaction_stellarPayment_verifiesAgainstAccountKey",
    "TrezorEmulatorEvmTest.signTransaction_eip1559Transfer_matchesMnemonicSignature",
    "TrezorEmulatorEvmTest.signPersonalMessage_eip191_matchesMnemonicSignature",
    "TrezorEmulatorEvmTest.signTypedDataMessage_eip712Mail_matchesMnemonicSignature",
    "TrezorEmulatorKeysTest.getFeatures_safe5Emulator_reportsInitializedSafe5WithoutPassphrase",
    "TrezorEmulatorKeysTest.fetchPublicKeys_everySafe5ChainWithKeySpec_matchesMnemonic",
)
apply(from = rootProject.file("gradle/trezor-emulator-test.gradle.kts"))
