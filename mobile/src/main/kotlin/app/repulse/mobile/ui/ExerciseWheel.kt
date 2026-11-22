package app.repulse.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.repulse.core.model.Exercise
import app.repulse.core.model.ExerciseId
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ROW = 44.dp
private const val VISIBLE = 5

/**
 * A scroll wheel of exercises, like the workout picker in Apple's Fitness app. The row that
 * settles in the middle band is chosen; tapping a row scrolls it there. Nothing is chosen
 * until the user scrolls or taps, so opening the wheel never adds an exercise by itself.
 */
@Composable
fun ExerciseWheel(items: List<Exercise>, selectedId: ExerciseId?, onSelect: (Exercise) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val start = items.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(state, SnapPosition.Center)
    val currentItems by rememberUpdatedState(items)
    val currentSelected by rememberUpdatedState(selectedId)
    val currentOnSelect by rememberUpdatedState(onSelect)

    val centered by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index ?: start
        }
    }

    // Choose the row that settles in the middle (skipping the starting position).
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress to centered }
            .filter { !it.first }
            .map { it.second }
            .distinctUntilChanged()
            .drop(1)
            .collect { index ->
                val e = currentItems.getOrNull(index) ?: return@collect
                if (e.id != currentSelected) currentOnSelect(e)
            }
    }
    // A light tick each time a new row crosses the middle band while the wheel moves, like a
    // picker's detents. Programmatic jumps when the wheel first appears don't tick.
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state) {
        snapshotFlow { centered }
            .distinctUntilChanged()
            .drop(1)
            .filter { state.isScrollInProgress }
            .collect { haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    }
    // Follow a choice made elsewhere (routine order, another view).
    LaunchedEffect(selectedId) {
        val index = items.indexOfFirst { it.id == selectedId }
        if (index >= 0 && index != centered && !state.isScrollInProgress) state.animateScrollToItem(index)
    }

    Box(modifier.fillMaxWidth().height(ROW * VISIBLE), contentAlignment = Alignment.Center) {
        // The selection band.
        Box(Modifier.fillMaxWidth().height(ROW).clip(MaterialTheme.shapes.medium).background(scheme.surfaceContainerHighest))
        LazyColumn(
            state = state,
            flingBehavior = fling,
            contentPadding = PaddingValues(vertical = ROW * (VISIBLE / 2)),
            modifier = Modifier.fillMaxWidth().height(ROW * VISIBLE),
        ) {
            itemsIndexed(items, key = { _, e -> e.id.value }) { index, e ->
                val distance = abs(index - centered)
                val isCenter = distance == 0
                Text(
                    e.name,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = if (isCenter) 20.sp else 16.sp,
                    fontWeight = if (isCenter) FontWeight.SemiBold else FontWeight.Normal,
                    color = scheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ROW)
                        .alpha(when (distance) { 0 -> 1f; 1 -> .6f; else -> .3f })
                        .semantics { selected = e.id == selectedId }
                        .clickable(role = Role.Button) {
                            if (index == centered) { if (e.id != selectedId) currentOnSelect(e) }
                            else scope.launch { state.animateScrollToItem(index) }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}
