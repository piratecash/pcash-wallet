import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.tasks.JavaExec
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest
import java.util.jar.JarFile

val isMacOs = System.getProperty("os.name").startsWith("Mac")
val applicationName = "P.CASH"
val macIconFile = project.file("icons/p-cash.icns")
val appIconFile = project.file("icons/p-cash.png")

plugins {
    alias(libs.plugins.jetbrains.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(21)

    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":core:ui-compose"))
    implementation(project(":core:market"))
    implementation(project(":core:vault"))
    implementation(project(":core:common"))
    implementation(project(":feature-market"))
    implementation(project(":feature-wallet"))
    implementation(libs.ethereum.kit)
    implementation(libs.bitcoin.kit.sqlcipher.driver)
    implementation(libs.bitcoin.dashlib.native)
    implementation(libs.monero.kit)
    implementation(libs.zcash.sdk.kmp)
    implementation(libs.kermit)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.coil.network.okhttp)
    // Same okhttp as Android: stellar-sdk and ton-kit use okhttp-sse 4.x internals that okhttp 5 removed.
    implementation(enforcedPlatform(libs.okhttp.bom))
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.core)
    implementation(compose.desktop.currentOs)
    testImplementation(kotlin("test"))
    testImplementation(libs.ledger.kit)
}

// mwebd ships full-protobuf gencode; a second, lite copy of com.google.protobuf fails its runtime version check.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "com.google.protobuf" && requested.name == "protobuf-javalite") {
            useTarget("com.google.protobuf:protobuf-java:${requested.version}")
        }
    }
}

fun runtimeJar(group: String, module: String) = configurations.runtimeClasspath.get().incoming.artifactView {
    componentFilter { it is ModuleComponentIdentifier && it.group == group && it.module == module }
}.files

val sqlCipherDriver = libs.bitcoin.kit.sqlcipher.driver.get()
val sqlCipherDriverJar = runtimeJar(sqlCipherDriver.group, sqlCipherDriver.name)
val dashlibNative = libs.bitcoin.dashlib.native.get()
val dashlibNativeJar = runtimeJar(dashlibNative.group, dashlibNative.name)
val moneroKit = libs.monero.kit.get()
val moneroKitDesktopJar = runtimeJar(moneroKit.group, "${moneroKit.name}-desktop")
val zcashSdk = libs.zcash.sdk.kmp.get()
val zcashSdkDesktopJar = runtimeJar(zcashSdk.group, "${zcashSdk.name}-desktop")
val beamSdk = libs.beam.sdk.get()
val beamSdkDesktopJar = runtimeJar(beamSdk.group, "${beamSdk.name}-desktop")
val openpnpCapture = libs.openpnp.capture.java.get()
val openpnpCaptureJar = runtimeJar(openpnpCapture.group, openpnpCapture.name)
val jnaJar = runtimeJar("net.java.dev.jna", "jna")
val usb4java = libs.usb4java.get()
val usb4javaJar = runtimeJar(usb4java.group, usb4java.name)
val hid4javaJar = runtimeJar("org.hid4java", "hid4java")

// Compose picks the app-resources subdirectory by this name; the BEAM and Zcash jars name their natives by Rust target triple.
val rustTripleResourceDirs = mapOf(
    "aarch64-apple-darwin" to "macos-arm64",
    "x86_64-pc-windows-msvc" to "windows-x64",
    "x86_64-unknown-linux-gnu" to "linux-x64",
)

// openpnp-capture and JNA name their natives by JNA platform prefix.
val jnaNativeResourceDirs = mapOf(
    "darwin-aarch64" to "macos-arm64",
    "win32-x86-64" to "windows-x64",
    "linux-x86-64" to "linux-x64",
)

// Tor Expert Bundle of the Tor Project. On a bump, check the archives' .asc with the Tor Browser signing key first.
val torBundleVersion = "16.0.1"
val hostArch = System.getProperty("os.arch")
val hostTorBundle = when {
    isMacOs && hostArch == "aarch64" ->
        Triple("macos-arm64", "macos-aarch64", "0b7d022017c31e3f972d06465bcd7ac50feb66ac825547419a934914fe4bb156")
    System.getProperty("os.name") == "Linux" && hostArch == "amd64" ->
        Triple("linux-x64", "linux-x86_64", "7039cb16060ab22e669852e55774d894b55f25ea8bd0ab7194d3478429a58725")
    // Windows ships no Tor: the app tells the user it is not supported there yet.
    else -> null
}
val hostTorDir = hostTorBundle?.first
// tor loads these from its own directory; the bundle has no rpath.
val torLibraries = mapOf(
    "macos-arm64" to listOf("libevent-2.1.7.dylib"),
    "linux-x64" to listOf("libevent-2.1.so.7", "libssl.so.3", "libcrypto.so.3"),
)

