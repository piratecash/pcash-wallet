package cash.p.terminal.shared.desktop.settings

import cash.p.terminal.strings.helpers.LocaleType
import io.horizontalsystems.core.DesktopLanguageManager
import io.horizontalsystems.core.DesktopSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopLanguageSettingsViewModelTest {

    private val jvmDefault: Locale = Locale.getDefault()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val directory: File = Files.createTempDirectory("language-selector").toFile()
    private val store = DesktopSettingsStore(File(directory, "settings.preferences_pb"), scope)

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(jvmDefault)
        scope.cancel()
        directory.deleteRecursively()
    }

    @Test
    fun currentFlag_supportedLocale_isThatLanguagesFlag() {
        Locale.setDefault(Locale.forLanguageTag("ru"))

        assertEquals(LocaleType.ru.flag, viewModel().currentFlag)
    }

    @Test
    fun currentFlag_unsupportedLocale_isNull() {
        Locale.setDefault(Locale.forLanguageTag("ja-JP"))

        assertNull(viewModel().currentFlag)
    }

    @Test
    fun onSelectLocale_otherLanguage_isStoredForTheNextStart() {
        viewModel().onSelectLocale("de")

        assertEquals("de", store.languageTag)
        assertEquals("de", Locale.getDefault().language)
    }

    private fun viewModel() = DesktopLanguageSettingsViewModel(DesktopLanguageManager(store))
}
