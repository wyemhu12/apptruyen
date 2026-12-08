package com.personal.apptruyen.ui.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LazyScrollHelpersTest {
    @Test
    fun `TC-01 unmeasured Frame-0 lazy layout must not trigger loadMore`() {
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = null,
                totalItemsCount = 0,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = true,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = 0,
                totalItemsCount = 0,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = true,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = null,
                totalItemsCount = 20,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = true,
            ),
        )
    }

    @Test
    fun `TC-02 measured lazy layout triggers loadMore only within threshold and when idle`() {
        assertTrue(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = 16,
                totalItemsCount = 20,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = true,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = 15,
                totalItemsCount = 20,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = true,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = 5,
                totalItemsCount = 20,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = true,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = 19,
                totalItemsCount = 20,
                prefetchDistance = 4,
                isLoading = true,
                isLoadingMore = false,
                canLoadMore = true,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = 19,
                totalItemsCount = 20,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = true,
                canLoadMore = true,
            ),
        )
        assertFalse(
            shouldTriggerLoadMore(
                lastVisibleItemIndex = 19,
                totalItemsCount = 20,
                prefetchDistance = 4,
                isLoading = false,
                isLoadingMore = false,
                canLoadMore = false,
            ),
        )
    }

    @Test
    fun `BoundedAnimatedKeyStore enforces LRU cap refreshes recency and round-trips snapshot`() {
        val store = BoundedAnimatedKeyStore(maxEntries = 3)
        store.markAnimated("k1")
        store.markAnimated("k2")
        store.markAnimated("k3")
        // Refresh k1 so k2 becomes the oldest key
        store.markAnimated("k1")
        store.markAnimated("k4")

        assertEquals(3, store.size)
        assertFalse(store.contains("k2"))
        assertTrue(store.contains("k1"))
        assertTrue(store.contains("k3"))
        assertTrue(store.contains("k4"))

        val restored = BoundedAnimatedKeyStore(maxEntries = 3, initialKeys = store.snapshot())
        assertEquals(listOf("k3", "k1", "k4"), restored.snapshot())
    }
}