// Each OS packages on its own host, so only that host's bundle is fetched.
val downloadTorBundle = tasks.register("downloadTorBundle") {
    val bundle = hostTorBundle
    val archive = layout.buildDirectory.file("tor-bundle/tor-expert-bundle-${bundle?.second}-$torBundleVersion.tar.gz")
    onlyIf { bundle != null }
    inputs.property("sha256", bundle?.third.orEmpty())
    outputs.file(archive)
    doLast {
        val (_, target, sha256) = checkNotNull(bundle)
        val file = archive.get().asFile.apply { parentFile.mkdirs() }
        val url = "https://archive.torproject.org/tor-package-archive/torbrowser/$torBundleVersion/" +
            "tor-expert-bundle-$target-$torBundleVersion.tar.gz"
        URI(url).toURL().openStream().use { input -> file.outputStream().use { input.copyTo(it) } }
        val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (actual != sha256) {
            file.delete()
            throw GradleException("Tor bundle checksum mismatch for $target: $actual")
        }
    }
}

fun codesign(vararg args: String) {
    val process = ProcessBuilder("codesign", *args).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().readText()
    if (process.waitFor() != 0) throw GradleException("codesign ${args.joinToString(" ")} failed: $output")
}

// The packager re-signs dylibs inside jars, which breaks the driver's own checksum: ship them as app resources.
val stageNativeResources = tasks.register<Sync>("stageNativeResources") {
    // The SQLCipher and Dash BLS jars already name their native dirs like Compose does.
    from({ (sqlCipherDriverJar + dashlibNativeJar).map(::zipTree) }) {
        include("natives/**")
        exclude("**/*.sha256")
        eachFile { path = path.removePrefix("natives/") }
        includeEmptyDirs = false
    }
    from({ moneroKitDesktopJar.map(::zipTree) }) {
        include("native/**")
        eachFile { path = path.removePrefix("native/") }
        includeEmptyDirs = false
    }
    from({ (beamSdkDesktopJar + zcashSdkDesktopJar).map(::zipTree) }) {
        include("native/**")
        eachFile {
            val triple = relativePath.segments[1]
            path = "${rustTripleResourceDirs.getValue(triple)}/$name"
        }
        includeEmptyDirs = false
    }
    from({ openpnpCaptureJar.map(::zipTree) }) {
        include(jnaNativeResourceDirs.keys.map { "$it/*" })
        eachFile { path = "${jnaNativeResourceDirs.getValue(relativePath.segments[0])}/$name" }
        includeEmptyDirs = false
    }
    // JNA loads its own native from jna.boot.library.path instead of unpacking it into a temp directory.
    from({ jnaJar.map(::zipTree) }) {
        include(jnaNativeResourceDirs.keys.map { "com/sun/jna/$it/*jnidispatch*" })
        eachFile { path = "${jnaNativeResourceDirs.getValue(relativePath.segments[3])}/$name" }
        includeEmptyDirs = false
    }
    // usb4java extracts its native into a temp directory by default; Main.kt points it at this copy instead.
    from({ usb4javaJar.map(::zipTree) }) {
        include(jnaNativeResourceDirs.keys.map { "org/usb4java/$it/*" })
        // The Windows dll is libusb4java.dll; System.loadLibrary("usb4java") looks for usb4java.dll there.
        eachFile {
            path = "${jnaNativeResourceDirs.getValue(relativePath.segments[2])}/${name.replace("libusb4java.dll", "usb4java.dll")}"
        }
        includeEmptyDirs = false
    }
    // hid4java bundles hidapi for many targets plus libhidapi-libusb.so on Linux; stage only the supported hidraw/native binaries.
    from({ hid4javaJar.map(::zipTree) }) {
        include("darwin-aarch64/libhidapi.dylib", "win32-x86-64/hidapi.dll", "linux-x86-64/libhidapi.so")
        eachFile { path = "${jnaNativeResourceDirs.getValue(relativePath.segments[0])}/$name" }
        includeEmptyDirs = false
    }
    // GPL-3.0 covers the bundled tor and requires its text to ship with it.
    from(files("THIRD_PARTY_NOTICES.md", "licenses")) { into("common/licenses") }
    if (hostTorDir != null) {
        dependsOn(downloadTorBundle)
        // The archive entries already start with tor/, so tor lands in <target>/tor/tor.
        from({ tarTree(downloadTorBundle.get().outputs.files.singleFile) }) {
            include("tor/tor", "tor/*.dylib", "tor/*.so*")
            eachFile { path = "$hostTorDir/$path" }
            filePermissions { unix("rwxr-xr-x") }
            includeEmptyDirs = false
        }
    }
    into(layout.buildDirectory.dir("native-resources"))
    if (isMacOs && hostTorDir != null) {
        // The bundle's ad-hoc signature is broken on recent macOS, which kills tor at start.
        doLast {
            destinationDir.resolve("$hostTorDir/tor").listFiles().orEmpty().forEach {
                codesign("--force", "-s", "-", it.path)
                codesign("--verify", it.path)
            }
        }
    }
}

