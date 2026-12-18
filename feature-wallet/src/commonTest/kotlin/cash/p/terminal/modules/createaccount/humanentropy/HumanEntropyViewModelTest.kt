package cash.p.terminal.modules.createaccount.humanentropy

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.wallet.managers.UserManager
import io.horizontalsystems.core.DefaultDispatcherProvider
import io.horizontalsystems.core.Translator
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HumanEntropyViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var userLevelFlow: MutableStateFlow<Int>
    private lateinit var userManager: UserManager

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } returns "translated"
        Dispatchers.setMain(dispatcher)
        userLevelFlow = MutableStateFlow(UserManager.MAIN_USER_LEVEL)
        userManager = mockk(relaxed = true) {
            every { currentUserLevelFlow } returns userLevelFlow
            every { getUserLevel() } answers { userLevelFlow.value }
        }
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
        Dispatchers.resetMain()
    }

    @Test
    fun gateAndTerms_enforcesCheckboxesAndResetsFinalTermsOnKeyChange() {
        val viewModel = createViewModel()

        assertFalse(viewModel.uiState.gateAccepted)
        viewModel.onGateCheckedChange(true)
        assertTrue(viewModel.uiState.gateAccepted)

        viewModel.selectMode(HumanEntropyMode.Physical, termsCount = 3)
        assertFalse(viewModel.uiState.allModeTermsChecked)
        viewModel.toggleModeTerm(0)
        viewModel.toggleModeTerm(1)
        assertFalse(viewModel.uiState.allModeTermsChecked)
        viewModel.toggleModeTerm(2)
        assertTrue(viewModel.uiState.allModeTermsChecked)

        val statements = listOf("gate", "term1", "term2", "term3")
        viewModel.confirmModeTerms(statements)
        assertEquals(statements, viewModel.uiState.acceptedTerms)

        val firstKey = FinalTermsKey(
            mode = HumanEntropyMode.Password,
            source = HumanEntropySource.DieD6,
            hasSalt = false,
            isWeakPassword = false,
            inputRevision = viewModel.uiState.inputRevision,
        )
        viewModel.syncFinalTerms(firstKey, count = 2)
        viewModel.toggleFinalTerm(0)
        viewModel.toggleFinalTerm(1)
        assertTrue(viewModel.uiState.allFinalTermsChecked)
        assertTrue(viewModel.uiState.canCreateWallet(isSaving = false))
        assertFalse(viewModel.uiState.canCreateWallet(isSaving = true))

        viewModel.syncFinalTerms(firstKey.copy(hasSalt = true), count = 2)
        assertFalse(viewModel.uiState.allFinalTermsChecked)
        assertEquals(listOf(false, false), viewModel.uiState.finalTermsChecked)
    }

    @Test
    fun sourceConfig_customRadixValidationAndDeckCapacity_gatingMatchesSpec() {
        val viewModel = createViewModel()

        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Other))
        assertTrue(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))

        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("1"))
        assertFalse(viewModel.uiState.customRadixValid)
        assertFalse(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))

        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("1001"))
        assertFalse(viewModel.uiState.customRadixValid)
        assertFalse(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))

        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix(""))
        assertFalse(viewModel.uiState.customRadixValid)
        assertFalse(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))

        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Coin))
        assertTrue(viewModel.uiState.customRadixValid)
        assertTrue(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))

        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Dice))
        viewModel.onSourceAction(SourceConfigAction.SelectDieType(DieType.Custom))
        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("20"))
        assertEquals(HumanEntropySource.CustomDie(20), viewModel.uiState.source)
        assertTrue(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))

        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Cards))
        viewModel.onSourceAction(SourceConfigAction.SelectReplacement(false))
        viewModel.onSourceAction(SourceConfigAction.SelectDeckSize(CardDeckSize.Deck36))
        assertTrue(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))
        assertFalse(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Low))

        viewModel.onSourceAction(SourceConfigAction.SelectDeckSize(CardDeckSize.Deck52))
        assertTrue(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.High))
        assertFalse(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.VeryHigh))
    }

    @Test
    fun sourceConfig_invalidCustomRadixThenAllFixedSources_restoresCanStartCollect() {
        val viewModel = createViewModel()
        val fixedSwitches: List<() -> Unit> = listOf(
            { viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Coin)) },
            {
                viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Dice))
                viewModel.onSourceAction(SourceConfigAction.SelectDieType(DieType.D6))
            },
            {
                viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Dice))
                viewModel.onSourceAction(SourceConfigAction.SelectDieType(DieType.D16))
            },
            { viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Cards)) },
        )
        fixedSwitches.forEach { switchToFixed ->
            viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Other))
            viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("1"))
            assertFalse(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))
            switchToFixed()
            assertTrue(viewModel.uiState.customRadixValid)
            assertTrue(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))
        }
    }

    @Test
    fun finalConsent_anyInputMutation_resetsCheckedTerms() {
        val viewModel = createViewModel()
        viewModel.selectMode(HumanEntropyMode.Password, termsCount = 3)
        viewModel.onPasswordAction(PasswordInputAction.SetPassword("123"))
        viewModel.onPasswordAction(PasswordInputAction.SetSalt("a"))
        val weakKey = FinalTermsKey(
            mode = HumanEntropyMode.Password,
            source = viewModel.uiState.source,
            hasSalt = true,
            isWeakPassword = true,
            inputRevision = viewModel.uiState.inputRevision,
        )
        viewModel.syncFinalTerms(weakKey, count = 3)
        repeat(3) { viewModel.toggleFinalTerm(it) }
        assertTrue(viewModel.uiState.allFinalTermsChecked)

        viewModel.onPasswordAction(PasswordInputAction.SetPassword("111"))
        assertFalse(viewModel.uiState.allFinalTermsChecked)
        val reSyncedPasswordKey = weakKey.copy(inputRevision = viewModel.uiState.inputRevision)
        viewModel.syncFinalTerms(reSyncedPasswordKey, count = 3)
        assertFalse(viewModel.uiState.allFinalTermsChecked)

        repeat(3) { viewModel.toggleFinalTerm(it) }
        assertTrue(viewModel.uiState.allFinalTermsChecked)
        viewModel.onPasswordAction(PasswordInputAction.SetSalt("b"))
        assertFalse(viewModel.uiState.allFinalTermsChecked)
        viewModel.syncFinalTerms(weakKey.copy(inputRevision = viewModel.uiState.inputRevision), count = 3)
        assertFalse(viewModel.uiState.allFinalTermsChecked)

        viewModel.selectMode(HumanEntropyMode.Physical, termsCount = 3)
        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Dice))
        viewModel.onSourceAction(SourceConfigAction.SelectDieType(DieType.D16))
        repeat(32) { viewModel.onCollectAction(CollectInputAction.AddOutcome(0, targetBits = 128)) }
        val physicalKey = FinalTermsKey(
            mode = HumanEntropyMode.Physical,
            source = viewModel.uiState.source,
            hasSalt = false,
            isWeakPassword = false,
            inputRevision = viewModel.uiState.inputRevision,
        )
        viewModel.syncFinalTerms(physicalKey, count = 2)
        repeat(2) { viewModel.toggleFinalTerm(it) }
        assertTrue(viewModel.uiState.allFinalTermsChecked)

        viewModel.onCollectAction(CollectInputAction.UndoLast)
        viewModel.onCollectAction(CollectInputAction.AddOutcome(1, targetBits = 128))
        assertFalse(viewModel.uiState.allFinalTermsChecked)
        viewModel.syncFinalTerms(physicalKey.copy(inputRevision = viewModel.uiState.inputRevision), count = 2)
        assertFalse(viewModel.uiState.allFinalTermsChecked)
    }

    @Test
    fun collect_numericOutcomes_rejectsOutOfRangeAndNormalizesValid() {
        val viewModel = createViewModel()
        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Dice))
        viewModel.onSourceAction(SourceConfigAction.SelectDieType(DieType.Custom))
        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("20"))

        viewModel.onCollectAction(CollectInputAction.SetNumericInput("0"))
        assertNull(viewModel.uiState.parsedNumericOutcome())
        viewModel.onCollectAction(CollectInputAction.SetNumericInput("21"))
        assertNull(viewModel.uiState.parsedNumericOutcome())
        viewModel.onCollectAction(CollectInputAction.SetNumericInput("20"))
        assertEquals(20, viewModel.uiState.parsedNumericOutcome())

        viewModel.onCollectAction(CollectInputAction.SubmitNumeric(targetBits = 128))
        assertEquals(listOf(19), viewModel.uiState.entries)
        assertEquals("", viewModel.uiState.numericOutcomeInput)

        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Other))
        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("20"))
        viewModel.onCollectAction(CollectInputAction.SetNumericInput("0"))
        assertEquals(0, viewModel.uiState.parsedNumericOutcome())
        viewModel.onCollectAction(CollectInputAction.SubmitNumeric(targetBits = 128))
        viewModel.onCollectAction(CollectInputAction.SetNumericInput("20"))
        assertNull(viewModel.uiState.parsedNumericOutcome())
        assertEquals(listOf(0), viewModel.uiState.entries)
    }

    @Test
    fun collect_backToBackOutcomesAtCompletionBoundary_rejectsExtraOutcome() {
        val viewModel = createViewModel()
        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Coin))
        repeat(127) { viewModel.onCollectAction(CollectInputAction.AddOutcome(0, targetBits = 128)) }
        viewModel.onCollectAction(CollectInputAction.AddOutcome(0, targetBits = 128))
        viewModel.onCollectAction(CollectInputAction.AddOutcome(1, targetBits = 128))
        assertEquals(128, viewModel.uiState.entries.size)
        assertEquals(0, viewModel.uiState.entries.last())

        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Cards))
        viewModel.onSourceAction(SourceConfigAction.SelectDeckSize(CardDeckSize.Deck52))
        viewModel.onSourceAction(SourceConfigAction.SelectReplacement(true))
        repeat(22) {
            viewModel.onCollectAction(CollectInputAction.SelectCardRank(0))
            viewModel.onCollectAction(CollectInputAction.SelectCardSuit(0, targetBits = 128))
        }
        viewModel.onCollectAction(CollectInputAction.SelectCardRank(0))
        viewModel.onCollectAction(CollectInputAction.SelectCardSuit(1, targetBits = 128))
        viewModel.onCollectAction(CollectInputAction.SelectCardRank(0))
        viewModel.onCollectAction(CollectInputAction.SelectCardSuit(2, targetBits = 128))
        assertEquals(23, viewModel.uiState.entries.size)
        assertEquals(1, viewModel.uiState.entries.last())

        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Dice))
        viewModel.onSourceAction(SourceConfigAction.SelectDieType(DieType.Custom))
        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("20"))
        repeat(29) {
            viewModel.onCollectAction(CollectInputAction.SetNumericInput("1"))
            viewModel.onCollectAction(CollectInputAction.SubmitNumeric(targetBits = 128))
        }
        viewModel.onCollectAction(CollectInputAction.SetNumericInput("20"))
        viewModel.onCollectAction(CollectInputAction.SubmitNumeric(targetBits = 128))
        viewModel.onCollectAction(CollectInputAction.SetNumericInput("19"))
        viewModel.onCollectAction(CollectInputAction.SubmitNumeric(targetBits = 128))
        assertEquals(30, viewModel.uiState.entries.size)
        assertEquals(19, viewModel.uiState.entries.last())

        viewModel.onCollectAction(CollectInputAction.UndoLast)
        assertEquals(29, viewModel.uiState.entries.size)
    }

    @Test
    fun collect_cardsRankSuitDuplicateGuardAndDeckSwitch_behaveAsSpecified() {
        val viewModel = createViewModel()
        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Cards))
        viewModel.onSourceAction(SourceConfigAction.SelectDeckSize(CardDeckSize.Deck52))
        viewModel.onSourceAction(SourceConfigAction.SelectReplacement(false))

        viewModel.onCollectAction(CollectInputAction.SelectCardRank(12))
        viewModel.onCollectAction(CollectInputAction.SelectCardSuit(0, targetBits = 128))
        assertEquals(listOf(48), viewModel.uiState.entries)
        assertNull(viewModel.uiState.selectedCardRank)
        assertFalse(viewModel.uiState.isCardAvailable(48, isReady = false))
        assertFalse(viewModel.uiState.isCardAvailable(49, isReady = true))

        viewModel.onCollectAction(CollectInputAction.SelectCardRank(12))
        viewModel.onCollectAction(CollectInputAction.SelectCardSuit(0, targetBits = 128))
        assertEquals(listOf(48), viewModel.uiState.entries)

        viewModel.onCollectAction(CollectInputAction.SelectCardRank(12))
        viewModel.onSourceAction(SourceConfigAction.SelectDeckSize(CardDeckSize.Deck36))
        assertNull(viewModel.uiState.selectedCardRank)
        assertTrue(viewModel.uiState.entries.isEmpty())
        (48..51).forEach { code ->
            assertFalse(viewModel.uiState.isCardAvailable(code, isReady = false))
        }
    }

    @Test
    fun password_whitespaceOnlyAndWeakWarningWithSalt_behaveAsSpecified() {
        val viewModel = createViewModel()

        viewModel.onPasswordAction(PasswordInputAction.SetPassword("   "))
        assertTrue(viewModel.uiState.canProceedFromPassword)
        assertEquals(WeakPasswordReason.BlankOnly, viewModel.uiState.weakPasswordReason)

        viewModel.onPasswordAction(PasswordInputAction.SetPassword("123"))
        assertEquals(WeakPasswordReason.ShortDigitsOnly, viewModel.uiState.weakPasswordReason)

        viewModel.onPasswordAction(PasswordInputAction.SetSalt("salt-value"))
        assertEquals(WeakPasswordReason.ShortDigitsOnly, viewModel.uiState.weakPasswordReason)

        viewModel.onPasswordAction(PasswordInputAction.ClearSecrets)
        assertFalse(viewModel.uiState.canProceedFromPassword)
        assertEquals("", viewModel.uiState.password)
        assertEquals("", viewModel.uiState.salt)
        assertNull(viewModel.uiState.weakPasswordReason)
    }

    @Test
    fun submitCreation_cancelMidPbkdf2_abortsBeforePersistence() = withRealPbkdf2 { viewModel ->
        preparePasswordSubmission(viewModel, salt = "salt")

        var createAccountCalled = false
        viewModel.submitCreation(Mnemonic.EntropyStrength.Default) {
            createAccountCalled = true
            true
        }

        withTimeout(2_000) {
            while (!viewModel.uiState.deriving) {
                delay(5)
            }
        }
        delay(20)
        assertTrue(viewModel.uiState.deriving)
        viewModel.cancelCreation()
        delay(100)

        assertFalse(createAccountCalled)
        assertFalse(viewModel.uiState.deriving)
        assertFalse(viewModel.uiState.created)
        assertNull(viewModel.uiState.error)
        assertEquals("correct horse battery staple", viewModel.uiState.password)
    }

    @Test
    fun userLevelChange_duringInFlightPbkdf2_cancelsWipesStateAndSkipsPersistence() = withRealPbkdf2 { viewModel ->
        preparePasswordSubmission(viewModel, salt = "salt-secret")

        var createAccountCalled = false
        viewModel.submitCreation(Mnemonic.EntropyStrength.Default) {
            createAccountCalled = true
            true
        }

        withTimeout(2_000) {
            while (!viewModel.uiState.deriving) {
                delay(5)
            }
        }
        userLevelFlow.value = UserManager.DEFAULT_USER_LEVEL
        withTimeout(2_000) {
            while (viewModel.uiState.deriving) {
                delay(5)
            }
        }
        delay(50)

        assertFalse(createAccountCalled)
        assertEquals(HumanEntropyUiState(), viewModel.uiState)
    }

    @Test
    fun submitCreation_passwordSuccess_wipesSecretsAndZeroesEntropy() = runTest(dispatcher) {
        val mockDeriver = mockk<HumanEntropyPasswordDeriver>()
        val derivedBuffer = ByteArray(16) { 0x42 }
        coEvery {
            mockDeriver.derive("  weak  ", "salt-1", Mnemonic.EntropyStrength.Default)
        } returns derivedBuffer

        val viewModel = HumanEntropyViewModel(mockDeriver, userManager)
        viewModel.selectMode(HumanEntropyMode.Password, termsCount = 3)
        viewModel.onPasswordAction(PasswordInputAction.SetPassword("  weak  "))
        viewModel.onPasswordAction(PasswordInputAction.SetSalt("salt-1"))
        viewModel.syncFinalTerms(
            FinalTermsKey(
                mode = HumanEntropyMode.Password,
                source = HumanEntropySource.DieD6,
                hasSalt = true,
                isWeakPassword = true,
                inputRevision = viewModel.uiState.inputRevision,
            ),
            count = 3,
        )
        repeat(3) { viewModel.toggleFinalTerm(it) }

        var captured = ByteArray(0)
        viewModel.submitCreation(Mnemonic.EntropyStrength.Default) { entropy ->
            captured = entropy.copyOf()
            true
        }
        advanceUntilIdle()

        coVerify(exactly = 1) {
            mockDeriver.derive("  weak  ", "salt-1", Mnemonic.EntropyStrength.Default)
        }
        assertTrue(captured.all { it == 0x42.toByte() })
        assertTrue(derivedBuffer.all { it == 0.toByte() })
        assertTrue(viewModel.uiState.created)
        assertEquals("", viewModel.uiState.password)
        assertEquals("", viewModel.uiState.salt)
        assertNull(viewModel.uiState.weakPasswordReason)
    }

    @Test
    fun submitCreation_failedPersistencePreservesInputs_andSuccessWipesAndDisablesCreate() =
        runTest(dispatcher) {
            val viewModel = createViewModel()
            viewModel.selectMode(HumanEntropyMode.Physical, termsCount = 3)
            viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Dice))
            viewModel.onSourceAction(SourceConfigAction.SelectDieType(DieType.D16))
            repeat(32) {
                viewModel.onCollectAction(CollectInputAction.AddOutcome(0, targetBits = 128))
            }
            viewModel.syncFinalTerms(
                FinalTermsKey(
                    mode = HumanEntropyMode.Physical,
                    source = HumanEntropySource.DieD16,
                    hasSalt = false,
                    isWeakPassword = false,
                    inputRevision = viewModel.uiState.inputRevision,
                ),
                count = 2,
            )
            viewModel.toggleFinalTerm(0)
            viewModel.toggleFinalTerm(1)

            viewModel.submitCreation(Mnemonic.EntropyStrength.Default) { false }
            advanceUntilIdle()
            assertFalse(viewModel.uiState.created)
            assertFalse(viewModel.uiState.deriving)
            assertEquals(32, viewModel.uiState.entries.size)

            var passedBytes = ByteArray(0)
            var passedRef: ByteArray? = null
            viewModel.submitCreation(Mnemonic.EntropyStrength.Default) { entropy ->
                passedBytes = entropy.copyOf()
                passedRef = entropy
                true
            }
            advanceUntilIdle()

            assertEquals(16, passedBytes.size)
            assertTrue(passedBytes.all { it == 0.toByte() })
            assertTrue(passedRef?.all { it == 0.toByte() } == true)
            assertTrue(viewModel.uiState.created)
            assertFalse(viewModel.uiState.canCreateWallet(isSaving = false))
            assertTrue(viewModel.uiState.entries.isEmpty())
        }

    @Test
    fun numericInputs_rejectOverlengthAndSignedValues_andAcceptPersianDigits() {
        val viewModel = createViewModel()
        viewModel.onSourceAction(SourceConfigAction.SelectCategory(SourceCategory.Other))

        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("10000"))
        assertFalse(viewModel.uiState.customRadixValid)
        assertFalse(viewModel.uiState.canStartCollect(Mnemonic.EntropyStrength.Default))

        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("-12"))
        assertFalse(viewModel.uiState.customRadixValid)

        viewModel.onSourceAction(SourceConfigAction.SetCustomRadix("۳۶"))
        assertTrue(viewModel.uiState.customRadixValid)
        assertEquals(HumanEntropySource.Other(36), viewModel.uiState.source)

        viewModel.onCollectAction(CollectInputAction.SetNumericInput("-5"))
        assertNull(viewModel.uiState.parsedNumericOutcome())

        viewModel.onCollectAction(CollectInputAction.SetNumericInput("۱۲"))
        assertEquals(12, viewModel.uiState.parsedNumericOutcome())
        viewModel.onCollectAction(CollectInputAction.SubmitNumeric(targetBits = 128))
        assertEquals(listOf(12), viewModel.uiState.entries)
    }

    @Test
    fun toggleFinalTerm_whileDeriving_isIgnored() = withRealPbkdf2 { viewModel ->
        preparePasswordSubmission(viewModel, salt = "")

        viewModel.submitCreation(Mnemonic.EntropyStrength.Default) { true }
        withTimeout(2_000) {
            while (!viewModel.uiState.deriving) {
                delay(5)
            }
        }
        viewModel.toggleFinalTerm(0)
        assertTrue(viewModel.uiState.allFinalTermsChecked)
        viewModel.cancelCreation()
    }

    private fun preparePasswordSubmission(viewModel: HumanEntropyViewModel, salt: String) {
        viewModel.selectMode(HumanEntropyMode.Password, termsCount = 3)
        viewModel.onPasswordAction(PasswordInputAction.SetPassword("correct horse battery staple"))
        viewModel.onPasswordAction(PasswordInputAction.SetSalt(salt))
        viewModel.syncFinalTerms(
            FinalTermsKey(
                mode = HumanEntropyMode.Password,
                source = HumanEntropySource.DieD6,
                hasSalt = salt.isNotEmpty(),
                isWeakPassword = false,
                inputRevision = viewModel.uiState.inputRevision,
            ),
            count = 2,
        )
        viewModel.toggleFinalTerm(0)
        viewModel.toggleFinalTerm(1)
    }

    // The cancelled derivation resumes on Main later: join it while Main is still set.
    private fun withRealPbkdf2(block: suspend (HumanEntropyViewModel) -> Unit) = runBlocking {
        Dispatchers.setMain(Dispatchers.Default.limitedParallelism(1))
        val viewModel = HumanEntropyViewModel(
            HumanEntropyPasswordDeriver(DefaultDispatcherProvider()),
            userManager,
        )
        try {
            block(viewModel)
        } finally {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
        }
    }

    private fun createViewModel() = HumanEntropyViewModel(
        HumanEntropyPasswordDeriver(
            TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
        ),
        userManager,
    )
}
