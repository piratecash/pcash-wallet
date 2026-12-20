package cash.p.terminal.premium.domain.usecase

import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.network.pirate.domain.enity.PremiumAccountEligibility
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.sessionDatabase
import cash.p.terminal.premium.data.model.AccountPremiumCacheEntity
import cash.p.terminal.premium.data.model.PremiumUser
import cash.p.terminal.premium.data.repository.PremiumUserRepository
import cash.p.terminal.premium.domain.status.PremiumResolution
import cash.p.terminal.premium.domain.status.TokenPremiumSource
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.VisibleAccounts
import cash.p.terminal.wallet.eligibleForPremium
import cash.p.terminal.wallet.premiumEligibility
import cash.p.terminal.wallet.managers.UserManager
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

internal class CheckPremiumUseCaseImpl(
    private val premiumUserRepository: PremiumUserRepository,
    private val premiumDatabaseRouter: PremiumDatabaseRouter,
    private val accountManager: IAccountManager,
    private val tokenPremium: TokenPremiumSource,
    private val checkTrialPremiumUseCase: CheckTrialPremiumUseCase,
    private val activateTrialPremiumUseCase: ActivateTrialPremiumUseCase,
    private val userManager: UserManager,
    private val uptimeProvider: UptimeProvider,
    private val dispatcherProvider: DispatcherProvider
) : CheckPremiumUseCase {

    private val logger = Logger.withTag("CheckPremiumUseCase")
    private val demoPremiumUserDao get() = premiumDatabaseRouter.sessionDatabase.demoPremiumUserDao()
    private val accountPremiumCacheDao get() = premiumDatabaseRouter.sessionDatabase.accountPremiumCacheDao()
    private val warmUpJob = AtomicReference<Job?>(null)

    private val mutex = Mutex()
    // Bounds global concurrency of live balance checks across the background warm-up and any screen scan;
    // the wait for a permit is itself covered by the per-account timeout so the queue cannot grow unbounded.
    private val premiumCheckSemaphore = Semaphore(PREMIUM_CHECK_CONCURRENCY)

    private val _premiumCache = MutableStateFlow<Map<Int, PremiumType>>(emptyMap())
    private val _trialPremiumCache = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val _levelAccountCache = MutableStateFlow<Map<Int, String>>(emptyMap())
    // Per-account TOKEN premium cache. Hydrated from Room on startup (entries with checkedAtUptime = null:
    // displayable but not fresh, so the warm-up force-rescans them) and refreshed by the background warm-up,
    // which is the ONLY writer. Trial is layered on top only in [premiumTypesFlow].
    private val _accountPremiumCache = MutableStateFlow<Map<String, CachedPremiumType>>(emptyMap())
    private val scope = CoroutineScope(dispatcherProvider.default + SupervisorJob())

    // Display view of the per-account premium type (any age): cached token/NONE with an active trial
    // layered on top. Consumed by the wallet-list screens so a cold start shows the hydrated value
    // immediately and updates as the background re-scan completes.
    override val premiumTypesFlow: StateFlow<Map<String, PremiumType>> =
        combine(_accountPremiumCache, _trialPremiumCache) { accountCache, trialCache ->
            buildMap {
                accountCache.forEach { (id, cached) -> put(id, cached.type) }
                trialCache.forEach { (id, active) -> if (active) put(id, PremiumType.TRIAL) }
            }
        }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    // No distinctUntilChanged: the same type may now belong to another account.
    override val cachedPremiumTypeFlow: Flow<PremiumType> =
        combine(_premiumCache, _trialPremiumCache, userManager.currentUserLevelFlow) { _, _, level ->
            cachedPremiumType(level, accountManager.activeAccount?.id) ?: PremiumType.NONE
        }

    override fun startWarmUp() {
        val job = scope.launch(start = CoroutineStart.LAZY) { runWarmUp() }
        val current = warmUpJob.get()
        // A warm-up that died (e.g. on a closed storage) must not block the next start.
        val replaceable = current == null || current.isCompleted
        if (replaceable && warmUpJob.compareAndSet(current, job)) job.start() else job.cancel()
    }

    override fun cancelWarmUp() {
        warmUpJob.get()?.cancel()
    }

    override suspend fun stopWarmUp() {
        val job = warmUpJob.getAndSet(null) ?: return
        job.cancelAndJoin()
        _accountPremiumCache.value = emptyMap()
        _trialPremiumCache.value = emptyMap()
        _premiumCache.value = emptyMap()
        _levelAccountCache.value = emptyMap()
    }

    private suspend fun runWarmUp() {
        // Hydrate first so premiumTypesFlow can show the last known type before the re-scan runs.
        hydrateAccountPremiumCache()
        hydrateChain()
        // Subscribe before snapshotting the account set so a replay-0 accountsFlow emission during app
        // startup (accounts loaded right after eager construction) is not missed and the warm-up still
        // runs. A single pipeline drives the initial warm-up and every later account/level/active-account change.
        val accountsWithInitial = accountManager.accountsFlow.let { flow ->
            if (flow is SharedFlow) {
                flow.onSubscription { emit(accountManager.accounts) }
            } else {
                flow.onStart { emit(accountManager.accounts) }
            }
        }
        // NotLoaded is skipped: it precedes every load and changes nothing to re-check.
        val activeAccountIds = accountManager.activeAccountStateFlow
            .filterIsInstance<ActiveAccountState.ActiveAccount>()
            .map { it.account?.id }
            .onStart { emit(accountManager.activeAccount?.id) }
            .distinctUntilChanged()
        coroutineScope {
            launch { recheckOnBalanceIncrease() }
            combine(userManager.currentUserLevelFlow, accountsWithInitial, activeAccountIds) { level, _, _ -> level }
                .collectLatest { level ->
                    // A cold notification worker reads the stored level type before any network answer.
                    hydrateLevelCache(level)
                    // Prune runs first, inside the same pipeline: collectLatest already cancelled the
                    // previous iteration, so a removed account is dropped before the new scan and cannot
                    // race a stale upsert. Initial emission does startup reconciliation.
                    pruneDeletedAccounts()
                    update()
                    warmAccountPremiumCache()
                }
        }
    }

    /** After the snapshot only the full check grants token Premium: a purchase must not wait for the row to expire. */
    private suspend fun recheckOnBalanceIncrease() {
        tokenPremium.activeBalanceIncreases.collectLatest {
            // The full check reads the finalized block, which a fresh purchase has not reached yet.
            delay(PremiumConfig.FINALITY_WAIT_MS)
            val level = userManager.currentUserLevelFlow.value
            val nothingToCheck = level == UserManager.DEFAULT_USER_LEVEL || getPremiumTypeForLevel(level).isPremium()
            if (nothingToCheck) return@collectLatest
            try {
                mutex.withLock { updateForLevel(level, ignoreCheckInterval = true) }
                if (getPremiumTypeForLevel(level).isPremium()) accountManager.activeAccount?.let { rescanAccount(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e(e) { "Failed to re-check premium after a balance increase" }
            }
        }
    }

    /**
     * Seeds [_accountPremiumCache] from the persisted cache. Hydrated entries carry checkedAtUptime = null:
     * they are displayed at any age but treated as not-fresh, so the warm-up force-rescans them this launch.
     * Isolated so a read failure cannot kill the warm-up pipeline.
     */
    private suspend fun hydrateAccountPremiumCache() {
        try {
            _accountPremiumCache.value = accountPremiumCacheDao.getAll().associate {
                it.accountId to CachedPremiumType(it.premiumType, checkedAtUptime = null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Failed to hydrate account premium cache" }
        }
    }

    private suspend fun hydrateChain() {
        try {
            tokenPremium.hydrate()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Failed to read the premium chain state" }
        }
    }

    private suspend fun hydrateLevelCache(level: Int) {
        if (level == UserManager.DEFAULT_USER_LEVEL) return
        try {
            val stored = premiumUserRepository.getByLevels(levelsServed(level)).associate { it.level to it.isPremium }
            _premiumCache.update { stored + it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Failed to hydrate level premium cache" }
        }
    }

    /**
     * Removes cache entries (memory + disk) for accounts that were actually deleted. Uses the authoritative
     * deleted-id list, NOT "not in the current account set" — duress switching legitimately hides accounts
     * for a level, and those must not be pruned. Isolated so a Room failure cannot kill the warm-up pipeline.
     */
    private suspend fun pruneDeletedAccounts() {
        try {
            withContext(dispatcherProvider.io) { tokenPremium.forgetDeletedAccounts() }
            val deleted = withContext(dispatcherProvider.io) { accountManager.getDeletedAccountIds() }
            if (deleted.isEmpty()) return
            accountPremiumCacheDao.deleteByAccountIds(deleted)
            _accountPremiumCache.update { it - deleted }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Failed to prune deleted accounts from premium cache" }
        }
    }

    /**
     * Refreshes the per-account TOKEN premium cache in the background (on startup and whenever the account
     * set / user level changes), the ONLY writer of that cache, so the wallet-list screens observe a warm
     * cache instead of running live balance checks on demand.
     */
    private suspend fun warmAccountPremiumCache() {
        getPremiumTypesForAccounts(accountManager.accounts)
    }

    /** The shown type stays while the entry is stale, so the warm-up scan checks the account again. */
    private suspend fun rescanAccount(account: Account) {
        _accountPremiumCache.update { cache ->
            cache[account.id]?.let { cache + (account.id to it.copy(checkedAtUptime = null)) } ?: cache
        }
        getPremiumTypesForAccounts(listOf(account))
    }

    override fun getPremiumType(): PremiumType {
        return getPremiumTypeForLevel(userManager.currentUserLevelFlow.value)
    }

    override fun getParentPremiumType(userLevel: Int): PremiumType {
        return getPremiumTypeForLevel(getParentLevel(userLevel))
    }

    override suspend fun isPremiumWithParentInCache(userLevel: Int): Boolean {
            // Check token premium (PIRATE/COSA) by level
            val hasTokenPremium = premiumUserRepository.getByLevels(
                listOf(
                    userLevel,
                    getParentLevel(userLevel)
                )
            ).any { it.isPremium.isPremium() }

            if (hasTokenPremium) return true

            // Check trial premium (any active trial in cache)
            return withContext(dispatcherProvider.io) { demoPremiumUserDao.hasActiveTrialPremium() }
        }

    private fun getParentLevel(userLevel: Int): Int {
        return if (userLevel > 0) userLevel - 1 else userLevel
    }

    private fun getPremiumTypeForLevel(level: Int): PremiumType {
        val currentLevel = userManager.currentUserLevelFlow.value

        // For current level, use active account; for other levels, use cached accountId
        val accountId = if (level == currentLevel) {
            accountManager.activeAccount?.id
        } else {
            _levelAccountCache.value[level]
        }

        val premiumType = cachedPremiumType(level, accountId)
        if (premiumType?.isPremium() != true && accountId != null) {
            tokenPremium.provisional()?.let { adapterResult ->
                scope.launch {
                    // to keep cache updated
                    updateAdapterBalance()
                }
                return adapterResult.premiumType
            }
        }
        return premiumType ?: PremiumType.NONE
    }

    private fun cachedPremiumType(level: Int, accountId: String?): PremiumType? =
        if (accountId != null && _trialPremiumCache.value[accountId] == true) {
            PremiumType.TRIAL
        } else {
            _premiumCache.value[level]
        }

    override fun isTrialPremium(): Boolean {
        val currentAccount = accountManager.activeAccount ?: return false
        return _trialPremiumCache.value[currentAccount.id] == true
    }

    override suspend fun update(): PremiumType = mutex.withLock {
        _levelAccountCache.value = emptyMap()

        val currentLevel = userManager.currentUserLevelFlow.value
        if (currentLevel == UserManager.DEFAULT_USER_LEVEL) {
            _premiumCache.value = emptyMap()
            return PremiumType.NONE
        }
        val levels = levelsServed(currentLevel)
        // Kept, not cleared: a reader during the refresh sees the previous type, never a transient NONE.
        _premiumCache.update { cache -> cache.filterKeys { it in levels } }

        coroutineScope {
            // Refresh trial state once per pipeline update, UNCONDITIONALLY. Trial takes display precedence
            // over token premium (see getPremiumTypeForLevel), so an expired trial must be dropped even for an
            // account that also holds token premium — otherwise a stale TRIAL would mask the real state.
            // It runs beside the token checks so the active account is not kept waiting for other accounts.
            val trials = launch { updateTrialPremium() }
            levels.forEach { updateForLevel(it) }
            trials.join()
        }

        return getPremiumType()
    }

    /**
     * The level and, only when it is below the session root, its parent: such a parent shares this level's
     * database (a narrowed desktop safe); any other parent is refreshed by its own level.
     */
    private fun levelsServed(level: Int): List<Int> {
        val parentLevel = getParentLevel(level)
        return if (parentLevel != level && parentLevel < premiumDatabaseRouter.rootLevel) {
            listOf(level, parentLevel)
        } else {
            listOf(level)
        }
    }

    override suspend fun isMainPremiumLost(): Boolean = withContext(dispatcherProvider.default) {
        val visible = accountManager.visibleAccounts
            ?.takeIf { it.level == UserManager.MAIN_USER_LEVEL }
            ?: return@withContext false
        val accounts = accountsOf(visible)
        val storedCount = withContext(dispatcherProvider.io) {
            accountManager.accountCountAtLevel(UserManager.MAIN_USER_LEVEL)
        }
        if (accounts.size != visible.accountIds.size || accounts.size != storedCount) return@withContext false
        if (getPremiumType().isPremium()) return@withContext false

        val eligibility = accounts.eligibilityById()
        accounts.all { hasNoTrial(it) && hasNoTokenPremium(it) } && isStillMainWithoutPremium(visible, eligibility)
    }

    /** Nothing that decided the result changed while the live checks ran (`Account.equals` sees only the id). */
    private fun isStillMainWithoutPremium(
        visible: VisibleAccounts,
        eligibility: Map<String, PremiumAccountEligibility>,
    ) =
        accountManager.visibleAccounts == visible &&
            accountsOf(visible).eligibilityById() == eligibility &&
            visible.accountIds.none { _trialPremiumCache.value[it] == true } &&
            !getPremiumType().isPremium()

    private fun accountsOf(visible: VisibleAccounts) = accountManager.accounts.filter { it.id in visible.accountIds }

    private fun List<Account>.eligibilityById(): Map<String, PremiumAccountEligibility> =
        associate { it.id to it.premiumEligibility() }

    private suspend fun hasNoTrial(account: Account) =
        when (checkTrialPremiumUseCase.checkTrialPremiumStatus(account)) {
            TrialPremiumResult.NeedPremium, TrialPremiumResult.DemoExpired, TrialPremiumResult.DemoNotFound -> true
            else -> false
        }

    private suspend fun hasNoTokenPremium(account: Account): Boolean {
        if (!account.eligibleForPremium()) return true
        val resolution = limitedCheck { resolvePremium(account, checkTrial = false) }
        return resolution?.definitive == true && !resolution.type.isPremium()
    }

    private suspend fun updateForLevel(level: Int, ignoreCheckInterval: Boolean = false) {
        var accountToCheck = premiumUserRepository.getByLevel(level)

        // Cache level -> accountId mapping for trial premium lookup
        accountToCheck?.let {
            _levelAccountCache.value += (level to it.accountId)
        }

        val cachedResult = try {
            checkCachedPremiumStatus(accountToCheck)?.takeUnless { ignoreCheckInterval }
        } catch (_: Exception) {
            accountToCheck = null
            null
        }
        if (cachedResult != null) {
            updateCache(level, cachedResult)
        }

        if (cachedResult == null) {
            val newState = updateAdapterBalanceForLevel(level)
            if (newState?.isPremium() == true) {
                return
            }
        }

        if (cachedResult == null) {
            val premiumStatus = evaluateLevel(accountToCheck, level)
            val result = premiumStatus ?: accountToCheck?.isPremium ?: PremiumType.NONE
            updateCache(level, result)
        }
    }

    private suspend fun updateAdapterBalance(): PremiumType? {
        return updateAdapterBalanceForLevel(userManager.currentUserLevelFlow.value)
    }

    private suspend fun updateAdapterBalanceForLevel(level: Int): PremiumType? {
        // Sampled together, with no suspension before: a PIN switch must not land the new level's wallet here.
        val adapterResult = tokenPremium.provisional()?.takeIf { it.account.id in visibleAccountIds(level) }
            ?: return null
        updatePremiumData(
            address = adapterResult.address,
            currentLevel = level,
            coinType = adapterResult.coinType,
            account = adapterResult.account,
            premiumType = adapterResult.premiumType
        )
        updateCache(level, adapterResult.premiumType)
        return adapterResult.premiumType
    }

    private fun visibleAccountIds(level: Int): Set<String> =
        accountManager.visibleAccounts?.takeIf { it.level == level }?.accountIds.orEmpty()

    private fun updateCache(level: Int, premiumType: PremiumType) {
        _premiumCache.value += (level to premiumType)
    }

    private suspend fun checkCachedPremiumStatus(accountToCheck: PremiumUser?): PremiumType? {
        if (accountToCheck == null) return null

        if (accountManager.account(accountToCheck.accountId) == null) {
            premiumUserRepository.deleteByAccount(accountToCheck.accountId)
            tokenPremium.forgetAccount(accountToCheck.accountId)
            error("Account not found")
        }

        val isWithinCheckInterval = System.currentTimeMillis() - accountToCheck.lastCheckDate <
                PremiumConfig.PREMIUM_CHECK_INTERVAL

        return if (isWithinCheckInterval) accountToCheck.isPremium else null
    }

    /**
     * The level is premium when any of its accounts is. NONE is written only when every eligible address got
     * a definitive NONE in this run; anything unknown keeps the stored value (null).
     */
    private suspend fun evaluateLevel(storedRow: PremiumUser?, level: Int): PremiumType? {
        // The level's own accounts, never the loaded ones: a PIN switch may have replaced them.
        val (accounts, storedCount) = withContext(dispatcherProvider.io) {
            accountManager.accountsAtLevel(level) to accountManager.accountCountAtLevel(level)
        }
        val checked = mutableListOf<Pair<Account, PremiumResolution?>>()
        for (account in accounts.byPriority(storedRow?.accountId).filter { it.eligibleForPremium() }) {
            val resolution = limitedCheck { tokenPremium.resolve(account) }
            checked += account to resolution
            if (resolution?.definitive == true && resolution.type.isPremium()) break
        }
        val (account, last) = checked.lastOrNull() ?: return null
        val premiumFound = last?.definitive == true && last.type.isPremium()
        // An unknown address or a record that failed to decrypt is an unanswered account: the stored value stays.
        val unanswered = accounts.size != storedCount ||
            checked.any { (_, resolution) -> resolution?.definitive != true }
        if (!premiumFound && unanswered) return null
        val resolution = checkNotNull(last)
        updatePremiumData(checkNotNull(resolution.address), level, resolution.type.coinType(), account, resolution.type)
        return resolution.type
    }

    private fun PremiumType.coinType() =
        if (this == PremiumType.COSA) PremiumConfig.COIN_TYPE_COSANTA else PremiumConfig.COIN_TYPE_PIRATE

    private suspend fun updatePremiumData(
        address: String,
        currentLevel: Int,
        coinType: String,
        account: Account,
        premiumType: PremiumType
    ) {
        premiumUserRepository.insert(
            PremiumUser(
                address = address,
                level = currentLevel,
                coinType = coinType,
                isPremium = premiumType,
                accountId = account.id,
                lastCheckDate = System.currentTimeMillis()
            )
        )
    }

    /** The active account first, then the level's stored one, as they decide what the user sees. */
    private fun List<Account>.byPriority(storedAccountId: String?): List<Account> {
        val activeId = accountManager.activeAccount?.id
        return sortedBy {
            when (it.id) {
                activeId -> 0
                storedAccountId -> 1
                else -> 2
            }
        }
    }

    // Trial Premium

    override suspend fun checkTrialPremiumStatus() = withContext(Dispatchers.IO) {
        accountManager.activeAccount?.let {
            checkTrialPremiumUseCase.checkTrialPremiumStatus(it)
        } ?: run {
            TrialPremiumResult.DemoNotFound
        }
    }

    override suspend fun activateTrialPremium(accountId: String): TrialPremiumResult =
        activateTrialPremiumUseCase.activateTrialPremium(accountId).also {
            if (it is TrialPremiumResult.DemoActive) {
                updateTrialPremiumCache(accountId)
            }
        }

    private suspend fun updateTrialPremium() {
        // Build the active-trial set first, then publish it in ONE atomic replace, so an observer of
        // _trialPremiumCache (premiumTypesFlow) never sees a half-rebuilt map. Runs under `mutex` (called
        // from update()), serialized with updateTrialPremiumCache so a concurrent activation is not lost.
        val activeTrialIds = accountManager.accounts
            .filter { checkTrialPremiumUseCase.checkTrialPremiumStatus(it) is TrialPremiumResult.DemoActive }
            .associate { it.id to true }
        _trialPremiumCache.value = activeTrialIds
    }

    private suspend fun updateTrialPremiumCache(accountId: String) {
        // Serialized with updateTrialPremium via the same `mutex`: an optimistic activation added here waits
        // for any in-flight full rebuild and is applied AFTER it, so it is never overwritten. Not reentrant —
        // no caller of updateTrialPremiumCache already holds `mutex` (the warm-up scan uses checkTrial=false).
        // Trial state lives ONLY here — the account cache never pins TRIAL — so an expired trial cannot
        // outlive updateTrialPremium(), and an activated trial wins immediately in premiumTypesFlow.
        mutex.withLock {
            _trialPremiumCache.update { it + (accountId to true) }
        }
    }

    override suspend fun checkPremiumByBalanceForAccount(
        account: Account,
        checkTrial: Boolean
    ): PremiumType = withContext(dispatcherProvider.default) {
        resolvePremium(account, checkTrial).shownFor(account.id)
    }

    /**
     * Resolves the premium type for a single account. [PremiumResolution.definitive] is false when the
     * result must not be cached — a provider was unavailable, trial resolution errored, the address is
     * not yet known, or the account is not eligible — so a transient failure never pins a wrong value.
     * Trial takes precedence over token balance (in-memory cache first, then a live check).
     */
    private suspend fun resolvePremium(account: Account, checkTrial: Boolean): PremiumResolution {
        // `indeterminate` becomes true when a HIGHER-precedence signal could not be resolved (trial
        // errored, or a higher-priority token balance was unavailable). Any result found below such a
        // gap is still returned for the UI but must not be cached, since the unresolved higher signal
        // could change it once it recovers.
        var indeterminate = false
        if (checkTrial) {
            if (_trialPremiumCache.value[account.id] == true) {
                return PremiumResolution(PremiumType.TRIAL, definitive = true)
            }
            when (checkTrialPremiumUseCase.checkTrialPremiumStatus(account)) {
                is TrialPremiumResult.DemoActive -> {
                    updateTrialPremiumCache(account.id)
                    return PremiumResolution(PremiumType.TRIAL, definitive = true)
                }
                // Trial status unknown: keep checking token balances, but the result is not cacheable.
                is TrialPremiumResult.DemoError -> indeterminate = true
                else -> Unit
            }
        }

        // Eligibility and address availability are re-evaluated on every scan (cheap, not cached) so a
        // later backup or a newly-known hardware address is not hidden behind a cached NONE.
        val token = tokenPremium.resolve(account)
        // Definitive only if the trial was resolved too.
        return token.copy(definitive = token.definitive && !indeterminate)
    }

    /**
     * TOKEN-only warm-up scan of the given accounts, writing [_accountPremiumCache] (memory + disk) as a
     * side effect. Not part of the public interface — the screens observe [premiumTypesFlow]; this is the
     * background writer (and is exercised directly by unit tests). Returns the token/NONE type per account.
     */
    internal suspend fun getPremiumTypesForAccounts(
        accounts: List<Account>
    ): Map<String, PremiumType> = withContext(dispatcherProvider.default) {
        val result = ConcurrentHashMap<String, PremiumType>()
        val activeId = accountManager.activeAccount?.id
        coroutineScope {
            // The active account asks for a check permit first.
            accounts.sortedBy { it.id != activeId }.map { account ->
                async {
                    result[account.id] = freshTokenType(account.id) ?: scanAndCache(account)
                }
            }.awaitAll()
        }
        result.toMap()
    }

    /**
     * Runs a single TOKEN-only live check for an account, caps it (INCLUDING the wait for a concurrency
     * permit) with a timeout so queued accounts cannot pile up unbounded, isolates failures to NONE, and
     * caches only a definitive token/NONE result (memory + disk). Runs in the CALLER's coroutine, so a
     * cancelled caller (account change) cancels the check — no detached work outlives it. Uses
     * checkTrial = false so an active trial cannot short-circuit the token rescan; trial is layered on
     * display only (premiumTypesFlow).
     */
    private suspend fun scanAndCache(account: Account): PremiumType {
        val resolution = limitedCheck {
            // Re-check the TOKEN cache (never trial): a concurrent warm-up may have cached it while
            // we waited. Trial must not short-circuit the token rescan.
            freshTokenType(account.id)?.let { PremiumResolution(it, definitive = false) }
                ?: resolvePremium(account, checkTrial = false)
        } ?: return provisionalTokenType(account.id)
        // Cache only definitive token/NONE results (never a timeout/outage) so recovery is picked up next scan.
        if (resolution.definitive) cacheTokenType(account.id, resolution.type)
        return resolution.shownFor(account.id)
    }

    /** An unknown NONE does not replace the last known type. */
    private fun PremiumResolution.shownFor(accountId: String): PremiumType =
        if (definitive || type.isPremium()) type else provisionalTokenType(accountId)

    /** While an evaluation is unknown or still running, the last known type stands. */
    private fun provisionalTokenType(accountId: String): PremiumType =
        _accountPremiumCache.value[accountId]?.type ?: PremiumType.NONE

    /** One live check, capped together with the wait for a permit; a failure is isolated to null. */
    private suspend fun limitedCheck(check: suspend () -> PremiumResolution): PremiumResolution? = try {
        withTimeoutOrNull(PREMIUM_CHECK_TIMEOUT_MS) { premiumCheckSemaphore.withPermit { check() } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Per-account isolation: one account's failure must not fail the whole scan.
        null
    }

    private suspend fun cacheTokenType(accountId: String, type: PremiumType) {
        _accountPremiumCache.update {
            it + (accountId to CachedPremiumType(type, uptimeProvider.uptime))
        }
        persistTokenType(accountId, type)
    }

    private suspend fun persistTokenType(accountId: String, type: PremiumType) {
        // Disk write is best-effort: a failure must not break the scan or the in-memory display. Explicit
        // try/catch (NOT tryOrNull) so coroutine cancellation is re-thrown rather than swallowed.
        try {
            accountPremiumCacheDao.upsert(
                AccountPremiumCacheEntity(accountId, type, System.currentTimeMillis())
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Failed to persist premium type for account" }
        }
    }

    /**
     * The cached TOKEN premium type only if it is fresh — used to decide whether the warm-up can skip a
     * rescan. Trial-agnostic (trial is layered on display in [premiumTypesFlow]) and treats a hydrated
     * entry (checkedAtUptime = null) as not fresh, so it is always rescanned on the launch.
     */
    private fun freshTokenType(accountId: String): PremiumType? {
        val cached = _accountPremiumCache.value[accountId] ?: return null
        val checkedAtUptime = cached.checkedAtUptime ?: return null
        return if (isFresh(checkedAtUptime)) cached.type else null
    }

    // Android's uptime also advances during device deep sleep, so neither a wall-clock adjustment
    // nor a sleep period can keep a cache entry alive past its TTL.
    private fun isFresh(checkedAtUptime: Long) =
        uptimeProvider.uptime - checkedAtUptime < PremiumConfig.PREMIUM_CHECK_INTERVAL
}

// checkedAtUptime = null marks a disk-hydrated entry: displayable at any age but never fresh, so the
// warm-up rescans it. A live scan sets it to UptimeProvider.uptime for the in-session TTL.
private data class CachedPremiumType(val type: PremiumType, val checkedAtUptime: Long?)

private const val PREMIUM_CHECK_CONCURRENCY = 8
private const val PREMIUM_CHECK_TIMEOUT_MS = 20_000L
