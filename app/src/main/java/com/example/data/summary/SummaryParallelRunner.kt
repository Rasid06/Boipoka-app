package com.example.data.summary

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs [task] for every index in [indices] with adaptive concurrency.
 *
 * - [primeFirst] = true runs the FIRST index completely on its own before any other index starts.
 *   (Cache-priming flow for Pass 2: chapter 1 warms the provider's prompt cache, then chapters
 *   2..N run in parallel and capture the cached-input discount.)
 * - The remaining indices are dispatched in ascending order through at most
 *   [Pass1AdaptiveConcurrency.currentConcurrency] concurrent workers; the controller can shrink
 *   (e.g. after a 429) or grow (after consecutive successes) while the run is in flight.
 * - A failure never cancels siblings that are already running (they finish and keep their results),
 *   but no NEW work is started after the first failure. The first failure is returned.
 * - User cancellation is always propagated as [CancellationException].
 *
 * @return the first non-cancellation failure, or null when every task succeeded.
 */
internal suspend fun runAdaptiveParallel(
    indices: List<Int>,
    controller: Pass1AdaptiveConcurrency,
    primeFirst: Boolean,
    task: suspend (Int) -> Unit
): Throwable? {
    if (indices.isEmpty()) return null
    val firstFailure = AtomicReference<Throwable?>(null)

    var rest = indices
    if (primeFirst) {
        try {
            task(indices.first())
            controller.recordSuccess()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            controller.recordRateLimitOrFailure()
            return t
        }
        rest = indices.drop(1)
    }
    if (rest.isEmpty()) return null

    val nextIndex = AtomicInteger(0)
    val active = AtomicInteger(0)

    supervisorScope {
        repeat(controller.maxConcurrency.coerceAtLeast(1)) {
            launch {
                while (firstFailure.get() == null) {
                    // Wait for a free slot under the CURRENT (adaptive) concurrency.
                    var acquired = false
                    while (!acquired) {
                        if (firstFailure.get() != null) return@launch
                        val cur = active.get()
                        if (cur < controller.currentConcurrency && active.compareAndSet(cur, cur + 1)) {
                            acquired = true
                        } else {
                            delay(SLOT_POLL_MS)
                        }
                    }
                    val pos = nextIndex.getAndIncrement()
                    if (pos >= rest.size) {
                        active.decrementAndGet()
                        return@launch
                    }
                    try {
                        task(rest[pos])
                        controller.recordSuccess()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        controller.recordRateLimitOrFailure()
                        firstFailure.compareAndSet(null, t)
                    } finally {
                        active.decrementAndGet()
                    }
                }
            }
        }
    }
    return firstFailure.get()
}

private const val SLOT_POLL_MS = 60L
