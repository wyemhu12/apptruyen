package com.personal.apptruyen.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Pure pagination trigger check for lazy lists/grids.
 * Guarding `totalItemsCount <= 0` and `lastVisibleItemIndex == null` prevents Frame-0
 * false-positive `loadMore()` triggers when returning via Back before first measure.
 */
internal fun shouldTriggerLoadMore(
    lastVisibleItemIndex: Int?,
    totalItemsCount: Int,
    prefetchDistance: Int,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    canLoadMore: Boolean,
): Boolean {
    if (totalItemsCount <= 0 || lastVisibleItemIndex == null) return false
    if (isLoading || isLoadingMore || !canLoadMore) return false
    return lastVisibleItemIndex >= totalItemsCount - prefetchDistance
}

/**
 * Bounded insertion-ordered store of already-animated item keys, saveable across Back navigation
 * without risking Android Bundle size overflow on deep infinite scroll.
 */
@Stable
internal class BoundedAnimatedKeyStore(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    initialKeys: Collection<String> = emptyList(),
) {
    private val keys = LinkedHashSet<String>()

    init {
        initialKeys.forEach { markAnimated(it) }
    }

    fun contains(key: String): Boolean = key in keys

    fun markAnimated(key: String) {
        if (keys.contains(key)) {
            keys.remove(key)
        }
        keys.add(key)
        while (keys.size > maxEntries) {
            val oldest = keys.iterator().next()
            keys.remove(oldest)
        }
    }

    fun snapshot(): ArrayList<String> = ArrayList(keys)

    val size: Int
        get() = keys.size

    companion object {
        const val DEFAULT_MAX_ENTRIES = 120

        val Saver: Saver<BoundedAnimatedKeyStore, ArrayList<String>> =
            Saver(
                save = { it.snapshot() },
                restore = { BoundedAnimatedKeyStore(initialKeys = it) },
            )
    }
}

@Composable
internal fun rememberBoundedAnimatedKeys(): BoundedAnimatedKeyStore =
    rememberSaveable(saver = BoundedAnimatedKeyStore.Saver) {
        BoundedAnimatedKeyStore()
    }

/**
 * Height-preserving GPU-only fade-in wrapper for lazy list/grid cards.
 * Unlike `AnimatedVisibility(visible = false)`, this always measures [content] at its full
 * layout size on Frame 1 so `LazyListState` / `LazyGridState` never collapses or jumps upward
 * when restoring scroll position after Back navigation.
 */
@Composable
internal fun FadeInListItem(
    itemKey: String,
    animatedKeys: BoundedAnimatedKeyStore,
    modifier: Modifier = Modifier,
    durationMillis: Int = 220,
    delayMillis: Int = 0,
    content: @Composable () -> Unit,
) {
    val alreadyAnimated = remember(itemKey) { animatedKeys.contains(itemKey) }
    val alphaAnim = remember(itemKey) { Animatable(if (alreadyAnimated) 1f else 0f) }

    LaunchedEffect(itemKey) {
        if (!alreadyAnimated) {
            animatedKeys.markAnimated(itemKey)
            alphaAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMillis, delayMillis = delayMillis),
            )
        } else {
            animatedKeys.markAnimated(itemKey)
        }
    }

    Box(
        modifier =
            modifier.graphicsLayer {
                alpha = alphaAnim.value
            },
    ) {
        content()
    }
}
