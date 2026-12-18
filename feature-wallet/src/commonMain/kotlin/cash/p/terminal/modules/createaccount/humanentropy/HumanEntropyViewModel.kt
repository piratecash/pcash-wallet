package cash.p.terminal.modules.createaccount.humanentropy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_error_derivation_failed
import cash.p.terminal.wallet.managers.UserManager
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.Translator
import io.horizontalsystems.hdwalletkit.Mnemonic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class SourceCategory {
    Coin,
    Dice,
    Cards,
    Other,
}

enum class DieType {
    D6,
    D16,
    Custom,
}

data class FinalTermsKey(
    val mode: HumanEntropyMode,
    val source: HumanEntropySource,
    val hasSalt: Boolean,
    val isWeakPassword: Boolean,
    val inputRevision: Long,
)

sealed interface SourceConfigAction {
    data class SelectCategory(val category: SourceCategory) : SourceConfigAction
    data class SelectDieType(val dieType: DieType) : SourceConfigAction
    data class SetCustomRadix(val input: String) : SourceConfigAction
    data class SelectDeckSize(val deckSize: CardDeckSize) : SourceConfigAction
    data class SelectReplacement(val withReplacement: Boolean) : SourceConfigAction
    data object StartCollect : SourceConfigAction
}

sealed interface CollectInputAction {
    data class AddOutcome(val value: Int, val targetBits: Int) : CollectInputAction
    data class SelectCardRank(val rank: Int?) : CollectInputAction
    data class SelectCardSuit(val suitIndex: Int, val targetBits: Int) : CollectInputAction
    data class SetNumericInput(val input: String) : CollectInputAction
    data class SubmitNumeric(val targetBits: Int) : CollectInputAction
    data object UndoLast : CollectInputAction
    data object Clear : CollectInputAction
}

sealed interface PasswordInputAction {
    data class SetPassword(val password: String) : PasswordInputAction
    data class SetSalt(val salt: String) : PasswordInputAction
    data object ClearSecrets : PasswordInputAction
}

data class HumanEntropyUiState(
    val gateAccepted: Boolean = false,
    val selectedMode: HumanEntropyMode? = null,
    val modeTermsChecked: List<Boolean> = emptyList(),
    val acceptedTerms: List<String> = emptyList(),
    val source: HumanEntropySource = HumanEntropySource.DieD6,
    val lastDieType: DieType = DieType.D6,
    val customRadixInput: String = DEFAULT_CUSTOM_RADIX_INPUT,
    val customRadixValid: Boolean = true,
    val entries: List<Int> = emptyList(),
    val selectedCardRank: Int? = null,
    val numericOutcomeInput: String = "",
    val password: String = "",
    val salt: String = "",
    val weakPasswordReason: WeakPasswordReason? = null,
    val inputRevision: Long = 0L,
    val finalTermsKey: FinalTermsKey? = null,
    val finalTermsChecked: List<Boolean> = emptyList(),
    val deriving: Boolean = false,
    val created: Boolean = false,
    val error: String? = null,
) {
    val allModeTermsChecked: Boolean
        get() = modeTermsChecked.isNotEmpty() && modeTermsChecked.all { it }

    val canProceedFromPassword: Boolean
        get() = password.isNotEmpty()

    val allFinalTermsChecked: Boolean
        get() = finalTermsChecked.isNotEmpty() && finalTermsChecked.all { it }

    val sourceCategory: SourceCategory
        get() = when (source) {
            HumanEntropySource.Coin -> SourceCategory.Coin
            HumanEntropySource.DieD6,
            HumanEntropySource.DieD16,
            is HumanEntropySource.CustomDie,
            -> SourceCategory.Dice

            is HumanEntropySource.Cards -> SourceCategory.Cards
            is HumanEntropySource.Other -> SourceCategory.Other
        }

    fun canStartCollect(strength: Mnemonic.EntropyStrength): Boolean =
        (!source.usesCustomRadix || customRadixValid) &&
            source.isValid &&
            HumanEntropyConverter.minRequiredOutcomes(source, strength.entropyLength) != null

    fun parsedNumericOutcome(): Int? {
        val range = when (val current = source) {
            is HumanEntropySource.CustomDie -> {
                if (!current.isValid) return null
                1..current.sides
            }

            is HumanEntropySource.Other -> {
                if (!current.isValid) return null
                0 until current.outcomesCount
            }

            else -> return null
        }
        val parsed = parseStrictNonNegativeInt(numericOutcomeInput) ?: return null
        return parsed.takeIf { it in range }
    }

    fun isCardAvailable(cardCode: Int, isReady: Boolean): Boolean {
        if (isReady) return false
        val cards = source as? HumanEntropySource.Cards ?: return false
        if (cardCode !in 0 until cards.deckSize.size) return false
        return cards.withReplacement || cardCode !in entries
    }

    fun canCreateWallet(isSaving: Boolean): Boolean =
        allFinalTermsChecked && !deriving && !isSaving && !created

    private companion object {
        const val DEFAULT_CUSTOM_RADIX_INPUT = "8"
    }
}

