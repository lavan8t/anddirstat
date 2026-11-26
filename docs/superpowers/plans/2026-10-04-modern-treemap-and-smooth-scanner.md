# Modern Treemap, Split Pill & Smooth Background Scanner Implementation Plan

## Proposed Changes

### 1. MotionScheme Spring Animations Everywhere
- **Constraint**: All animations MUST follow spring effect (`spring(dampingRatio = ..., stiffness = ...)`). No hardcoded `tween(...)` animations allowed anywhere.
- Every visibility enter/exit, sliding indicator translation, scale, fade, and zoom reset uses spring physics.

### 2. Gradual Top & Bottom Treemap Blur (Compact Height)
- Replace the harsh 104.dp blank bottom cutout with a compact bottom space matching the exact bottom pill height (~64.dp).
- Change top and bottom scrims from sudden transitions to smooth multi-stop cubic gradients (0% -> 15% -> 40% -> 75% -> 92% -> 100%) so the treemap fades gradually into the system/app bars.

### 3. Split Bottom Navigation Pills
- **Split into 2 compact floating pills**:
  - **Left Pill**: Treemap, Explorer, Usage (`AppDestinations.TREE`, `AppDestinations.EXPLORER`, `AppDestinations.TYPES`).
    - Sliding `secondaryContainer` spring indicator glides smoothly across the 3 slots.
  - **Right Pill**: Discover (`AppDestinations.DISCOVER`).
    - Standalone compact floating pill with search/sparkle icon, activating on selection.
  - Always compact, respecting safe insets and horizontal spacing.

### 4. Settings Toggle for Experimental M3 Compose Canvas Rendering
- Add a setting in `SettingsScreen.kt` for "M3 Direct Canvas Rendering" (`"m3_compose_canvas_rendering"`).
- Tagged with an **experimental corner ribbon**:
  - Flat M3E (Material 3 Expressive) styling, container tint without elevation/drop shadows.
  - *Italic only* label: `Text("EXPERIMENTAL", fontStyle = FontStyle.Italic)`.
- When enabled: `TreemapCanvas` renders flat M3 tonal tiles directly to GPU via Compose `Canvas` with zero bitmap allocations.
- When disabled: falls back to legacy cushion shading.

### 5. Spike-Free Scan ETA Estimator (`ScanEtaEstimator.kt`)
- Exponentially Weighted Moving Average (EWMA) over 2.5–3.0 second windows.
- Warmup suppression for first 1.5s ("Estimating...").
- Monotonic rate clamping preventing 1s -> 300s wild swings.

### 6. Background Scanning & Non-Blocking HUD
- `StorageScanner` worker threads run with `Process.THREAD_PRIORITY_BACKGROUND` on `Dispatchers.IO`.
- When scanning with an existing tree loaded, display non-blocking `ScanningBanner` allowing full navigation.

### 7. R8 Full Mode Release Build
- `android.enableR8.fullMode=true` in `gradle.properties`.
- Build signed release APK with `./gradlew assembleRelease`.

---

## File Structure

### Created Files
- `app/src/main/java/com/kd/anddirstat/scanner/ScanEtaEstimator.kt`: Pure Kotlin EWMA byte rate and ETA calculator.
- `app/src/test/java/com/kd/anddirstat/scanner/ScanEtaEstimatorTest.kt`: Unit tests for ETA smoothing.
- `app/src/main/java/com/kd/anddirstat/ui/components/ScanningBanner.kt`: Sleek floating non-blocking background scanning pill.

### Modified Files
- `app/src/main/java/com/kd/anddirstat/ui/components/NavPillHelper.kt`: Support 3-slot left pill + standalone discover pill math.
- `app/src/test/java/com/kd/anddirstat/ui/NavPillHelperTest.kt`: Unit tests for 3-slot split pill.
- `app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavPill.kt`: Split into Left (Treemap, Explorer, Usage) & Right (Discover) pills with all spring animations.
- `app/src/main/java/com/kd/anddirstat/ui/screens/TreemapScreen.kt`: Gradual top blur overlay & spring reset animations.
- `app/src/main/java/com/kd/anddirstat/treemap/TreemapCanvas.kt`: Compact bottom blur matching pill height (64.dp), gradual vertical gradient, spring animations, and direct GPU Compose Canvas mode.
- `app/src/main/java/com/kd/anddirstat/ui/screens/SettingsScreen.kt`: Experimental M3 Canvas toggle with flat M3E italic corner ribbon.
- `app/src/main/java/com/kd/anddirstat/scanner/StorageScanner.kt`: Background thread priority & `ScanEtaEstimator`.
- `app/src/main/java/com/kd/anddirstat/ui/screens/LoadingScreen.kt`: Modern linear expressive scanner progress.
- `app/src/main/java/com/kd/anddirstat/MainActivity.kt`: Background scanning wiring and setting propagation.
- `gradle.properties`: Enable R8 full mode.