val packagedNativeLibraries = listOf(
    "sqlcipher_jni", "beam_sdk_kmp", "openpnp-capture", "jnidispatch", "monerujo", "zcash_sdk_kmp", "dashjbls",
    "usb4java", "hidapi",
)
val packagedNativeTargets = listOf("macos-arm64", "linux-x64", "windows-x64")

// JNA names its macOS native .jnilib, the name jna.boot.library.path looks for first.
fun packagedNativeFileName(library: String, platformFileName: String) =
    if (library == "jnidispatch") platformFileName.replace(".dylib", ".jnilib") else platformFileName

fun targetNativeFileName(target: String, library: String) = packagedNativeFileName(
    library,
    when (target.substringBefore('-')) {
        "macos" -> "lib$library.dylib"
        "windows" -> "$library.dll"
        else -> "lib$library.so"
    },
)

val macOsImportCommands = setOf(
    "LC_LOAD_DYLIB", "LC_LOAD_WEAK_DYLIB", "LC_REEXPORT_DYLIB", "LC_LAZY_LOAD_DYLIB", "LC_LOAD_UPWARD_DYLIB",
)

// A user's Mac has only the OS libraries: an absolute import elsewhere (Homebrew, /usr/local) fails to load.
fun macOsImportsOutsideSystem(native: File): List<String> {
    val process = ProcessBuilder("otool", "-arch", "all", "-l", native.path).redirectErrorStream(true).start()
    val loadCommands = process.inputStream.bufferedReader().readLines().map(String::trim)
    check(process.waitFor() == 0) { "otool failed on $native: $loadCommands" }
    val imports = buildList {
        var isImport = false
        loadCommands.forEach { line ->
            if (line.startsWith("cmd ")) isImport = line.removePrefix("cmd ") in macOsImportCommands
            else if (isImport && line.startsWith("name ")) add(line.removePrefix("name ").substringBeforeLast(" (offset "))
        }
    }
    return imports.filter { it.startsWith("/") && !isMacOsSystemLibrary(it) }.distinct()
}

// Only a canonical spelling counts: `..` cannot be resolved against the user's filesystem.
fun isMacOsSystemLibrary(path: String) =
    (path.startsWith("/usr/lib/") || path.startsWith("/System/Library/")) &&
        path.split("/").drop(1).none { it in setOf("", ".", "..") }

val verifyNativeResources = tasks.register("verifyNativeResources") {
    val prepareAppResources = tasks.named<Sync>("prepareAppResources")
    dependsOn(prepareAppResources, stageNativeResources)
    doLast {
        // Every target's natives are staged on every build host, so each target dir is checked with its own file names.
        packagedNativeTargets.forEach { target ->
            packagedNativeLibraries.forEach { library ->
                val native = File(stageNativeResources.get().destinationDir, "$target/${targetNativeFileName(target, library)}")
                check(native.isFile) { "Native library is missing from the staged resources: $native" }
            }
        }
        packagedNativeLibraries.forEach { library ->
            val native = File(
                prepareAppResources.get().destinationDir,
                packagedNativeFileName(library, System.mapLibraryName(library)),
            )
            check(native.isFile) { "Native library is missing from the app resources: $native" }
        }
        // otool exists only on macOS; the merged dir is exactly what this host packages.
        if (isMacOs) {
            prepareAppResources.get().destinationDir.walk().filter(File::isFile).forEach { native ->
                val foreign = macOsImportsOutsideSystem(native)
                check(foreign.isEmpty()) { "$native imports libraries a user's Mac does not have: $foreign" }
            }
        }
        listOf("THIRD_PARTY_NOTICES.md", "GPL-3.0.txt", "hid4java-MIT.txt", "hidapi-BSD-3-Clause.txt").forEach { fileName ->
            val notice = File(prepareAppResources.get().destinationDir, "licenses/$fileName")
            check(notice.isFile) { "License notice is missing from the app resources: $notice" }
        }
        if (hostTorDir != null) {
            val torDir = File(prepareAppResources.get().destinationDir, "tor")
            check(File(torDir, "tor").canExecute()) { "Tor is missing from the app resources: $torDir" }
            torLibraries.getValue(hostTorDir).forEach { fileName ->
                check(File(torDir, fileName).isFile) { "Tor library is missing from the app resources: $fileName" }
            }
        }
    }
}

