# Modern Navigation Pill & Popup Swipe-to-Dismiss Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 
1. Simplify the bottom navigation pill animations by replacing per-item expanding text labels with a single sliding background fill that glides smoothly to the tapped icon.
2. Reflect Android 14/15 predictive back gestures in real time by interpolating the fill position toward the previous destination.
3. Allow the item preview popup card to be dismissed by swiping it to any side (left, right, up, down) with natural physics, removing reliance on tapping the small 'X' button.

**Architecture:**
1. Pure calculation helpers:
   - `NavPillHelper`: Computes indicator offsets and interpolates between destinations during predictive back swipe gestures.
   - `PopupSwipeHelper`: Calculates drag thresholds, dismiss target vectors, and interactive drag opacity/rotation for the popup card.
2. Refactored portrait `TreemapNavPill.kt`:
   - Uses a stable, fixed-pitch icon slot layout with a sliding `secondaryContainer` indicator `Box` that transitions via spring animations during taps and follows gesture progress during predictive back.
3. Enhanced gesture and back handling in `MainActivity.kt`:
   - Adds `PredictiveBackHandler` for screen navigation (when on `EXPLORER`, `TYPES`, `DISCOVER`) to feed progress into the nav pill state.
   - Adds multi-directional drag detection on the item preview popup card (`Animatable<Offset, AnimationVector2D>`) that dismisses when swiped past threshold in any direction.

**Tech Stack:** Kotlin, Jetpack Compose, Material Design 3, AndroidX Activity Compose (`PredictiveBackHandler`), Compose Foundation Gestures (`detectDragGestures`), JUnit 4.

**Spec:** User request:
- "the bottom pill animation has to be made simpler for that switching. and implement predictive back to reflect in the bottom pill also. i want the fill bg to move to the icon whose screen has been tapped to open."
- "the item preview popup has to be dismissed by swiping it at any side. cuz its kinda hard to tap the x button in it plan for this also."

---

## Global Constraints

1. Keep Material Design 3 tokens (`secondaryContainer`, `onSecondaryContainer`, `surfaceContainer`, `onSurfaceVariant`, `Color(0xFF14161F)`) and pill container elevations intact.
2. Preserve pill height (42.dp active items, container padding) and tap target accessibility (minimum 48.dp hit target per destination).
3. Zero layout jitter: navigation pill outer width must remain stable across tab switches rather than expanding/contracting horizontally.
4. Seamless fallback: on Android 13 and below or when predictive back gestures are not active, tap navigation must animate smoothly without any lag.
5. Non-conflicting popup gestures: swipe-to-dismiss drag detection must only attach to the popup card itself so it does not interfere with the treemap pinch/zoom canvas or action buttons.

---

## File Structure

```
app/src/main/java/com/kd/anddirstat/
├── ui/components/
│   ├── NavPillHelper.kt               # Offset calculation and gesture interpolation helpers
│   ├── PopupSwipeHelper.kt            # Popup swipe dismiss math, threshold & vector calculations
│   └── TreemapNavPill.kt              # Sliding fill background indicator and fixed slot layout
└── MainActivity.kt                    # PredictiveBackHandler & swipe-to-dismiss gesture on popup

app/src/test/java/com/kd/anddirstat/ui/
├── NavPillHelperTest.kt               # Unit tests for indicator offset and gesture interpolation
└── PopupSwipeHelperTest.kt            # Unit tests for popup swipe dismiss logic and target vectors
```

---

## Sequential Implementation Tasks

### Task 1: Navigation Offset & Gesture Helper (`NavPillHelper`)

**Files:**
- Create: `app/src/main/java/com/kd/anddirstat/ui/components/NavPillHelper.kt`
- Create: `app/src/test/java/com/kd/anddirstat/ui/NavPillHelperTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  object NavPillHelper {
      fun getDestinationIndex(destination: String): Int
      fun calculateEffectiveIndex(
          currentIndex: Int,
          targetIndex: Int = 0,
          predictiveBackProgress: Float = 0f,
          isPredictiveBackActive: Boolean = false
      ): Float
      fun calculateIndicatorOffsetPx(
          effectiveIndex: Float,
          slotPitchPx: Float
      ): Float
  }
  ```

- [ ] **Step 1: Write failing unit test for `NavPillHelperTest`**