---

## Bite-Sized Implementation Tasks

### Task 1: Spike-Free EWMA Scan ETA Estimator & Scanner Priority
- **Goal**: Implement `ScanEtaEstimator.kt` and integrate into `StorageScanner.kt` with background thread priority.
- **TDD**: Write `ScanEtaEstimatorTest.kt` verifying warmup suppression, spike damping, and formatting.
- **Commands**: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.scanner.ScanEtaEstimatorTest`
- **Commit**: `feat(scanner): implement spike-free EWMA scan ETA estimator with background priority`

### Task 2: Split Bottom Pill into 2 (Left: Tree/Explorer/Usage, Right: Discover) & Spring Animations
- **Goal**: Refactor `NavPillHelper` and `TreemapNavPill.kt`:
  - Left pill contains 3 slots (`TREE`, `EXPLORER`, `TYPES`) with sliding spring indicator.
  - Right pill contains `DISCOVER` as a standalone compact pill.
  - All animations strictly use `spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)` (zero hardcoded `tween`).
- **TDD**: Update `NavPillHelperTest.kt` and verify.
- **Commands**: `./gradlew compileDebugKotlin && ./gradlew testDebugUnitTest --tests com.kd.anddirstat.ui.NavPillHelperTest`
- **Commit**: `feat(ui): split bottom nav pill into left cluster and right discover pill with pure spring physics`

### Task 3: Gradual Top & Bottom Treemap Blur (Compact Height)
- **Goal**: In `TreemapCanvas.kt` and `TreemapScreen.kt`:
  - Reduce `bottomSpaceDp` from 104.dp to 64.dp (matching compact pill height).
  - Apply multi-stop gradual gradients at top and bottom to eliminate sudden visual cuts.
- **Commands**: `./gradlew compileDebugKotlin`
- **Commit**: `feat(treemap): make top and bottom scrim blurs gradual and reduce bottom padding to match nav pill`

### Task 4: Settings Toggle with Flat M3E Italic Experimental Corner Ribbon
- **Goal**: In `SettingsScreen.kt`:
  - Add preference `"m3_compose_canvas_rendering"` (default true).
  - Display experimental card with flat M3E corner ribbon with *italic only* text: `"EXPERIMENTAL"`.
- **Commands**: `./gradlew compileDebugKotlin`
- **Commit**: `feat(settings): add experimental M3 canvas rendering toggle with italic corner ribbon`

### Task 5: Zero-Allocation Hardware GPU Treemap Renderer & Spring Touch
- **Goal**: In `TreemapCanvas.kt`:
  - When `"m3_compose_canvas_rendering"` is active, bypass `renderTreemapToBitmap` and draw flat/tonal M3 tiles directly via Compose `Canvas` (`drawRect`).
  - Spring-animated zoom reset and tile selection stroke.
- **Commands**: `./gradlew compileDebugKotlin && ./gradlew testDebugUnitTest`
- **Commit**: `feat(treemap): implement direct GPU flat M3 canvas rendering with spring animations`

### Task 6: Non-Blocking Background Scanning Banner & MainActivity Integration
- **Goal**: Add `ScanningBanner.kt` and wire in `MainActivity.kt` so scanning runs non-blocking when a tree is present.
- **Commands**: `./gradlew compileDebugKotlin && ./gradlew testDebugUnitTest`
- **Commit**: `feat(ui): add non-blocking background scanning banner in MainActivity`

### Task 7: R8 Full Mode Release Build & Verification
- **Goal**: Enable R8 full mode in `gradle.properties`, run full unit tests, and build release APK.
- **Commands**: `./gradlew testDebugUnitTest && ./gradlew assembleRelease`
- **Commit**: `chore(build): enable R8 full mode and verify release APK assembly`