// The packaged app takes a duplicated class from whichever jar comes first, and that order differs from a Gradle run.
val verifyNoDuplicateClasses = tasks.register("verifyNoDuplicateClasses") {
    val jars = files(configurations.runtimeClasspath, tasks.jar)
    inputs.files(jars)
    doLast {
        val versionedPrefix = Regex("""^META-INF/versions/\d+/""")
        val jarsByClass = mutableMapOf<String, MutableSet<File>>()
        jars.forEach { jar ->
            JarFile(jar).use { file ->
                file.entries().asSequence()
                    .map { it.name.replace(versionedPrefix, "") }
                    .filter { it.endsWith(".class") && it != "module-info.class" }
                    .forEach { jarsByClass.getOrPut(it, ::mutableSetOf) += jar }
            }
        }
        val duplicates = jarsByClass.entries.filter { it.value.size > 1 }.groupBy({ it.value }, { it.key })
        check(duplicates.isEmpty()) {
            duplicates.entries.joinToString("\n", prefix = "Several desktop libraries contain the same classes:\n") { (jars, classes) ->
                "${jars.joinToString { it.name }}: ${classes.size} classes, e.g. ${classes.first()}"
            }
        }
    }
}

tasks.withType<AbstractJPackageTask>().configureEach {
    dependsOn(verifyNativeResources, verifyNoDuplicateClasses)
}

// Compose copies the app resources into the app image without their mode; the installers are built from that image.
if (hostTorDir != null) {
    afterEvaluate {
        val createDistributable = tasks.named<AbstractJPackageTask>("createDistributable") {
            doLast {
                val tor = destinationDir.get().asFile.walkTopDown().singleOrNull { it.path.endsWith("resources/tor/tor") }
                check(tor != null && tor.setExecutable(true, false) && tor.canExecute()) {
                    "Tor is missing or not executable in the app image: $tor"
                }
            }
        }
        // On Linux Compose would build the DEB from its own copy of the resources; package the image, like the DMG.
        tasks.named<AbstractJPackageTask>("packageDeb") {
            dependsOn(createDistributable)
            appImage.set(createDistributable.flatMap { it.destinationDir.dir(applicationName) })
            // Compose passes --icon only when jpackage builds the image itself.
            freeArgs.addAll("--icon", "\"${appIconFile.absolutePath}\"")
            // Emoji are drawn with a system font, and a minimal desktop has none.
            freeArgs.addAll("--linux-package-deps", "fonts-noto-color-emoji")
        }
    }
}

val androidBuildGradle = rootProject.file("app/build.gradle")
val androidVersionName = Regex("""versionName\s*=?\s*["']([^"']+)["']""").find(androidBuildGradle.readText())
    ?.groupValues?.get(1)
    ?: throw GradleException("versionName is not found in ${androidBuildGradle.path}")
val desktopBuildNumber: String? = providers.gradleProperty("desktopBuildNumber").orNull
val protectedMac = isMacOs && providers.gradleProperty("protectedMac").orNull == "true"
val desktopBuildInfoDir = layout.buildDirectory.dir("generated/desktopBuildInfo")

// The desktop shows and reports the version of the Android app it is built from.
val generateDesktopBuildInfo = tasks.register("generateDesktopBuildInfo") {
    inputs.property("versionName", androidVersionName)
    inputs.property("protectedMac", protectedMac)
    outputs.dir(desktopBuildInfoDir)
    doLast {
        val packageDir = desktopBuildInfoDir.get().dir("cash/p/terminal/desktop").asFile.apply { mkdirs() }
        File(packageDir, "DesktopBuildInfo.kt").writeText(
            "package cash.p.terminal.desktop\n\ninternal const val APP_VERSION_NAME = \"$androidVersionName\"\n" +
                "internal const val PROTECTED_MAC = $protectedMac\n"
        )
    }
}

