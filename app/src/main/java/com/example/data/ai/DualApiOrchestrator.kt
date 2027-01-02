package com.example.data.ai

import com.example.data.summary.ModelPricing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Distinguishes OpenRouter `:free` / zero-cost models from Paid models so BoiPoka can:
 * - Use conservative concurrency (2) and English-only Map extraction on FREE open-weights models, and
 * - Unlock higher concurrency (3) + direct literary Bengali synthesis & parallel PDF translation on PAID models.
 */
enum class OpenRouterModelTier {
    FREE,
    PAID
}

enum class DualProviderLane(val shortBadge: String) {
    GEMINI("Gemini"),
    OPENROUTER("OpenRouter")
}

enum class DualRoutingPolicy {
    /** Distribute tasks across both Gemini and OpenRouter simultaneously for ~2x throughput. */
    SPLIT_BOTH,
    /** Prefer Gemini first; automatically fail over to OpenRouter on 429/timeout/5xx if available. */
    GEMINI_PRIMARY_WITH_FALLBACK,
    /** Prefer OpenRouter first (e.g. user-selected Paid Claude/Gemini slug); fail over to Gemini on 429/timeout. */
    OPENROUTER_PRIMARY_WITH_FALLBACK,
    /** Strictly run on Gemini only (e.g. Multimodal Vision OCR, or Stage 2 Bengali synthesis when OpenRouter is FREE). */
    GEMINI_ONLY,
    /** Strictly run on OpenRouter only (when no Gemini key and Built-in AI is unavailable). */
    OPENROUTER_ONLY
}

data class DualIndexedTask<T>(
    val index: Int,
    val payload: T
)

data class DualItemCompletion<R>(
    val index: Int,
    val value: R,
    val lane: DualProviderLane,
    val usedFallback: Boolean,
    val completedCount: Int,
    val totalCount: Int
)

/**
 * Reusable Dual-API Parallel Worker Queue & Cross-Provider Failover Orchestrator
 * for BoiPoka's Full-Book Summary Engine and 500-Page PDF Converter.
 *
 * Pure Kotlin coroutines (zero Android UI dependencies) for deterministic unit testing.
 */
