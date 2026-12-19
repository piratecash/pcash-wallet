package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.ethereum.toCautionViewItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Locale

class LedgerTaprootCautionLocalizationDesktopTest {

    @Test
    fun ledgerTaprootCaution_englishCopy_substitutesVersionAndStatesUpdateFirstGuidance() {
        withLocale(Locale.ENGLISH) {
            listOf("2.2.10", "2.6.0").forEach { version ->
                val text = LedgerTaprootCaution(version).toCautionViewItem().text
                assertEquals(
                    "First, update the Bitcoin app on your Ledger to version $version or later. " +
                        "If you previously sent BTC from a Taproot account (bc1p…) using a vulnerable version, " +
                        "move the remaining BTC to a different Bitcoin account or your own Native SegWit address " +
                        "(bc1q…) only after updating. Updating does not remove the risk from past signatures. " +
                        "A new address in the same Taproot account will not protect your funds.",
                    text,
                )
                assertFalse(text.contains("50"))
                assertFalse(text.contains("no fix", ignoreCase = true))
            }
        }
    }

    @Test
    fun ledgerTaprootCaution_russianCopy_substitutesVersionAndStatesUpdateFirstGuidance() {
        withLocale(Locale.forLanguageTag("ru")) {
            listOf("2.2.10", "2.6.0").forEach { version ->
                val text = LedgerTaprootCaution(version).toCautionViewItem().text
                assertEquals(
                    "Сначала обновите приложение Bitcoin на Ledger до версии $version или выше. " +
                        "Если вы уже отправляли BTC с Taproot-счёта (bc1p…) на уязвимой версии, " +
                        "только после обновления переведите оставшиеся BTC на другой Bitcoin-счёт или " +
                        "на свой адрес Native SegWit (bc1q…). Обновление не устраняет риск от прошлых подписей. " +
                        "Новый адрес того же Taproot-счёта не защитит средства.",
                    text,
                )
                assertFalse(text.contains("50"))
                assertFalse(text.contains("Исправления для Nano S нет"))
            }
        }
    }

    private fun withLocale(locale: Locale, block: () -> Unit) {
        val previous = Locale.getDefault()
        Locale.setDefault(locale)
        try {
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }
}
