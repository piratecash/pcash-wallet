// Trezor emulator scenarios (TrezorEmulator in core:test-fixtures) need a running trezor-user-env, so they run only
// in desktopEmulatorTest. The applying module lists its scenarios ("Class.method") in extra["trezorEmulatorScenarios"].
val emulatorTests = "cash.p.terminal.trezor.emulator.*"
@Suppress("UNCHECKED_CAST")
val expectedScenarios = extra["trezorEmulatorScenarios"] as List<String>
val udpPort = providers.environmentVariable("TREZOR_EMULATOR_UDP_PORT").orElse("")
val userEnvUrl = providers.environmentVariable("TREZOR_USER_ENV_URL").orElse("")
// Needed only by a module that lists regtest scenarios: a private monerod --regtest --offline --fixed-difficulty 1.
val moneroRegtestUrl = providers.environmentVariable("MONERO_REGTEST_URL").orElse("")

val desktopTest = tasks.named<Test>("desktopTest") {
    filter.excludeTestsMatching(emulatorTests)
}

val desktopEmulatorTest = tasks.register<Test>("desktopEmulatorTest") {
    description = "Runs the Trezor emulator scenarios against trezor-user-env."
    group = "verification"
    testClassesDirs = desktopTest.get().testClassesDirs
    classpath = desktopTest.get().classpath
    filter.includeTestsMatching(emulatorTests)
    // A filter that matches nothing must still reach doLast, which names the missing scenarios.
    filter.isFailOnNoMatchingTests = false
    inputs.property("udpPort", udpPort)
    inputs.property("userEnvUrl", userEnvUrl)
    inputs.property("moneroRegtestUrl", moneroRegtestUrl)
    outputs.upToDateWhen { false }
    testLogging.events("passed", "skipped", "failed")

    val executed = mutableListOf<String>()
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) = Unit
        override fun afterSuite(suite: TestDescriptor, result: TestResult) = Unit
        override fun beforeTest(testDescriptor: TestDescriptor) = Unit
        override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {
            if (result.resultType != TestResult.ResultType.SKIPPED) {
                executed += "${testDescriptor.className?.substringAfterLast('.')}.${testDescriptor.name}"
            }
        }
    })
    doLast {
        val missing = expectedScenarios - executed.toSet()
        logger.lifecycle("Trezor emulator scenarios executed: ${executed.size} of ${expectedScenarios.size}")
        if (missing.isNotEmpty()) {
            throw GradleException("Trezor emulator scenarios did not run: ${missing.joinToString()}")
        }
    }
}

// Checked once the graph is known, before any task runs, so compilation never precedes the failure.
gradle.taskGraph.whenReady {
    if (!hasTask(desktopEmulatorTest.get())) return@whenReady
    if (udpPort.get().isBlank() || userEnvUrl.get().isBlank()) {
        throw GradleException("Set TREZOR_EMULATOR_UDP_PORT and TREZOR_USER_ENV_URL to a running trezor-user-env")
    }
    if (moneroRegtestUrl.get().isBlank() && expectedScenarios.any { "RegtestTest." in it }) {
        throw GradleException("Set MONERO_REGTEST_URL to a running monerod --regtest --offline --fixed-difficulty 1")
    }
}