Create `app/src/test/java/com/kd/anddirstat/ui/NavPillHelperTest.kt`:
```kotlin
package com.kd.anddirstat.ui

import com.kd.anddirstat.ui.components.NavPillHelper
import com.kd.anddirstat.ui.navigation.AppDestinations
import org.junit.Assert.assertEquals
import org.junit.Test

class NavPillHelperTest {

    @Test
    fun testDestinationIndices() {
        assertEquals(0, NavPillHelper.getDestinationIndex(AppDestinations.TREE))
        assertEquals(1, NavPillHelper.getDestinationIndex(AppDestinations.EXPLORER))
        assertEquals(2, NavPillHelper.getDestinationIndex(AppDestinations.TYPES))
        assertEquals(3, NavPillHelper.getDestinationIndex(AppDestinations.DISCOVER))
        assertEquals(0, NavPillHelper.getDestinationIndex("unknown"))
    }

    @Test
    fun testEffectiveIndexWhenInactive() {
        val effective = NavPillHelper.calculateEffectiveIndex(
            currentIndex = 2,
            targetIndex = 0,
            predictiveBackProgress = 0.5f,
            isPredictiveBackActive = false
        )
        assertEquals(2.0f, effective, 0.001f)
    }

    @Test
    fun testEffectiveIndexWhenPredictiveBackActive() {
        // Halfway gesture from Explorer (index 1) to Tree (index 0)
        val halfway = NavPillHelper.calculateEffectiveIndex(
            currentIndex = 1,
            targetIndex = 0,
            predictiveBackProgress = 0.5f,
            isPredictiveBackActive = true
        )
        assertEquals(0.5f, halfway, 0.001f)

        // Fully completed gesture progress
        val completed = NavPillHelper.calculateEffectiveIndex(
            currentIndex = 1,
            targetIndex = 0,
            predictiveBackProgress = 1.0f,
            isPredictiveBackActive = true
        )
        assertEquals(0.0f, completed, 0.001f)
    }

    @Test
    fun testOffsetPxCalculation() {
        val slotPitchPx = 100f
        val offset = NavPillHelper.calculateIndicatorOffsetPx(effectiveIndex = 1.5f, slotPitchPx = slotPitchPx)
        assertEquals(150f, offset, 0.001f)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.ui.NavPillHelperTest`
Expected: FAIL with compilation error (`Unresolved reference: NavPillHelper`).

- [ ] **Step 3: Implement `NavPillHelper.kt`**

Create `app/src/main/java/com/kd/anddirstat/ui/components/NavPillHelper.kt`:
```kotlin
package com.kd.anddirstat.ui.components

import com.kd.anddirstat.ui.navigation.AppDestinations

object NavPillHelper {

    fun getDestinationIndex(destination: String): Int {
        return when (destination) {
            AppDestinations.TREE -> 0
            AppDestinations.EXPLORER -> 1
            AppDestinations.TYPES -> 2
            AppDestinations.DISCOVER -> 3
            else -> 0
        }
    }

    fun calculateEffectiveIndex(
        currentIndex: Int,
        targetIndex: Int = 0,
        predictiveBackProgress: Float = 0f,
        isPredictiveBackActive: Boolean = false
    ): Float {
        return if (isPredictiveBackActive) {
            val clampedProgress = predictiveBackProgress.coerceIn(0f, 1f)
            currentIndex + (targetIndex - currentIndex) * clampedProgress
        } else {
            currentIndex.toFloat()
        }
    }

    fun calculateIndicatorOffsetPx(
        effectiveIndex: Float,
        slotPitchPx: Float
    ): Float {
        return effectiveIndex * slotPitchPx
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.ui.NavPillHelperTest`
Expected: PASS (4/4 tests successful).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/ui/components/NavPillHelper.kt app/src/test/java/com/kd/anddirstat/ui/NavPillHelperTest.kt
git commit -m "feat(nav): add NavPillHelper for indicator offset and predictive back interpolation"
```

---

### Task 2: Sliding Background Fill in `TreemapNavPill`

**Files:**
- Modify: `app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavPill.kt:250-503`

**Interfaces:**
- Consumes:
  ```kotlin
  predictiveBackProgress: Float = 0f,
  isPredictiveBackActive: Boolean = false,
  predictiveBackTargetDestination: String = AppDestinations.TREE
  ```
- Renders: A single `secondaryContainer` sliding indicator behind fixed-width icon buttons, eliminating per-button width shifting and color flashing.

- [ ] **Step 1: Add predictive back parameters to `TreemapNavPill` signature**

In `app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavPill.kt`:
Update `TreemapNavPill` parameters to include:
```kotlin
predictiveBackProgress: Float = 0f,
isPredictiveBackActive: Boolean = false,
predictiveBackTargetDestination: String = AppDestinations.TREE,
```

- [ ] **Step 2: Replace expanding text Row with sliding indicator Box layout**

In `TreemapNavPill.kt`, replace the navigation items Row (lines ~418-498) with:
```kotlin
val density = LocalDensity.current
val slotWidth = 48.dp
val slotHeight = 42.dp
val slotSpacing = 4.dp
val slotPitchPx = with(density) { (slotWidth + slotSpacing).toPx() }