class HumanEntropyViewModel(
    private val passwordDeriver: HumanEntropyPasswordDeriver,
    private val userManager: UserManager,
) : ViewModel() {

    var uiState by mutableStateOf(HumanEntropyUiState())
        private set

    private val ownerUserLevel: Int = userManager.getUserLevel()
    private var creationJob: Job? = null

    init {
        viewModelScope.launch {
            userManager.currentUserLevelFlow.collect { level ->
                if (level != ownerUserLevel) {
                    cancelCreation()
                    uiState = HumanEntropyUiState()
                }
            }
        }
    }

    fun onGateCheckedChange(checked: Boolean) {
        uiState = uiState.copy(gateAccepted = checked)
    }

    fun selectMode(mode: HumanEntropyMode, termsCount: Int) {
        uiState = invalidateConsent(
            clearCollectBuffer(uiState).copy(
                selectedMode = mode,
                modeTermsChecked = List(termsCount) { false },
                acceptedTerms = emptyList(),
                password = "",
                salt = "",
                weakPasswordReason = null,
                error = null,
            ),
        )
    }

    fun toggleModeTerm(index: Int) {
        if (index !in uiState.modeTermsChecked.indices) return
        uiState = uiState.copy(modeTermsChecked = uiState.modeTermsChecked.toggledAt(index))
    }

    fun confirmModeTerms(acceptedStatements: List<String>) {
        if (!uiState.allModeTermsChecked) return
        uiState = uiState.copy(acceptedTerms = acceptedStatements)
    }

    fun onSourceAction(action: SourceConfigAction) {
        when (action) {
            is SourceConfigAction.SelectCategory -> handleSelectCategory(action.category)
            is SourceConfigAction.SelectDieType -> handleSelectDieType(action.dieType)
            is SourceConfigAction.SetCustomRadix -> handleSetCustomRadix(action.input)
            is SourceConfigAction.SelectDeckSize -> {
                val cards = uiState.source as? HumanEntropySource.Cards
                val nextSource = HumanEntropySource.Cards(
                    deckSize = action.deckSize,
                    withReplacement = cards?.withReplacement ?: true,
                )
                uiState = invalidateConsent(clearCollectBuffer(uiState).copy(source = nextSource))
            }

            is SourceConfigAction.SelectReplacement -> {
                val cards = uiState.source as? HumanEntropySource.Cards
                val nextSource = HumanEntropySource.Cards(
                    deckSize = cards?.deckSize ?: CardDeckSize.Deck52,
                    withReplacement = action.withReplacement,
                )
                uiState = invalidateConsent(clearCollectBuffer(uiState).copy(source = nextSource))
            }

            SourceConfigAction.StartCollect -> {
                uiState = invalidateConsent(clearCollectBuffer(uiState))
            }
        }
    }

    fun onCollectAction(action: CollectInputAction) {
        when (action) {
            is CollectInputAction.AddOutcome -> {
                if (!isCollectionReady(action.targetBits) && action.value in 0 until uiState.source.radix) {
                    uiState = invalidateConsent(uiState.copy(entries = uiState.entries + action.value))
                }
            }

            is CollectInputAction.SelectCardRank -> {
                uiState = uiState.copy(selectedCardRank = action.rank)
            }

            is CollectInputAction.SelectCardSuit -> handleSelectCardSuit(action.suitIndex, action.targetBits)
            is CollectInputAction.SetNumericInput -> {
                uiState = uiState.copy(numericOutcomeInput = action.input.take(MAX_NUMERIC_INPUT_LENGTH))
            }

            is CollectInputAction.SubmitNumeric -> handleSubmitNumeric(action.targetBits)
            CollectInputAction.UndoLast -> {
                if (uiState.entries.isNotEmpty()) {
                    uiState = invalidateConsent(
                        uiState.copy(
                            entries = uiState.entries.dropLast(1),
                            selectedCardRank = null,
                        ),
                    )
                }
            }

            CollectInputAction.Clear -> {
                uiState = invalidateConsent(clearCollectBuffer(uiState))
            }
        }
    }

    fun onPasswordAction(action: PasswordInputAction) {
        uiState = invalidateConsent(
            when (action) {
                is PasswordInputAction.SetPassword -> uiState.copy(
                    password = action.password,
                    weakPasswordReason = WeakPasswordEvaluator.evaluate(action.password),
                )

                is PasswordInputAction.SetSalt -> uiState.copy(salt = action.salt)
                PasswordInputAction.ClearSecrets -> uiState.copy(
                    password = "",
                    salt = "",
                    weakPasswordReason = null,
                )
            },
        )
    }

    fun syncFinalTerms(key: FinalTermsKey, count: Int) {
        if (uiState.finalTermsKey != key || uiState.finalTermsChecked.size != count) {
            uiState = uiState.copy(
                finalTermsKey = key,
                finalTermsChecked = List(count) { false },
            )
        }
    }

    fun toggleFinalTerm(index: Int) {
        if (uiState.deriving || uiState.created || index !in uiState.finalTermsChecked.indices) return
        uiState = uiState.copy(finalTermsChecked = uiState.finalTermsChecked.toggledAt(index))
    }

    fun submitCreation(
        strength: Mnemonic.EntropyStrength,
        createAccount: suspend (ByteArray) -> Boolean,
    ) {
        if (!uiState.canCreateWallet(isSaving = false) || userManager.getUserLevel() != ownerUserLevel) return
        val mode = uiState.selectedMode ?: return

        lateinit var launchedJob: Job
        launchedJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            executeCreation(launchedJob, mode, strength, createAccount)
        }
        creationJob = launchedJob
        launchedJob.start()
    }

    fun cancelCreation() {
        creationJob?.cancel()
        creationJob = null
        uiState = uiState.copy(deriving = false)
    }

    fun onErrorShown() {
        uiState = uiState.copy(error = null)
    }

    override fun onCleared() {
        cancelCreation()
        uiState = HumanEntropyUiState()
        super.onCleared()
    }

    private suspend fun executeCreation(
        launchedJob: Job,
        mode: HumanEntropyMode,
        strength: Mnemonic.EntropyStrength,
        createAccount: suspend (ByteArray) -> Boolean,
    ) {
        if (userManager.getUserLevel() != ownerUserLevel) return
        uiState = uiState.copy(deriving = true, error = null)
        var entropyBytes: ByteArray? = null
        try {
            entropyBytes = deriveEntropyBytes(mode, strength)
            if (userManager.getUserLevel() != ownerUserLevel || !uiState.allFinalTermsChecked) return
            if (entropyBytes == null) {
                uiState = uiState.copy(
                    error = Translator.getString(Res.string.human_entropy_error_derivation_failed),
                )
                return
            }
            if (createAccount(entropyBytes)) {
                uiState = invalidateConsent(clearCollectBuffer(uiState)).copy(
                    created = true,
                    password = "",
                    salt = "",
                    weakPasswordReason = null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Logger.withTag("HumanEntropyViewModel").e(e) { "Failed to create wallet from human entropy" }
            uiState = uiState.copy(
                error = Translator.getString(Res.string.human_entropy_error_derivation_failed),
            )
        } finally {
            entropyBytes?.fill(0)
            if (creationJob === launchedJob) {
                uiState = uiState.copy(deriving = false)
                creationJob = null
            }
        }
    }

    private fun handleSelectCategory(category: SourceCategory) {
        val cleared = clearCollectBuffer(uiState)
        val resetRadix = !cleared.customRadixValid || cleared.sourceCategory != category
        val radixInput = if (resetRadix) DEFAULT_CUSTOM_RADIX_INPUT else cleared.customRadixInput
        val nextSource = when (category) {
            SourceCategory.Coin -> HumanEntropySource.Coin
            SourceCategory.Dice -> {
                if (cleared.sourceCategory == SourceCategory.Dice && !resetRadix) {
                    cleared.source
                } else {
                    dieSourceFor(cleared.lastDieType, DEFAULT_CUSTOM_RADIX)
                }
            }

            SourceCategory.Cards -> {
                (cleared.source as? HumanEntropySource.Cards)
                    ?: HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = true)
            }

            SourceCategory.Other -> {
                if (cleared.source is HumanEntropySource.Other && !resetRadix) {
                    cleared.source
                } else {
                    HumanEntropySource.Other(DEFAULT_CUSTOM_RADIX)
                }
            }
        }
        uiState = invalidateConsent(
            cleared.copy(
                source = nextSource,
                customRadixInput = radixInput,
                customRadixValid = true,
            ),
        )
    }

    private fun handleSelectDieType(dieType: DieType) {
        val cleared = clearCollectBuffer(uiState)
        uiState = invalidateConsent(
            cleared.copy(
                lastDieType = dieType,
                source = dieSourceFor(dieType, DEFAULT_CUSTOM_RADIX),
                customRadixInput = DEFAULT_CUSTOM_RADIX_INPUT,
                customRadixValid = true,
            ),
        )
    }

    private fun handleSetCustomRadix(input: String) {
        val bounded = input.take(MAX_NUMERIC_INPUT_LENGTH)
        val parsed = parseStrictNonNegativeInt(bounded)
        val valid = parsed != null &&
            parsed in HumanEntropySource.MIN_CUSTOM_RADIX..HumanEntropySource.MAX_CUSTOM_RADIX
        val nextSource = if (valid) {
            when (uiState.source) {
                is HumanEntropySource.CustomDie -> HumanEntropySource.CustomDie(parsed)
                is HumanEntropySource.Other -> HumanEntropySource.Other(parsed)
                else -> uiState.source
            }
        } else {
            uiState.source
        }
        uiState = invalidateConsent(
            clearCollectBuffer(uiState).copy(
                customRadixInput = bounded,
                customRadixValid = valid,
                source = nextSource,
            ),
        )
    }

    private fun handleSelectCardSuit(suitIndex: Int, targetBits: Int) {
        val isReady = isCollectionReady(targetBits)
        val rank = uiState.selectedCardRank ?: return
        val cards = uiState.source as? HumanEntropySource.Cards ?: return
        if (rank !in HumanEntropyConverter.cardRanks(cards.deckSize).indices) return
        if (suitIndex !in CardSuit.entries.indices) return
        val cardCode = rank * CardSuit.entries.size + suitIndex
        if (!uiState.isCardAvailable(cardCode, isReady)) return
        uiState = invalidateConsent(
            uiState.copy(
                entries = uiState.entries + cardCode,
                selectedCardRank = null,
            ),
        )
    }

    private fun handleSubmitNumeric(targetBits: Int) {
        if (isCollectionReady(targetBits)) return
        val parsed = uiState.parsedNumericOutcome() ?: return
        val offset = if (uiState.source is HumanEntropySource.CustomDie) 1 else 0
        uiState = invalidateConsent(
            uiState.copy(
                entries = uiState.entries + (parsed - offset),
                numericOutcomeInput = "",
            ),
        )
    }

    private fun isCollectionReady(targetBits: Int): Boolean =
        HumanEntropyConverter.evaluateProgress(uiState.source, uiState.entries, targetBits) is ConversionProgress.Ready

    private suspend fun deriveEntropyBytes(
        mode: HumanEntropyMode,
        strength: Mnemonic.EntropyStrength,
    ): ByteArray? = when (mode) {
        HumanEntropyMode.Physical -> HumanEntropyConverter.deriveEntropy(
            source = uiState.source,
            outcomes = uiState.entries,
            targetBits = strength.entropyLength,
        )?.entropyBytes

        HumanEntropyMode.Password -> passwordDeriver.derive(
            password = uiState.password,
            salt = uiState.salt,
            strength = strength,
        )
    }

    private fun dieSourceFor(dieType: DieType, customSides: Int): HumanEntropySource = when (dieType) {
        DieType.D6 -> HumanEntropySource.DieD6
        DieType.D16 -> HumanEntropySource.DieD16
        DieType.Custom -> HumanEntropySource.CustomDie(customSides)
    }

    private fun clearCollectBuffer(state: HumanEntropyUiState): HumanEntropyUiState = state.copy(
        entries = emptyList(),
        selectedCardRank = null,
        numericOutcomeInput = "",
    )

    private fun invalidateConsent(state: HumanEntropyUiState): HumanEntropyUiState = state.copy(
        inputRevision = state.inputRevision + 1,
        finalTermsKey = null,
        finalTermsChecked = emptyList(),
    )

    private fun List<Boolean>.toggledAt(index: Int): List<Boolean> =
        toMutableList().apply { this[index] = !this[index] }

    private companion object {
        const val DEFAULT_CUSTOM_RADIX = 8
        const val DEFAULT_CUSTOM_RADIX_INPUT = "8"
        const val MAX_NUMERIC_INPUT_LENGTH = 16
    }
}

internal fun parseStrictNonNegativeInt(raw: String): Int? {
    if (raw.isEmpty()) return null
    var acc = 0L
    for (ch in raw) {
        val digit = when (ch) {
            in '0'..'9' -> ch - '0'
            in '\u0660'..'\u0669' -> ch - '\u0660'
            in '\u06F0'..'\u06F9' -> ch - '\u06F0'
            else -> return null
        }
        acc = acc * 10L + digit
        if (acc > Int.MAX_VALUE) return null
    }
    return acc.toInt()
}
