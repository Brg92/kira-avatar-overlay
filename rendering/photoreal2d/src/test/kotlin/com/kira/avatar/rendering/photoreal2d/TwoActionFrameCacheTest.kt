package com.kira.avatar.rendering.photoreal2d

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TwoActionFrameCacheTest {

    @Test
    fun cache_enforcesTwoActionMaximumAndClearsOnDemand() = runTest {
        val cache = TwoActionFrameCache<String>(maxActions = 2)

        cache.getOrLoad("idle", 200, 200) { listOf("idle_1") }
        cache.getOrLoad("walk", 200, 200) { listOf("walk_1") }
        assertThat(cache.cachedActionKeys()).containsExactly("idle", "walk")

        cache.getOrLoad("tap_reaction", 200, 200) { listOf("tap_1") }
        assertThat(cache.cachedActionKeys()).hasSize(2)
        assertThat(cache.cachedActionKeys()).containsExactly("walk", "tap_reaction")

        cache.retainOnly(setOf("tap_reaction"))
        assertThat(cache.cachedActionKeys()).containsExactly("tap_reaction")

        cache.clear()
        assertThat(cache.cachedActionKeys()).isEmpty()
    }

    @Test
    fun cache_reloadsWhenTargetDimensionsChange() = runTest {
        val cache = TwoActionFrameCache<String>()
        val loaderCalls = AtomicInteger(0)

        val small = cache.getOrLoad("idle", 150, 150) {
            loaderCalls.incrementAndGet()
            listOf("small")
        }
        val same = cache.getOrLoad("idle", 150, 150) {
            loaderCalls.incrementAndGet()
            listOf("should_not_run")
        }
        val large = cache.getOrLoad("idle", 300, 300) {
            loaderCalls.incrementAndGet()
            listOf("large")
        }

        assertThat(small).containsExactly("small")
        assertThat(same).containsExactly("small")
        assertThat(large).containsExactly("large")
        assertThat(loaderCalls.get()).isEqualTo(2)
    }

    @Test
    fun cache_deduplicatesConcurrentLoadsForSameKeyAndSize() = runTest {
        val cache = TwoActionFrameCache<String>()
        val loaderCalls = AtomicInteger(0)

        val results = listOf(
            async {
                cache.getOrLoad("walk", 200, 200) {
                    loaderCalls.incrementAndGet()
                    delay(50)
                    listOf("walk_frame")
                }
            },
            async {
                cache.getOrLoad("walk", 200, 200) {
                    loaderCalls.incrementAndGet()
                    delay(50)
                    listOf("walk_frame")
                }
            },
        ).awaitAll()

        assertThat(loaderCalls.get()).isEqualTo(1)
        assertThat(results[0]).containsExactly("walk_frame")
        assertThat(results[1]).containsExactly("walk_frame")
    }

    @Test
    fun cache_recoversWhenLeaderIsCancelledWhileWaiterIsActive() = runTest {
        val cache = TwoActionFrameCache<String>()
        val leaderStarted = CompletableDeferred<Unit>()
        val loaderCalls = AtomicInteger(0)

        val leader = launch {
            cache.getOrLoad("get_up", 200, 200) {
                loaderCalls.incrementAndGet()
                leaderStarted.complete(Unit)
                delay(500)
                listOf("should_be_cancelled")
            }
        }
        leaderStarted.await()

        val waiter = async {
            cache.getOrLoad("get_up", 200, 200) {
                loaderCalls.incrementAndGet()
                listOf("get_up_1", "get_up_2")
            }
        }
        testScheduler.runCurrent()
        leader.cancel()

        val result = waiter.await()
        assertThat(result).containsExactly("get_up_1", "get_up_2").inOrder()
        assertThat(loaderCalls.get()).isEqualTo(2)
    }
}