val targetIndex = remember(currentDestination) {
    NavPillHelper.getDestinationIndex(currentDestination)
}
val backTargetIndex = remember(predictiveBackTargetDestination) {
    NavPillHelper.getDestinationIndex(predictiveBackTargetDestination)
}

val effectiveTargetIndex = remember(targetIndex, backTargetIndex, predictiveBackProgress, isPredictiveBackActive) {
    NavPillHelper.calculateEffectiveIndex(
        currentIndex = targetIndex,
        targetIndex = backTargetIndex,
        predictiveBackProgress = predictiveBackProgress,
        isPredictiveBackActive = isPredictiveBackActive
    )
}

val animatedIndicatorIndex by animateFloatAsState(
    targetValue = effectiveTargetIndex,
    animationSpec = if (isPredictiveBackActive) {
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
    } else {
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    },
    label = "navIndicatorOffset"
)

Box(
    modifier = Modifier.padding(horizontal = 4.dp),
    contentAlignment = Alignment.CenterStart
) {
    // Single sliding fill background indicator
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (animatedIndicatorIndex * slotPitchPx).roundToInt(),
                    y = 0
                )
            }
            .size(width = slotWidth, height = slotHeight)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
    )

    // Fixed-pitch navigation icons
    Row(
        horizontalArrangement = Arrangement.spacedBy(slotSpacing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NAV_ITEMS.forEachIndexed { index, item ->
            val isSelected = currentDestination == item.destination
            val animTint by animateColorAsState(
                targetValue = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label = "iconTint"
            )

            AppTooltip(text = item.label) {
                Box(
                    modifier = Modifier
                        .size(width = slotWidth, height = slotHeight)
                        .clip(CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNavigate(item.destination)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    MaterialSymbol(
                        name = item.icon,
                        active = isSelected,
                        size = 24.dp,
                        tint = animTint
                    )
                }
            }
        }
    }
}
```

- [ ] **Step 3: Verify compilation of `TreemapNavPill`**

Run: `./gradlew compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavPill.kt
git commit -m "feat(ui): implement sliding background fill in TreemapNavPill"
```

---

### Task 3: Predictive Back Navigation Handling in `MainActivity`

**Files:**
- Modify: `app/src/main/java/com/kd/anddirstat/MainActivity.kt:400-440,685-725`

**Interfaces:**
- Intercepts back swipe gesture when on non-root screens (`currentRoute != AppDestinations.TREE`).
- Collects `BackEventCompat.progress` and updates `predictiveBackProgress: Float` and `isPredictiveBackActive: Boolean`.
- On completion: pops back stack via `navController.popBackStack()`.
- On cancellation: resets progress and sets `isPredictiveBackActive = false`.
- Passes progress and active state to `TreemapNavPill`.

- [ ] **Step 1: Add predictive back state variables in `MainActivity.kt`**

In `MainActivity.kt`:
```kotlin
var isPredictiveBackActive by remember { mutableStateOf(false) }
var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
```

- [ ] **Step 2: Add `PredictiveBackHandler` for destination navigation**

Below existing predictive back handlers (~lines 410-415) in `MainActivity.kt`:
```kotlin
val canPredictiveBackNavigate = currentRoute != AppDestinations.TREE &&
    selectedNode == null &&
    selectedTreeNodes.isEmpty() &&
    !isDiscoverSearchActive &&
    discoverSearchQuery.isEmpty()

PredictiveBackHandler(enabled = canPredictiveBackNavigate) { progress ->
    try {
        isPredictiveBackActive = true
        progress.collect { backEvent ->
            predictiveBackProgress = backEvent.progress
        }
        // Gesture committed by user
        isPredictiveBackActive = false
        predictiveBackProgress = 0f
        navController.popBackStack()
    } catch (_: CancellationException) {
        // Gesture cancelled by user
        isPredictiveBackActive = false
        predictiveBackProgress = 0f
    }
}
```

- [ ] **Step 3: Pass predictive back state to `TreemapNavPill` callsite**

In `MainActivity.kt` at line ~697:
```kotlin
TreemapNavPill(
    isLandscape = false,
    currentDestination = currentRoute,
    onBack = { navController.popBackStack() },
    predictiveBackProgress = predictiveBackProgress,
    isPredictiveBackActive = isPredictiveBackActive,
    predictiveBackTargetDestination = AppDestinations.TREE,
    stagedQueueCount = stagedCleanupQueue.size,
    stagedReclaimableBytes = CleanupQueueHelper.calculateTotalReclaimable(stagedCleanupQueue.values),
    onOpenReviewSheet = { showCleanupReviewSheet = true },
    onClearStaged = { stagedCleanupQueue = emptyMap() },
    onNavigate = { dest ->
        if (dest == currentRoute) {
            if (dest == AppDestinations.TREE) {
                resetZoomKey++
                isTreemapZoomed = false
            }
        } else {
            navController.navigate(dest) {
                popUpTo(AppDestinations.TREE) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
)
```

- [ ] **Step 4: Verify compilation and tests**

Run: `./gradlew compileDebugKotlin`
Run: `./gradlew testDebugUnitTest`
Expected: BUILD SUCCESSFUL with 0 errors and all unit tests passing.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/MainActivity.kt
git commit -m "feat(nav): wire destination predictive back gesture to TreemapNavPill"
```

---

### Task 4: Item Preview Popup Swipe-to-Dismiss Helper (`PopupSwipeHelper`)

**Files:**
- Create: `app/src/main/java/com/kd/anddirstat/ui/components/PopupSwipeHelper.kt`
- Create: `app/src/test/java/com/kd/anddirstat/ui/PopupSwipeHelperTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  object PopupSwipeHelper {
      const val DEFAULT_DISMISS_THRESHOLD_DP = 72f
      fun shouldDismiss(dragDistance: Float, thresholdPx: Float): Boolean
      fun calculateDismissTarget(currentOffset: Offset, flingDistancePx: Float = 600f): Offset
      fun calculateDragAlpha(dragDistance: Float, maxDistancePx: Float = 400f): Float
      fun calculateDragRotation(dragOffsetX: Float, maxRotationDeg: Float = 8f): Float
  }
  ```

- [ ] **Step 1: Write failing unit test for `PopupSwipeHelperTest`**

Create `app/src/test/java/com/kd/anddirstat/ui/PopupSwipeHelperTest.kt`:
```kotlin
package com.kd.anddirstat.ui

import androidx.compose.ui.geometry.Offset
import com.kd.anddirstat.ui.components.PopupSwipeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupSwipeHelperTest {

    @Test
    fun testShouldDismissThreshold() {
        val threshold = 150f
        assertFalse(PopupSwipeHelper.shouldDismiss(dragDistance = 100f, thresholdPx = threshold))
        assertFalse(PopupSwipeHelper.shouldDismiss(dragDistance = 149f, thresholdPx = threshold))
        assertTrue(PopupSwipeHelper.shouldDismiss(dragDistance = 150.1f, thresholdPx = threshold))
        assertTrue(PopupSwipeHelper.shouldDismiss(dragDistance = 300f, thresholdPx = threshold))
    }

    @Test
    fun testCalculateDismissTargetInAnyDirection() {
        // Horizontal swipe right
        val targetRight = PopupSwipeHelper.calculateDismissTarget(Offset(100f, 0f), 500f)
        assertEquals(600f, targetRight.x, 0.001f)
        assertEquals(0f, targetRight.y, 0.001f)

        // Diagonal swipe up-left
        val targetDiag = PopupSwipeHelper.calculateDismissTarget(Offset(-30f, -40f), 500f)
        // Magnitude = 50, direction = (-0.6, -0.8) -> offset = (-30 - 300, -40 - 400) = (-330, -440)
        assertEquals(-330f, targetDiag.x, 0.001f)
        assertEquals(-440f, targetDiag.y, 0.001f)
    }

    @Test
    fun testDragAlphaAndRotation() {
        // Zero drag = full alpha, zero tilt
        assertEquals(1.0f, PopupSwipeHelper.calculateDragAlpha(0f, 400f), 0.001f)
        assertEquals(0.0f, PopupSwipeHelper.calculateDragRotation(0f), 0.001f)

        // Halfway drag
        val alphaHalf = PopupSwipeHelper.calculateDragAlpha(200f, 400f)
        assertTrue(alphaHalf in 0.6f..0.8f)

        // Clamp rotation
        val maxRot = PopupSwipeHelper.calculateDragRotation(500f, maxRotationDeg = 8f)
        assertEquals(8f, maxRot, 0.001f)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.ui.PopupSwipeHelperTest`
Expected: FAIL with compilation error (`Unresolved reference: PopupSwipeHelper`).

- [ ] **Step 3: Implement `PopupSwipeHelper.kt`**

Create `app/src/main/java/com/kd/anddirstat/ui/components/PopupSwipeHelper.kt`:
```kotlin
package com.kd.anddirstat.ui.components

import androidx.compose.ui.geometry.Offset

object PopupSwipeHelper {

    const val DEFAULT_DISMISS_THRESHOLD_DP = 72f

    fun shouldDismiss(dragDistance: Float, thresholdPx: Float): Boolean {
        return dragDistance >= thresholdPx
    }

    fun calculateDismissTarget(currentOffset: Offset, flingDistancePx: Float = 600f): Offset {
        val distance = currentOffset.getDistance()
        if (distance <= 0.001f) {
            return Offset(flingDistancePx, 0f)
        }
        val direction = currentOffset / distance
        return currentOffset + direction * flingDistancePx
    }

    fun calculateDragAlpha(dragDistance: Float, maxDistancePx: Float = 400f): Float {
        val progress = (dragDistance / maxDistancePx).coerceIn(0f, 1f)
        return 1.0f - (progress * 0.5f) // Alpha from 1.0 down to 0.5
    }

    fun calculateDragRotation(dragOffsetX: Float, maxRotationDeg: Float = 8f): Float {
        return (dragOffsetX / 40f).coerceIn(-maxRotationDeg, maxRotationDeg)
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.ui.PopupSwipeHelperTest`
Expected: PASS (3/3 tests successful).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/ui/components/PopupSwipeHelper.kt app/src/test/java/com/kd/anddirstat/ui/PopupSwipeHelperTest.kt
git commit -m "feat(ui): add PopupSwipeHelper for multi-directional swipe-to-dismiss calculations"
```

---

### Task 5: Integrate Multi-Directional Swipe-to-Dismiss on Popup in `MainActivity`

**Files:**
- Modify: `app/src/main/java/com/kd/anddirstat/MainActivity.kt:890-930`

**Interfaces:**
- Attaches `pointerInput` with `detectDragGestures` and `Animatable<Offset, AnimationVector2D>` to the popup `Surface`.
- Enables dragging the popup in any direction (left, right, up, down).
- Dismisses `selectedNode = null; selectedPath = null` if dragged past threshold or flings away.
- Springs back to `Offset.Zero` if released below threshold.

- [ ] **Step 1: Add drag gesture state to the popup card in `MainActivity.kt`**

In `MainActivity.kt` around line 890 (inside the popup conditional block):
```kotlin
val swipeOffsetAnim = remember(activePopupNode, activePopupPath) {
    Animatable(Offset.Zero, Offset.VectorConverter)
}
val dismissThresholdPx = with(density) { PopupSwipeHelper.DEFAULT_DISMISS_THRESHOLD_DP.dp.toPx() }
val flingDistancePx = with(density) { 500.dp.toPx() }
```

- [ ] **Step 2: Attach offset, graphicsLayer tilt/alpha, and drag gestures to popup Surface**

Update the popup `Surface` container (lines ~911-922) with:
```kotlin
Surface(
    shape = RoundedCornerShape(22.dp),
    color = Color(0xFF14161F),
    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
    shadowElevation = 10.dp,
    modifier = Modifier
        .widthIn(min = 250.dp, max = 280.dp)
        .offset {
            IntOffset(
                swipeOffsetAnim.value.x.roundToInt(),
                swipeOffsetAnim.value.y.roundToInt()
            )
        }
        .graphicsLayer {
            val dist = swipeOffsetAnim.value.getDistance()
            alpha = PopupSwipeHelper.calculateDragAlpha(dist)
            rotationZ = PopupSwipeHelper.calculateDragRotation(swipeOffsetAnim.value.x)
        }
        .pointerInput(activePopupNode, activePopupPath) {
            detectDragGestures(
                onDragEnd = {
                    val currentDist = swipeOffsetAnim.value.getDistance()
                    if (PopupSwipeHelper.shouldDismiss(currentDist, dismissThresholdPx)) {
                        scope.launch {
                            val target = PopupSwipeHelper.calculateDismissTarget(
                                swipeOffsetAnim.value,
                                flingDistancePx
                            )
                            swipeOffsetAnim.animateTo(
                                targetValue = target,
                                animationSpec = tween(durationMillis = 140)
                            )
                            selectedNode = null
                            selectedPath = null
                            swipeOffsetAnim.snapTo(Offset.Zero)
                        }
                    } else {
                        scope.launch {
                            swipeOffsetAnim.animateTo(
                                targetValue = Offset.Zero,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            )
                        }
                    }
                },
                onDragCancel = {
                    scope.launch {
                        swipeOffsetAnim.animateTo(
                            targetValue = Offset.Zero,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        )
                    }
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    scope.launch {
                        swipeOffsetAnim.snapTo(swipeOffsetAnim.value + dragAmount)
                    }
                }
            )
        }
)
```

- [ ] **Step 3: Verify compilation and tests**

Run: `./gradlew compileDebugKotlin`
Run: `./gradlew testDebugUnitTest`
Expected: BUILD SUCCESSFUL with 0 errors and all unit tests passing.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/MainActivity.kt
git commit -m "feat(ui): add multi-directional swipe-to-dismiss gesture to item preview popup"
```

---

### Task 6: Verification & End-to-End Visual Regression Gate

**Files:**
- Test all modified files across unit and integration tests.

- [ ] **Step 1: Run complete unit test suite**

Run: `./gradlew testDebugUnitTest`
Expected: 100% passing tests including `NavPillHelperTest`, `PopupSwipeHelperTest`, `CleanupModelsTest`, and `DeletionSafetyGuardTest`.

- [ ] **Step 2: Assemble full debug APK**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL in under 30s.

- [ ] **Step 3: Verify git cleanliness**

Run: `git status -s`
Expected: Only tracked commits on the current branch.

---

## Self-Review

1. **Spec Coverage:**
   - "the bottom pill animation has to be made simpler for that switching": Replaced complex per-item expanding text labels with uniform icon slots and a single sliding fill background.
   - "i want the fill bg to move to the icon whose screen has been tapped to open": Single `Box` with `secondaryContainer` slides with spring physics to the active slot offset.
   - "implement predictive back to reflect in the bottom pill also": `PredictiveBackHandler` in `MainActivity` streams back gesture progress (0f..1f) to interpolate indicator position in real time toward `AppDestinations.TREE`.
   - "the item preview popup has to be dismissed by swiping it at any side": Multi-directional `detectDragGestures` with `PopupSwipeHelper` calculates distance in any direction, flings away past threshold, and dismisses the popup cleanly.
2. **Placeholder Scan:** Zero placeholders or TODOs. Exact code provided for all steps.
3. **Type Consistency:** `NavPillHelper` and `PopupSwipeHelper` methods match exact parameters across unit tests, `TreemapNavPill.kt`, and `MainActivity.kt`.

---

## Execution Handoff

Plan complete and saved to `docs/superpowers/plans/2026-10-04-bottom-pill-sliding-nav-predictive-back.md`.
Executing via **Subagent-Driven Development** (as requested: "for that task i said u do subagent only").