class DualApiOrchestrator(
    val geminiAvailable: Boolean,
    val openRouterAvailable: Boolean,
    val geminiMaxConcurrency: Int = DEFAULT_GEMINI_CONCURRENCY,
    val openRouterMaxConcurrency: Int = DEFAULT_OPENROUTER_FREE_CONCURRENCY,
    val maxAttemptsPerTask: Int = 4,
    val initialBackoffMs: Long = 1_400L,
    val laneCooldownMs: Long = 4_500L,
    val perAttemptTimeoutMs: Long = 65_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val delayFn: suspend (Long) -> Unit = { ms -> delay(ms) }
) {
    init {
        require(geminiAvailable || openRouterAvailable) {
            "At least one AI provider lane (Gemini or OpenRouter) must be available."
        }
    }

    val isDualActive: Boolean
        get() = geminiAvailable && openRouterAvailable

    private val geminiSemaphore = Semaphore(geminiMaxConcurrency.coerceIn(1, 12))
    private val openRouterSemaphore = Semaphore(openRouterMaxConcurrency.coerceIn(1, 12))

    private val inFlightGemini = AtomicInteger(0)
    private val inFlightOpenRouter = AtomicInteger(0)
    private val cooldownUntilByLane = ConcurrentHashMap<DualProviderLane, Long>()
    private val disabledLanes = ConcurrentHashMap.newKeySet<DualProviderLane>()

    fun isLaneHealthy(lane: DualProviderLane): Boolean {
        val configured = when (lane) {
            DualProviderLane.GEMINI -> geminiAvailable
            DualProviderLane.OPENROUTER -> openRouterAvailable
        }
        return configured && lane !in disabledLanes
    }

    fun isLaneCoolingDown(lane: DualProviderLane): Boolean {
        val until = cooldownUntilByLane[lane] ?: return false
        return clockMs() < until
    }

    /**
     * Executes [tasks] concurrently across active provider lanes, skipping any index already present
     * in [cachedResults], re-queuing across providers on `429` / timeout / `5xx`, and returning
     * all results strictly ordered by ascending [DualIndexedTask.index].
     */
    suspend fun <T, R> executeOrderedBatch(
        tasks: List<DualIndexedTask<T>>,
        policy: DualRoutingPolicy = DualRoutingPolicy.SPLIT_BOTH,
        allowCrossProviderFallback: Boolean = true,
        primeFirstAlone: Boolean = false,
        cachedResults: Map<Int, R> = emptyMap(),
        onFallbackTriggered: (index: Int, fromLane: DualProviderLane, toLane: DualProviderLane, error: Throwable) -> Unit = { _, _, _, _ -> },
        onItemCompleted: suspend (DualItemCompletion<R>) -> Unit = {},
        workerCall: suspend (lane: DualProviderLane, task: DualIndexedTask<T>) -> R
    ): List<R> {
        if (tasks.isEmpty()) return emptyList()

        val sortedAll = tasks.sortedBy { it.index }
        val totalCount = sortedAll.size
        val resultsByIndex = ConcurrentHashMap<Int, R>()
        sortedAll.forEach { t ->
            cachedResults[t.index]?.let { cached ->
                resultsByIndex[t.index] = cached
            }
        }

        val completedCounter = AtomicInteger(resultsByIndex.size)
        val pendingAll = sortedAll.filter { !resultsByIndex.containsKey(it.index) }
        if (pendingAll.isEmpty()) {
            return sortedAll.map { resultsByIndex.getValue(it.index) }
        }

        val dispatchSeq = AtomicInteger(0)

        suspend fun runSingleTask(task: DualIndexedTask<T>) {
            val seq = dispatchSeq.getAndIncrement()
            val (value, winningLane, usedFallback) = executeTaskWithFailover(
                task = task,
                dispatchOrder = seq,
                policy = policy,
                allowCrossProviderFallback = allowCrossProviderFallback,
                onFallbackTriggered = onFallbackTriggered,
                workerCall = workerCall
            )
            resultsByIndex[task.index] = value
            val doneNow = completedCounter.incrementAndGet()
            onItemCompleted(
                DualItemCompletion(
                    index = task.index,
                    value = value,
                    lane = winningLane,
                    usedFallback = usedFallback,
                    completedCount = doneNow,
                    totalCount = totalCount
                )
            )
        }

        val remainingTasks = if (primeFirstAlone) {
            runSingleTask(pendingAll.first())
            pendingAll.drop(1)
        } else {
            pendingAll
        }

        if (remainingTasks.isNotEmpty()) {
            val cursor = AtomicInteger(0)
            val fatalError = AtomicReference<Throwable?>(null)
            val stopNewWork = AtomicBoolean(false)

            val maxWorkers = buildWorkerPoolSize(policy, remainingTasks.size)

            supervisorScope {
                val workerJobs = java.util.concurrent.CopyOnWriteArrayList<Job>()
                repeat(maxWorkers) {
                    val job = launch {
                        while (!stopNewWork.get()) {
                            val pos = cursor.getAndIncrement()
                            if (pos >= remainingTasks.size) return@launch
                            val item = remainingTasks[pos]
                            try {
                                runSingleTask(item)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                stopNewWork.set(true)
                                fatalError.compareAndSet(null, t)
                                val me = currentCoroutineContext()[Job]
                                workerJobs.forEach { if (it !== me) it.cancel() }
                                return@launch
                            }
                        }
                    }
                    workerJobs.add(job)
                }
            }

            fatalError.get()?.let { throw it }
        }

        return sortedAll.map { task ->
            resultsByIndex[task.index]
                ?: throw IllegalStateException("Missing output for chunk/page index ${task.index}")
        }
    }

    /**
     * Streaming Producer–Consumer worker pool reading tasks from [channel] as soon as they are
     * extracted so translation begins immediately without waiting for full-book pre-extraction.
     * On any non-retryable fatal error, cancels [channel] so the producer stops promptly and rethrows.
     */
    suspend fun <T, R> executeStreamingChannel(
        channel: ReceiveChannel<DualIndexedTask<T>>,
        expectedTotalCount: Int,
        initialCompletedCount: Int = 0,
        policy: DualRoutingPolicy = DualRoutingPolicy.SPLIT_BOTH,
        allowCrossProviderFallback: Boolean = true,
        onFallbackTriggered: (index: Int, fromLane: DualProviderLane, toLane: DualProviderLane, error: Throwable) -> Unit = { _, _, _, _ -> },
        onItemCompleted: suspend (DualItemCompletion<R>) -> Unit = {},
        workerCall: suspend (lane: DualProviderLane, task: DualIndexedTask<T>) -> R
    ): Map<Int, R> {
        val resultsByIndex = ConcurrentHashMap<Int, R>()
        val completedCounter = AtomicInteger(initialCompletedCount.coerceAtLeast(0))
        val dispatchSeq = AtomicInteger(0)
        val fatalError = AtomicReference<Throwable?>(null)
        val stopNewWork = AtomicBoolean(false)
        val maxWorkers = buildWorkerPoolSize(policy, expectedTotalCount.coerceAtLeast(1))

        supervisorScope {
            val workerJobs = java.util.concurrent.CopyOnWriteArrayList<Job>()
            repeat(maxWorkers) {
                val job = launch {
                    for (task in channel) {
                        if (stopNewWork.get()) return@launch
                        try {
                            val seq = dispatchSeq.getAndIncrement()
                            val (value, winningLane, usedFallback) = executeTaskWithFailover(
                                task = task,
                                dispatchOrder = seq,
                                policy = policy,
                                allowCrossProviderFallback = allowCrossProviderFallback,
                                onFallbackTriggered = onFallbackTriggered,
                                workerCall = workerCall
                            )
                            resultsByIndex[task.index] = value
                            val doneNow = completedCounter.incrementAndGet()
                            onItemCompleted(
                                DualItemCompletion(
                                    index = task.index,
                                    value = value,
                                    lane = winningLane,
                                    usedFallback = usedFallback,
                                    completedCount = doneNow,
                                    totalCount = expectedTotalCount.coerceAtLeast(doneNow)
                                )
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            stopNewWork.set(true)
                            fatalError.compareAndSet(null, t)
                            channel.cancel()
                            val me = currentCoroutineContext()[Job]
                            workerJobs.forEach { if (it !== me) it.cancel() }
                            return@launch
                        }
                    }
                }
                workerJobs.add(job)
            }
        }

        fatalError.get()?.let { throw it }
        return resultsByIndex
    }

    private fun buildWorkerPoolSize(policy: DualRoutingPolicy, taskCount: Int): Int {
        val gemCap = if (geminiAvailable) geminiMaxConcurrency.coerceAtLeast(1) else 0
        val orCap = if (openRouterAvailable) openRouterMaxConcurrency.coerceAtLeast(1) else 0
        val rawPool = when (policy) {
            DualRoutingPolicy.GEMINI_ONLY -> gemCap.coerceAtLeast(1)
            DualRoutingPolicy.OPENROUTER_ONLY -> orCap.coerceAtLeast(1)
            else -> (gemCap + orCap).coerceAtLeast(1)
        }
        return minOf(rawPool, taskCount.coerceAtLeast(1))
    }

    private suspend fun <T, R> executeTaskWithFailover(
        task: DualIndexedTask<T>,
        dispatchOrder: Int,
        policy: DualRoutingPolicy,
        allowCrossProviderFallback: Boolean,
        onFallbackTriggered: (Int, DualProviderLane, DualProviderLane, Throwable) -> Unit,
        workerCall: suspend (DualProviderLane, DualIndexedTask<T>) -> R
    ): Triple<R, DualProviderLane, Boolean> {
        val candidateOrder = buildCandidateLanes(dispatchOrder, policy, allowCrossProviderFallback)
        if (candidateOrder.isEmpty()) {
            throw IllegalStateException("No healthy AI provider lane available for index ${task.index}.")
        }

        val initialLane = candidateOrder.first()
        var currentLaneIdx = 0
        var usedFallback = false
        var lastError: Throwable? = null
        val totalMaxAttempts = maxAttemptsPerTask.coerceAtLeast(candidateOrder.size)

        for (attempt in 0 until totalMaxAttempts) {
            currentCoroutineContext().ensureActive()

            // Re-filter active healthy lanes on each retry
            val healthyCandidates = candidateOrder.filter { isLaneHealthy(it) }
                .ifEmpty { candidateOrder }
            val lane = healthyCandidates[currentLaneIdx % healthyCandidates.size]
            if (lane != initialLane) usedFallback = true

            try {
                val result = runOnLaneWithPermit(lane) {
                    if (perAttemptTimeoutMs > 0L) {
                        withTimeout(perAttemptTimeoutMs) {
                            workerCall(lane, task)
                        }
                    } else {
                        workerCall(lane, task)
                    }
                }
                cooldownUntilByLane.remove(lane)
                return Triple(result, lane, usedFallback)
            } catch (e: TimeoutCancellationException) {
                // withTimeout expired for this attempt — verify outer coroutine wasn't cancelled by user
                currentCoroutineContext().ensureActive()
                lastError = e
                cooldownUntilByLane[lane] = clockMs() + laneCooldownMs
                val nextLane = pickAlternateHealthyLane(lane, healthyCandidates)
                if (nextLane != null) {
                    onFallbackTriggered(task.index, lane, nextLane, e)
                    currentLaneIdx = healthyCandidates.indexOf(nextLane).coerceAtLeast(0)
                    usedFallback = true
                } else if (attempt < totalMaxAttempts - 1) {
                    delayFn(computeBackoffMs(attempt))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                lastError = e
                if (isPermanentAuthOrCreditError(e)) {
                    disabledLanes.add(lane)
                    val nextLane = pickAlternateHealthyLane(lane, candidateOrder)
                    if (nextLane != null) {
                        onFallbackTriggered(task.index, lane, nextLane, e)
                        currentLaneIdx = 0
                        usedFallback = true
                        continue
                    } else {
                        throw e
                    }
                }

                val retryable = isRetryableOrFailoverEligible(e)
                if (isRateLimitOrServerBusy(e)) {
                    cooldownUntilByLane[lane] = clockMs() + laneCooldownMs
                }

                val nextLane = if (allowCrossProviderFallback) {
                    pickAlternateHealthyLane(lane, healthyCandidates)
                } else null

                if (nextLane != null) {
                    onFallbackTriggered(task.index, lane, nextLane, e)
                    currentLaneIdx = healthyCandidates.indexOf(nextLane).coerceAtLeast(0)
                    usedFallback = true
                    // Only sleep before cross-provider hop if the target lane is ALSO cooling down
                    if (isLaneCoolingDown(nextLane) && attempt < totalMaxAttempts - 1) {
                        delayFn(computeBackoffMs(attempt))
                    }
                } else if (retryable && attempt < totalMaxAttempts - 1) {
                    delayFn(computeBackoffMs(attempt))
                } else {
                    throw e
                }
            }
        }

        throw lastError ?: IllegalStateException("Dual-API task ${task.index} failed after $totalMaxAttempts attempts.")
    }

    private fun buildCandidateLanes(
        dispatchOrder: Int,
        policy: DualRoutingPolicy,
        allowCrossProviderFallback: Boolean
    ): List<DualProviderLane> {
        val gemOk = isLaneHealthy(DualProviderLane.GEMINI)
        val orOk = isLaneHealthy(DualProviderLane.OPENROUTER)

        return when (policy) {
            DualRoutingPolicy.GEMINI_ONLY ->
                if (gemOk) listOf(DualProviderLane.GEMINI)
                else if (allowCrossProviderFallback && orOk) listOf(DualProviderLane.OPENROUTER)
                else emptyList()

            DualRoutingPolicy.OPENROUTER_ONLY ->
                if (orOk) listOf(DualProviderLane.OPENROUTER)
                else if (allowCrossProviderFallback && gemOk) listOf(DualProviderLane.GEMINI)
                else emptyList()

            DualRoutingPolicy.GEMINI_PRIMARY_WITH_FALLBACK -> buildList {
                if (gemOk) add(DualProviderLane.GEMINI)
                if (orOk && (allowCrossProviderFallback || !gemOk)) add(DualProviderLane.OPENROUTER)
            }

            DualRoutingPolicy.OPENROUTER_PRIMARY_WITH_FALLBACK -> buildList {
                if (orOk) add(DualProviderLane.OPENROUTER)
                if (gemOk && (allowCrossProviderFallback || !orOk)) add(DualProviderLane.GEMINI)
            }

            DualRoutingPolicy.SPLIT_BOTH -> {
                if (gemOk && orOk) {
                    val gemCool = isLaneCoolingDown(DualProviderLane.GEMINI)
                    val orCool = isLaneCoolingDown(DualProviderLane.OPENROUTER)
                    when {
                        gemCool && !orCool -> listOf(DualProviderLane.OPENROUTER, DualProviderLane.GEMINI)
                        orCool && !gemCool -> listOf(DualProviderLane.GEMINI, DualProviderLane.OPENROUTER)
                        else -> {
                            // Load-aware split weighted by lane capacity & current in-flight count
                            val gemLoadRatio = inFlightGemini.get().toDouble() / geminiMaxConcurrency.coerceAtLeast(1)
                            val orLoadRatio = inFlightOpenRouter.get().toDouble() / openRouterMaxConcurrency.coerceAtLeast(1)
                            val preferGemini = when {
                                gemLoadRatio < orLoadRatio - 0.05 -> true
                                orLoadRatio < gemLoadRatio - 0.05 -> false
                                else -> (dispatchOrder % 2 == 0)
                            }
                            if (preferGemini) {
                                listOf(DualProviderLane.GEMINI, DualProviderLane.OPENROUTER)
                            } else {
                                listOf(DualProviderLane.OPENROUTER, DualProviderLane.GEMINI)
                            }
                        }
                    }
                } else if (gemOk) {
                    listOf(DualProviderLane.GEMINI)
                } else if (orOk) {
                    listOf(DualProviderLane.OPENROUTER)
                } else {
                    emptyList()
                }
            }
        }
    }

    private fun pickAlternateHealthyLane(
        failedLane: DualProviderLane,
        candidates: List<DualProviderLane>
    ): DualProviderLane? = candidates.firstOrNull { it != failedLane && isLaneHealthy(it) }

    private suspend fun <R> runOnLaneWithPermit(
        lane: DualProviderLane,
        block: suspend () -> R
    ): R {
        val (sem, counter) = when (lane) {
            DualProviderLane.GEMINI -> geminiSemaphore to inFlightGemini
            DualProviderLane.OPENROUTER -> openRouterSemaphore to inFlightOpenRouter
        }
        return sem.withPermit {
            counter.incrementAndGet()
            try {
                block()
            } finally {
                counter.decrementAndGet()
            }
        }
    }

    private fun computeBackoffMs(attempt: Int): Long {
        val shift = attempt.coerceIn(0, 4)
        return (initialBackoffMs * (1L shl shift)).coerceAtMost(24_000L)
    }

    companion object {
        const val DEFAULT_GEMINI_CONCURRENCY = 2
        const val DEFAULT_OPENROUTER_FREE_CONCURRENCY = 2
        const val DEFAULT_OPENROUTER_PAID_CONCURRENCY = 3

        /**
         * Classifies an OpenRouter model ID as [OpenRouterModelTier.FREE] or [OpenRouterModelTier.PAID].
         * - `openrouter/free` and `*:free` slugs are always FREE.
         * - Models whose synced OpenRouter pricing has $0 input & $0 output are FREE.
         * - All other valid OpenRouter slugs (Claude Sonnet, Gemini Pro/Flash Paid, GPT, DeepSeek Paid, etc.) are PAID.
         */
        fun classifyOpenRouterTier(
            modelSlug: String?,
            syncedPricing: Map<String, ModelPricing> = emptyMap()
        ): OpenRouterModelTier {
            val clean = modelSlug?.trim().orEmpty()
            if (clean.isEmpty()) return OpenRouterModelTier.FREE
            val lower = clean.lowercase()
            if (lower == "openrouter/free" || lower.endsWith(":free")) {
                return OpenRouterModelTier.FREE
            }
            val priced = syncedPricing[clean] ?: syncedPricing.entries.firstOrNull {
                it.key.equals(clean, ignoreCase = true)
            }?.value
            if (priced != null) {
                return if (priced.inputPerMillionUsd <= 0.0 && priced.outputPerMillionUsd <= 0.0) {
                    OpenRouterModelTier.FREE
                } else {
                    OpenRouterModelTier.PAID
                }
            }
            return OpenRouterModelTier.PAID
        }

        fun recommendedOpenRouterConcurrency(tier: OpenRouterModelTier): Int = when (tier) {
            OpenRouterModelTier.FREE -> DEFAULT_OPENROUTER_FREE_CONCURRENCY
            OpenRouterModelTier.PAID -> DEFAULT_OPENROUTER_PAID_CONCURRENCY
        }

        fun isPermanentAuthOrCreditError(t: Throwable): Boolean {
            if (t is ByokApiException) {
                if (t.httpStatusCode in setOf(401, 402)) return true
                if (t.httpStatusCode == 403) {
                    val lower = (t.message ?: "").lowercase()
                    val isTransient403 = SmartTaskRouter.isRateLimitError(t) ||
                        lower.contains("overloaded") || lower.contains("temporarily")
                    return !isTransient403
                }
                if (t.httpStatusCode == 400 && (t.message ?: "").lowercase().contains("api key")) return true
            }
            return false
        }

        fun isRateLimitOrServerBusy(t: Throwable): Boolean {
            if (t is ByokApiException && t.httpStatusCode in setOf(429, 500, 502, 503, 504)) return true
            if (t is SocketTimeoutException || t is TimeoutCancellationException) return true
            return SmartTaskRouter.isRateLimitError(t)
        }

        fun isModelTimeoutOrServerOverload(t: Throwable): Boolean {
            if (t is SocketTimeoutException || t is TimeoutCancellationException) return true
            if (t is ByokApiException && t.httpStatusCode in setOf(404, 408, 500, 502, 503, 504)) return true
            return false
        }

        fun isRetryableOrFailoverEligible(t: Throwable): Boolean {
            if (isPermanentAuthOrCreditError(t)) return false
            if (isRateLimitOrServerBusy(t)) return true
            if (t is IOException) return true
            if (t is ByokApiException && t.httpStatusCode in setOf(200, 404, 408, 429, 500, 502, 503, 504)) return true
            val msg = (t.message ?: "").lowercase()
            return msg.contains("timeout") || msg.contains("temporarily") ||
                msg.contains("overloaded") || msg.contains("unavailable") || msg.contains("empty response")
        }
    }
}

/**
 * Thread-safe multi-key rotation & per-key cooldown pool for user-supplied Google Gemini API keys (up to 4 keys).
 *
 * - Distributes concurrent requests across all healthy keys using least-loaded + round-robin selection.
 * - If key #k hits HTTP `429` / `503` / timeout, puts ONLY key #k into a temporary cooldown and immediately
 *   rotates the call to the next healthy Gemini key in the pool with zero stall.
 * - If key #k returns HTTP `401` / `403` (invalid key), disables only key #k for this pool while remaining
 *   valid keys continue uninterrupted.
 */
class GeminiKeyPool(
    keys: List<String>,
    private val keyCooldownMs: Long = 15_000L,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private val normalizedKeys: List<String> = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    private val inFlight = Array(normalizedKeys.size) { AtomicInteger(0) }
    private val cooldownUntilMs = ConcurrentHashMap<Int, Long>()
    private val modelCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val disabledSlots = ConcurrentHashMap.newKeySet<Int>()
    private val rrCursor = AtomicInteger(0)

    val size: Int get() = normalizedKeys.size

    private fun slotModelKey(slot: Int, modelId: String): String = "$slot|${modelId.lowercase()}"

    fun isSlotDisabled(slot: Int): Boolean = slot in disabledSlots

    fun isSlotCoolingDown(slot: Int): Boolean {
        val until = cooldownUntilMs[slot] ?: return false
        return clockMs() < until
    }

    fun isSlotModelCoolingDown(slot: Int, modelId: String): Boolean {
        val until = modelCooldownUntilMs[slotModelKey(slot, modelId)] ?: return false
        return clockMs() < until
    }

    /**
     * Key × Model Free Quota Matrix: tries all healthy non-disabled key slots for `models[0]`
     * first (least in-flight + round-robin). If EVERY key hits `429`/`503`/timeout on `models[0]`,
     * drops down the ladder to `models[1]` (e.g., `gemini-3.5-flash-lite`) across those SAME keys —
     * unlocking separate Google AI Studio free RPM/RPD quota buckets with zero extra cost.
     */
    suspend fun <R> executeWithModelLadder(
        models: List<String>,
        onKeyOrModelRotated: (slot: Int, modelId: String, error: Throwable) -> Unit = { _, _, _ -> },
        block: suspend (apiKey: String, slotIndex: Int, modelId: String) -> R
    ): R {
        require(normalizedKeys.isNotEmpty()) { "GeminiKeyPool has no API keys configured." }
        val distinctModels = models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(distinctModels.isNotEmpty()) { "Model ladder must contain at least one model ID." }

        val attemptedPairs = mutableSetOf<String>()
        var lastError: Throwable? = null

        suspend fun attemptPair(slot: Int, modelId: String): R? {
            val pairKey = slotModelKey(slot, modelId)
            attemptedPairs.add(pairKey)
            inFlight[slot].incrementAndGet()
            try {
                val res = block(normalizedKeys[slot], slot, modelId)
                modelCooldownUntilMs.remove(pairKey)
                cooldownUntilMs.remove(slot)
                return res
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                lastError = e
                onKeyOrModelRotated(slot, modelId, e)
                if (DualApiOrchestrator.isPermanentAuthOrCreditError(e)) {
                    disabledSlots.add(slot)
                    return null
                }
                if (DualApiOrchestrator.isModelTimeoutOrServerOverload(e)) {
                    // Model/server-wide stall or timeout: mark this model cooling down across all slots
                    // so we immediately drop to the next faster model (e.g. Flash-Lite) instead of waiting 4x timeout!
                    val coolUntil = clockMs() + keyCooldownMs
                    for (s in normalizedKeys.indices) {
                        modelCooldownUntilMs[slotModelKey(s, modelId)] = coolUntil
                    }
                    return null
                }
                if (DualApiOrchestrator.isRateLimitOrServerBusy(e)) {
                    modelCooldownUntilMs[pairKey] = clockMs() + keyCooldownMs
                    return null
                }
                throw e
            } finally {
                inFlight[slot].decrementAndGet()
            }
        }

        // Pass 1: healthy (non-disabled, non-cooling) pairs ordered by model priority then least-loaded key
        for (modelId in distinctModels) {
            while (true) {
                currentCoroutineContext().ensureActive()
                val start = Math.floorMod(rrCursor.getAndIncrement(), normalizedKeys.size)
                var bestSlot = -1
                var bestLoad = Int.MAX_VALUE
                for (offset in normalizedKeys.indices) {
                    val slot = (start + offset) % normalizedKeys.size
                    if (slot in disabledSlots) continue
                    if (isSlotCoolingDown(slot)) continue
                    val pairKey = slotModelKey(slot, modelId)
                    if (pairKey in attemptedPairs) continue
                    if (isSlotModelCoolingDown(slot, modelId)) continue
                    val load = inFlight[slot].get()
                    if (load < bestLoad) {
                        bestLoad = load
                        bestSlot = slot
                    }
                }
                if (bestSlot < 0) break
                attemptPair(bestSlot, modelId)?.let { return it }
            }
        }

        // Pass 2: if every healthy pair was already cooling down, try soonest-expiring cooling pair
        var bestCoolingSlot = -1
        var bestCoolingModel: String? = null
        var earliestEnd = Long.MAX_VALUE
        for (modelId in distinctModels) {
            for (slot in normalizedKeys.indices) {
                if (slot in disabledSlots) continue
                val pairKey = slotModelKey(slot, modelId)
                if (pairKey in attemptedPairs) continue
                val endAt = modelCooldownUntilMs[pairKey] ?: Long.MAX_VALUE
                if (endAt < earliestEnd) {
                    earliestEnd = endAt
                    bestCoolingSlot = slot
                    bestCoolingModel = modelId
                }
            }
        }
        if (bestCoolingSlot >= 0 && bestCoolingModel != null) {
            attemptPair(bestCoolingSlot, bestCoolingModel)?.let { return it }
        }

        throw lastError ?: IllegalStateException(
            "All ${normalizedKeys.size} Gemini API keys across ${distinctModels.size} models failed or hit rate limit."
        )
    }

    /**
     * Picks the best available key slot:
     * 1. Prefers non-disabled, non-cooling-down keys with lowest active in-flight count (round-robin tie-break).
     * 2. If all non-disabled keys are cooling down, picks the one whose cooldown expires soonest.
     */
    internal fun pickNextSlot(excludedSlots: Set<Int> = emptySet()): Int {
        if (normalizedKeys.isEmpty()) return -1
        val start = Math.floorMod(rrCursor.getAndIncrement(), normalizedKeys.size)
        var bestHealthy = -1
        var bestHealthyLoad = Int.MAX_VALUE
        var bestCooling = -1
        var earliestCooldownEnd = Long.MAX_VALUE

        for (offset in normalizedKeys.indices) {
            val idx = (start + offset) % normalizedKeys.size
            if (idx in excludedSlots || idx in disabledSlots) continue
            val cooling = isSlotCoolingDown(idx)
            if (!cooling) {
                val load = inFlight[idx].get()
                if (load < bestHealthyLoad) {
                    bestHealthyLoad = load
                    bestHealthy = idx
                }
            } else {
                val endAt = cooldownUntilMs[idx] ?: Long.MAX_VALUE
                if (endAt < earliestCooldownEnd) {
                    earliestCooldownEnd = endAt
                    bestCooling = idx
                }
            }
        }
        return if (bestHealthy >= 0) bestHealthy else bestCooling
    }

    /**
     * Runs [block] using the best key in the pool, automatically rotating to another healthy Gemini key
     * in the pool on `429` or single-key `401/403` (and optionally `503`/timeout when [rotateOnTimeoutOrServerError] is true).
     * Set [rotateOnTimeoutOrServerError] = false when an outer model router (`SmartTaskRouter`) will immediately
     * fail over to a faster model (e.g. `gemini-3.5-flash-lite`), avoiding `4 keys × timeout` multiplication!
     */
    suspend fun <R> executeWithRotation(
        rotateOnTimeoutOrServerError: Boolean = true,
        onKeyRotated: (fromSlot: Int, toSlot: Int, error: Throwable) -> Unit = { _, _, _ -> },
        block: suspend (apiKey: String, slotIndex: Int) -> R
    ): R {
        require(normalizedKeys.isNotEmpty()) { "GeminiKeyPool has no API keys configured." }
        val triedThisCall = mutableSetOf<Int>()
        var lastError: Throwable? = null
        var prevSlot = -1

        while (triedThisCall.size < normalizedKeys.size) {
            currentCoroutineContext().ensureActive()
            val slot = pickNextSlot(excludedSlots = triedThisCall)
            if (slot < 0) break
            if (prevSlot >= 0 && lastError != null) {
                onKeyRotated(prevSlot, slot, lastError)
            }
            triedThisCall.add(slot)
            prevSlot = slot

            inFlight[slot].incrementAndGet()
            try {
                val result = block(normalizedKeys[slot], slot)
                cooldownUntilMs.remove(slot)
                return result
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                lastError = e
                if (DualApiOrchestrator.isPermanentAuthOrCreditError(e)) {
                    disabledSlots.add(slot)
                    continue
                }
                if (!rotateOnTimeoutOrServerError && DualApiOrchestrator.isModelTimeoutOrServerOverload(e)) {
                    throw e
                }
                if (DualApiOrchestrator.isRateLimitOrServerBusy(e)) {
                    cooldownUntilMs[slot] = clockMs() + keyCooldownMs
                    continue
                }
                throw e
            } finally {
                inFlight[slot].decrementAndGet()
            }
        }
        throw lastError ?: IllegalStateException("All ${normalizedKeys.size} Gemini API keys in pool failed or hit rate limit.")
    }
}