// CI names the installers after it. A file, not stdout: the root build prints to stdout while configuring.
tasks.register("writeDesktopVersion") {
    val versionFile = layout.buildDirectory.file("desktop-version.txt")
    inputs.property("versionName", androidVersionName)
    outputs.file(versionFile)
    doLast { versionFile.get().asFile.writeText(androidVersionName) }
}

kotlin.sourceSets.named("main") {
    kotlin.srcDir(generateDesktopBuildInfo.map { desktopBuildInfoDir })
}

// The window icon reads the same PNG the Linux launcher gets.
tasks.processResources {
    from(appIconFile)
}

compose.desktop {
    application {
        mainClass = "cash.p.terminal.desktop.MainKt"
        // The storage keys stay in memory while the app is locked: no same-user attach and heap dump.
        jvmArgs += "-XX:+DisableAttachMechanism"
        // usb4java loads its native from here instead of unpacking it into a temp directory.
        jvmArgs += "-Djava.library.path=\$APPDIR/resources"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            // jlink keeps only the modules listed here; DataStore's protobuf needs sun.misc.Unsafe
            // (jdk.unsupported), which the full JDK of `:desktopApp:run` masks. Source: suggestRuntimeModules.
            // Without jdk.localedata only English locale data ships: native language names and number formats.
            modules(
                "java.compiler",
                "java.instrument",
                "java.management",
                "java.naming",
                "java.sql",
                "jdk.localedata",
                "jdk.unsupported",
            )
            packageName = applicationName
            vendor = "PirateCash"
            description = "P.CASH wallet"
            copyright = "Copyright © PirateCash"
            packageVersion = providers.gradleProperty("desktopPackageVersion").getOrElse(androidVersionName)
            appResourcesRootDir.set(layout.dir(stageNativeResources.map { it.destinationDir }))
            macOS {
                iconFile.set(macIconFile)
                bundleID = "cash.p.terminal"
                appCategory = "public.app-category.finance"
                packageBuildVersion = desktopBuildNumber
                // Compose's default entitlements plus the camera: the hardened runtime denies the camera without it.
                entitlementsFile.set(project.file("macos-entitlements.plist"))
                // Without a usage description macOS terminates the app on its first camera access.
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSCameraUsageDescription</key>
                        <string>P.CASH uses the camera to scan QR codes and to take the login photo you turned on in the login journal.</string>
                    """.trimIndent()
                }
            }
            windows {
                iconFile.set(project.file("icons/p-cash.ico"))
                // jpackage derives the ProductCode from the version and never replaces a product of the same version,
                // so an MSI must not carry the release version: 1.0.<CI run> upgrades the previous build.
                msiPackageVersion = "1.0.${desktopBuildNumber ?: 0}"
                dirChooser = false
                menu = true
                menuGroup = applicationName
                shortcut = true
                // Derived by jpackage from the former vendor "Unknown"; kept so existing installs still upgrade.
                upgradeUuid = "8ECBABF9-2B3B-3D78-9D1A-B75926ECD947"
            }
            linux {
                iconFile.set(appIconFile)
                // apt treats an equal version as installed; CI builds sort after the release of their versionName.
                debPackageVersion = desktopBuildNumber?.let { "$androidVersionName+ci$it" }
                shortcut = true
                menuGroup = "Office;Finance;"
                debMaintainer = "i@p.cash"
            }
        }
    }
}

tasks.withType<JavaExec>().configureEach {
    if (isMacOs && name == "hotRun") {
        jvmArgs("-Xdock:name=$applicationName")
        jvmArgs("-Xdock:icon=${macIconFile.absolutePath}")
    }
}

afterEvaluate {
    // Only the packaged launcher expands $APPDIR; Gradle-run JVMs get the prepared resources dir instead.
    val appResourcesDir = tasks.named<Sync>("prepareAppResources").get().destinationDir
    val appResourcesLibraryPath = "-Djava.library.path=$appResourcesDir"
    tasks.named<JavaExec>("runRelease") { jvmArgs(appResourcesLibraryPath) }
    tasks.named<JavaExec>("run") {
        dependsOn(verifyNativeResources)
        jvmArgs(appResourcesLibraryPath)
        if (isMacOs) {
            jvmArgs("-Xdock:name=$applicationName")
        }
    }
    tasks.withType<Test>().configureEach {
        dependsOn(verifyNativeResources)
        systemProperty("compose.application.resources.dir", appResourcesDir.absolutePath)
        systemProperty("jna.boot.library.path", appResourcesDir.absolutePath)
        systemProperty("jna.library.path", appResourcesDir.absolutePath)
        systemProperty("jna.nounpack", "true")
    }
}
