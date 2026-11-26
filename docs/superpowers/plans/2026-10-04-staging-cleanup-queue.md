# Staging Cleanup Queue & Dedicated Review Sheet Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement a disktree-inspired staging cleanup queue with real-time reclaimed space calculation, strict Android safe deletion boundaries, and a dedicated review bottom sheet for inspecting, unmarking, selecting deletion mode, and committing batch deletions.

**Architecture:** A domain model and safety boundary layer in `com.kd.anddirstat.cleanup` that validates all candidate paths and manages staged queue items. This state integrates into `MainActivity`, updates the floating `TreemapNavPill` and `TreemapNavRail` with live reclaimable counters, replaces single-item delete alerts with "Stage for Cleanup", and provides a dedicated Material 3 `CleanupQueueReviewSheet` for safe batch review and execution via `FileMaintenanceEngine`.

**Tech Stack:** Kotlin, Android SDK 29-37, Jetpack Compose, Material Design 3, Coroutines, JUnit 4.

**Spec:** [PLAN.md](file:///home/lavan/Documents/projects/anddirstat/PLAN.md) (Feature 1: Staging cleanup queue and review step, Feature 4: Safe deletion boundaries).

## Global Constraints

1. Keep existing Material 3 theme colors, fonts, and floating pill/rail layout completely intact.
2. Treemap 60fps rendering and pinch-to-zoom performance must not regress.
3. Zero external dependencies added; use standard Android SDK and Jetpack Compose libraries.
4. Strictly block deletion of volume roots (`/storage/emulated/0`), system partitions (`/system`, `/vendor`, `/apex`, `/data/system`), framework containers (`Android/`, `Android/data`), and user-starred files.

---

## File Structure

```
app/src/main/java/com/kd/anddirstat/
├── cleanup/
│   ├── DeletionSafetyGuard.kt         # Validates deletion targets against critical system boundaries
│   └── CleanupModels.kt               # StagedQueueItem data model and calculation helpers
├── ui/components/
│   ├── CleanupQueueReviewSheet.kt     # Material 3 ModalBottomSheet for queue review and commit
│   ├── TreemapNavPill.kt              # Updated with staged queue counter and "Review" action
│   └── TreemapNavRail.kt              # Landscape rail with staged queue indicator and review action
├── util/
│   └── FileMaintenanceEngine.kt       # Enforces DeletionSafetyGuard before executing disk deletion
└── MainActivity.kt                     # Holds stagedQueue state, wires tile popup and review sheet

app/src/test/java/com/kd/anddirstat/cleanup/
├── DeletionSafetyGuardTest.kt         # Unit tests for safety boundary rules
└── CleanupModelsTest.kt               # Unit tests for queue items and reclaimable calculations
```

---

## Sequential Implementation Tasks

### Task 1: Safe Deletion Boundaries (`DeletionSafetyGuard`)

**Files:**
- Create: `app/src/main/java/com/kd/anddirstat/cleanup/DeletionSafetyGuard.kt`
- Create: `app/src/test/java/com/kd/anddirstat/cleanup/DeletionSafetyGuardTest.kt`
- Modify: `app/src/main/java/com/kd/anddirstat/util/FileMaintenanceEngine.kt`

**Interfaces:**
- Produces:
  ```kotlin
  sealed class SafetyResult {
      object Allowed : SafetyResult()
      data class Blocked(val reason: String) : SafetyResult()
  }
  object DeletionSafetyGuard {
      fun checkSafety(node: CompactNode?, path: String, context: Context? = null): SafetyResult
      fun isDeletionAllowed(node: CompactNode?, path: String, context: Context? = null): Boolean
  }
  ```

- [ ] **Step 1: Write the failing unit tests for `DeletionSafetyGuard`**

Create `app/src/test/java/com/kd/anddirstat/cleanup/DeletionSafetyGuardTest.kt`:
```kotlin
package com.kd.anddirstat.cleanup

import com.kd.anddirstat.model.CompactNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletionSafetyGuardTest {

    @Test
    fun testRootPathsAreBlocked() {
        val rootNode = CompactNode(name = "storage", isDirectory = true)
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(rootNode, "/"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(rootNode, "/storage/emulated/0"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(rootNode, "/storage/emulated/0/"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(rootNode, "/sdcard"))
    }

    @Test
    fun testSystemDirectoriesAreBlocked() {
        val sysNode = CompactNode(name = "system", isDirectory = true)
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(sysNode, "/system"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(sysNode, "/system/bin/sh"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(sysNode, "/vendor/lib"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(sysNode, "/data/system"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(sysNode, "/data/dalvik-cache"))
    }

    @Test
    fun testAndroidFrameworkRootContainersAreBlocked() {
        val androidNode = CompactNode(name = "Android", isDirectory = true)
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(androidNode, "/storage/emulated/0/Android"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(androidNode, "/storage/emulated/0/Android/data"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(androidNode, "/storage/emulated/0/Android/obb"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(androidNode, "Android"))
    }

    @Test
    fun testSyntheticContainersAreBlocked() {
        val freeSpace = CompactNode(name = "[Free Space]", isDirectory = false)
        val sysOs = CompactNode(name = "[System & OS]", isDirectory = false)
        val apps = CompactNode(name = "Apps & System Packages", isDirectory = true)
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(freeSpace, "[Free Space]"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(sysOs, "[System & OS]"))
        assertFalse(DeletionSafetyGuard.isDeletionAllowed(apps, "Apps & System Packages"))
    }

    @Test
    fun testUserFilesAndFoldersAreAllowed() {
        val userFile = CompactNode(name = "video.mp4", isDirectory = false)
        val userFolder = CompactNode(name = "Camera", isDirectory = true)
        assertTrue(DeletionSafetyGuard.isDeletionAllowed(userFile, "/storage/emulated/0/Download/video.mp4"))
        assertTrue(DeletionSafetyGuard.isDeletionAllowed(userFolder, "/storage/emulated/0/DCIM/Camera"))
        assertTrue(DeletionSafetyGuard.isDeletionAllowed(userFile, "Download/video.mp4"))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.cleanup.DeletionSafetyGuardTest`
Expected: FAIL (compilation error, class not found).

- [ ] **Step 3: Implement `DeletionSafetyGuard.kt`**

Create `app/src/main/java/com/kd/anddirstat/cleanup/DeletionSafetyGuard.kt`:
```kotlin
package com.kd.anddirstat.cleanup

import android.content.Context
import com.kd.anddirstat.model.CompactNode
import com.kd.anddirstat.util.FavoritesManager
import com.kd.anddirstat.util.FileUtils

sealed class SafetyResult {
    object Allowed : SafetyResult()
    data class Blocked(val reason: String) : SafetyResult()
}

object DeletionSafetyGuard {

    private val BLOCKED_EXACT_PATHS = setOf(
        "/",
        "/storage",
        "/storage/emulated",
        "/storage/emulated/0",
        "/storage/emulated/0/",
        "/sdcard",
        "/sdcard/",
        "/data",
        "/system",
        "/vendor",
        "/product",
        "/apex",
        "/boot",
        "/recovery",
        "/data/system",
        "/data/dalvik-cache"
    )

    private val BLOCKED_PREFIXES = listOf(
        "/system/",
        "/vendor/",
        "/product/",
        "/apex/",
        "/boot/",
        "/data/system/",
        "/data/dalvik-cache/"
    )

    fun checkSafety(node: CompactNode?, path: String, context: Context? = null): SafetyResult {
        val cleanPath = path.trim().replace('\\', '/')
        val name = node?.name?.trim() ?: cleanPath.substringAfterLast('/')

        // 1. Synthetic and virtual containers
        if (name == "[Free Space]" || name == "Free Space" ||
            name == "[System & OS]" || name == "System & OS" ||
            name == "Apps & System Packages" || cleanPath == "Apps & System Packages"
        ) {
            return SafetyResult.Blocked("System virtual items cannot be deleted")
        }

        // 2. Exact blocked root paths
        val normalized = cleanPath.removeSuffix("/")
        if (BLOCKED_EXACT_PATHS.contains(normalized) || BLOCKED_EXACT_PATHS.contains("$normalized/")) {
            return SafetyResult.Blocked("Root storage mounts cannot be deleted")
        }

        // 3. System partitions and directories
        for (prefix in BLOCKED_PREFIXES) {
            if (cleanPath.startsWith(prefix, ignoreCase = true)) {
                return SafetyResult.Blocked("Android system files are protected")
            }
        }

        // 4. Android framework root containers
        if (normalized.equals("/storage/emulated/0/Android", ignoreCase = true) ||
            normalized.equals("/storage/emulated/0/Android/data", ignoreCase = true) ||
            normalized.equals("/storage/emulated/0/Android/obb", ignoreCase = true) ||
            (cleanPath.equals("Android", ignoreCase = true) && node?.isDirectory == true)
        ) {
            return SafetyResult.Blocked("Core Android framework directories cannot be deleted")
        }

        // 5. Volume roots check
        if (context != null) {
            val volumes = FileUtils.getAvailableStorageVolumes(context)
            for (vol in volumes) {
                val volPath = vol.path.absolutePath.removeSuffix("/")
                if (normalized.equals(volPath, ignoreCase = true)) {
                    return SafetyResult.Blocked("Storage volume roots cannot be deleted")
                }
            }
            // 6. User starred protection
            if (FavoritesManager.isStarred(context, cleanPath)) {
                return SafetyResult.Blocked("Item is starred and protected")
            }
        }

        return SafetyResult.Allowed
    }

    fun isDeletionAllowed(node: CompactNode?, path: String, context: Context? = null): Boolean {
        return checkSafety(node, path, context) is SafetyResult.Allowed
    }
}
```

- [ ] **Step 4: Integrate `DeletionSafetyGuard` into `FileMaintenanceEngine.kt`**

In `app/src/main/java/com/kd/anddirstat/util/FileMaintenanceEngine.kt`:
Update `deleteTreeNodes` and `batchDelete` to filter out any blocked items before deletion:
```kotlin
// In deleteTreeNodes:
val (safeItems, blockedByGuard) = unstarredItems.partition { (node, path) ->
    com.kd.anddirstat.cleanup.DeletionSafetyGuard.isDeletionAllowed(node, path, context)
}
if (safeItems.isEmpty() && blockedByGuard.isNotEmpty()) {
    AppNotifier.notify("Deletion blocked: Protected system paths selected.")
    return@withContext 0
}
```

- [ ] **Step 5: Run tests and verify they pass**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.cleanup.DeletionSafetyGuardTest`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/cleanup/DeletionSafetyGuard.kt app/src/test/java/com/kd/anddirstat/cleanup/DeletionSafetyGuardTest.kt app/src/main/java/com/kd/anddirstat/util/FileMaintenanceEngine.kt
git commit -m "feat(cleanup): add safe deletion boundaries and validate in FileMaintenanceEngine"
```

---

### Task 2: Staging Queue Domain Models (`CleanupModels`)

**Files:**
- Create: `app/src/main/java/com/kd/anddirstat/cleanup/CleanupModels.kt`
- Create: `app/src/test/java/com/kd/anddirstat/cleanup/CleanupModelsTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class StagedQueueItem(
      val node: CompactNode,
      val path: String,
      val reclaimableBytes: Long,
      val isApp: Boolean = false,
      val pkgName: String? = null
  )
  object CleanupQueueHelper {
      fun calculateTotalReclaimable(items: Collection<StagedQueueItem>): Long
      fun toggleItem(queue: Map<CompactNode, StagedQueueItem>, item: StagedQueueItem): Map<CompactNode, StagedQueueItem>
  }
  ```

- [ ] **Step 1: Write failing unit test for `CleanupModelsTest`**

Create `app/src/test/java/com/kd/anddirstat/cleanup/CleanupModelsTest.kt`:
```kotlin
package com.kd.anddirstat.cleanup

import com.kd.anddirstat.model.CompactNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupModelsTest {

    @Test
    fun testCalculateTotalReclaimable() {
        val node1 = CompactNode("file1.mp4", false, size = 1000L)
        val node2 = CompactNode("file2.jpg", false, size = 2500L)
        val items = listOf(
            StagedQueueItem(node1, "/path/file1.mp4", 1000L),
            StagedQueueItem(node2, "/path/file2.jpg", 2500L)
        )
        val total = CleanupQueueHelper.calculateTotalReclaimable(items)
        assertEquals(3500L, total)
    }

    @Test
    fun testToggleQueueItem() {
        val node = CompactNode("file1.mp4", false, size = 1000L)
        val item = StagedQueueItem(node, "/path/file1.mp4", 1000L)
        val initialQueue = emptyMap<CompactNode, StagedQueueItem>()

        val added = CleanupQueueHelper.toggleItem(initialQueue, item)
        assertTrue(added.containsKey(node))
        assertEquals(1, added.size)

        val removed = CleanupQueueHelper.toggleItem(added, item)
        assertFalse(removed.containsKey(node))
        assertEquals(0, removed.size)
    }
}
```

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.cleanup.CleanupModelsTest`
Expected: FAIL (compilation error, class not found).

- [ ] **Step 3: Implement `CleanupModels.kt`**

Create `app/src/main/java/com/kd/anddirstat/cleanup/CleanupModels.kt`:
```kotlin
package com.kd.anddirstat.cleanup

import com.kd.anddirstat.model.CompactNode

data class StagedQueueItem(
    val node: CompactNode,
    val path: String,
    val reclaimableBytes: Long,
    val isApp: Boolean = false,
    val pkgName: String? = null
)

object CleanupQueueHelper {
    fun calculateTotalReclaimable(items: Collection<StagedQueueItem>): Long {
        return items.sumOf { it.reclaimableBytes }
    }

    fun toggleItem(
        queue: Map<CompactNode, StagedQueueItem>,
        item: StagedQueueItem
    ): Map<CompactNode, StagedQueueItem> {
        return if (queue.containsKey(item.node)) {
            queue - item.node
        } else {
            queue + (item.node to item)
        }
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew testDebugUnitTest --tests com.kd.anddirstat.cleanup.CleanupModelsTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/cleanup/CleanupModels.kt app/src/test/java/com/kd/anddirstat/cleanup/CleanupModelsTest.kt
git commit -m "feat(cleanup): add StagedQueueItem models and queue calculation helpers"
```

---

### Task 3: Dedicated Review Bottom Sheet (`CleanupQueueReviewSheet`)

**Files:**
- Create: `app/src/main/java/com/kd/anddirstat/ui/components/CleanupQueueReviewSheet.kt`

**Interfaces:**
- Produces:
  ```kotlin
  @OptIn(ExperimentalMaterial3Api::class)
  @Composable
  fun CleanupQueueReviewSheet(
      stagedItems: List<StagedQueueItem>,
      onUnstageItem: (StagedQueueItem) -> Unit,
      onClearAll: () -> Unit,
      onCommitCleanup: (isPermanent: Boolean) -> Unit,
      onDismiss: () -> Unit,
      modifier: Modifier = Modifier
  )
  ```

- [ ] **Step 1: Implement `CleanupQueueReviewSheet.kt`**

Create `app/src/main/java/com/kd/anddirstat/ui/components/CleanupQueueReviewSheet.kt`:
```kotlin
package com.kd.anddirstat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kd.anddirstat.cleanup.CleanupQueueHelper
import com.kd.anddirstat.cleanup.StagedQueueItem
import com.kd.anddirstat.util.FileUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanupQueueReviewSheet(
    stagedItems: List<StagedQueueItem>,
    onUnstageItem: (StagedQueueItem) -> Unit,
    onClearAll: () -> Unit,
    onCommitCleanup: (isPermanent: Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedModeIndex by remember { mutableIntStateOf(0) } // 0: Recycle Bin, 1: Permanent Delete
    val totalBytes = remember(stagedItems) { CleanupQueueHelper.calculateTotalReclaimable(stagedItems) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            // Header: Title, Item Count, and Clear All
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Cleanup Queue",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${stagedItems.size} items • ${FileUtils.formatFileSize(totalBytes, context)} reclaimable",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (stagedItems.isNotEmpty()) {
                    TextButton(onClick = onClearAll) {
                        Text(
                            text = "Unstage All",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Deletion Mode Segmented Buttons
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedModeIndex == 0,
                    onClick = { selectedModeIndex = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text("Recycle Bin", maxLines = 1)
                }
                SegmentedButton(
                    selected = selectedModeIndex == 1,
                    onClick = { selectedModeIndex = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text("Permanent", maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Staged Items List
            if (stagedItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No items in cleanup queue",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(stagedItems, key = { it.path }) { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MaterialSymbol(
                                    name = if (item.isApp) "apps" else if (item.node.isDirectory) "folder" else "insert_drive_file",
                                    active = true,
                                    size = 24.dp,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.node.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${FileUtils.formatFileSize(item.reclaimableBytes, context)} • ${FileUtils.middleEllipsis(item.path, 28)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onUnstageItem(item) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    MaterialSymbol(
                                        name = "close",
                                        active = true,
                                        size = 18.dp,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Commit Cleanup Action Button
            Button(
                onClick = { onCommitCleanup(selectedModeIndex == 1) },
                enabled = stagedItems.isNotEmpty(),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (selectedModeIndex == 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MaterialSymbol(
                        name = if (selectedModeIndex == 1) "delete_forever" else "delete",
                        active = true,
                        size = 20.dp,
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                    Text(
                        text = if (selectedModeIndex == 1) {
                            "Permanently Delete (${FileUtils.formatFileSize(totalBytes, context)})"
                        } else {
                            "Move to Recycle Bin (${FileUtils.formatFileSize(totalBytes, context)})"
                        },
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
```

- [ ] **Step 2: Verify compilation of new component**

Run: `./gradlew compileDebugKotlin`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 3: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/ui/components/CleanupQueueReviewSheet.kt
git commit -m "feat(ui): add CleanupQueueReviewSheet modal bottom sheet"
```

---

### Task 4: Treemap Nav Pill & Nav Rail Staging Integration

**Files:**
- Modify: `app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavPill.kt:75-167,260-415`
- Modify: `app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavRail.kt` (if separate file, or in same file)

**Interfaces:**
- Consumes: `stagedItemsCount: Int`, `stagedReclaimableBytes: Long`, `onOpenReviewSheet: () -> Unit`, `onClearStaged: () -> Unit`
- Replaces raw `selectedTreeNodes: Map<CompactNode, String>` and `onDeleteSelected` with the Staging Cleanup Queue review flow.

- [ ] **Step 1: Update portrait `TreemapNavPill`**

In `app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavPill.kt`:
1. Change parameters to accept:
```kotlin
stagedQueueCount: Int = 0,
stagedReclaimableBytes: Long = 0L,
onOpenReviewSheet: () -> Unit = {},
onClearStaged: () -> Unit = {}
```
2. When `stagedQueueCount > 0`, display:
   - Close icon to trigger `onClearStaged()`.
   - Text column: `"$stagedQueueCount staged"`, and `FileUtils.formatFileSize(stagedReclaimableBytes, context) + " reclaimable"`.
   - Action Button: Pill button labeled **"Review"** with icon `checklist` or `delete` with container color `MaterialTheme.colorScheme.primaryContainer` or `errorContainer` that calls `onOpenReviewSheet()`.

- [ ] **Step 2: Update landscape `TreemapNavRail`**

In `TreemapNavRail`:
1. Mirror the parameters: `stagedQueueCount`, `stagedReclaimableBytes`, `onOpenReviewSheet`, `onClearStaged`.
2. When `stagedQueueCount > 0`:
   - Display a badge with count and an action icon button opening the review sheet with tooltip "Review Cleanup Queue".

- [ ] **Step 3: Verify compilation**

Run: `./gradlew compileDebugKotlin`
Expected: Check for any callsite mismatches.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/ui/components/TreemapNavPill.kt
git commit -m "feat(ui): update TreemapNavPill and Rail to show staged cleanup queue and review trigger"
```

---

### Task 5: Tile Popup & MainActivity Queue Integration with Batch Commit

**Files:**
- Modify: `app/src/main/java/com/kd/anddirstat/MainActivity.kt:230-260,650-760,1090-1250`

**Interfaces:**
- Connects `stagedCleanupQueue: Map<CompactNode, StagedQueueItem>` into `MainActivity`.
- Updates tile popup:
  - Validates item safety via `DeletionSafetyGuard.checkSafety`.
  - Shows "Stage for Cleanup" / "Unstage" toggle.
  - If unsafe/protected: displays a shield icon and reason text ("Protected system path").
- Renders `CleanupQueueReviewSheet` when user clicks "Review" from Nav Pill/Rail.
- Handles Commit:
  - Invokes `FileMaintenanceEngine.deleteTreeNodes` (or `batchDelete`).
  - Prunes committed nodes from `rootNode` in memory via `StorageFilterHelper.pruneNodes`.
  - Updates `StorageTrendManager.recordFreedBytes`.
  - Shows confirmation snackbar.

- [ ] **Step 1: Add `stagedCleanupQueue` state in `MainActivity.kt`**

In `MainActivity.kt`:
```kotlin
var stagedCleanupQueue by remember { mutableStateOf(mapOf<CompactNode, StagedQueueItem>()) }
var showCleanupReviewSheet by remember { mutableStateOf(false) }
```
Keep `selectedNodes` in `TreemapScreen` wired to `stagedCleanupQueue.keys` so staged tiles show marked selection borders on the treemap canvas.

- [ ] **Step 2: Update Tile Detail Popup**

In `MainActivity.kt` lines ~1090-1250:
1. Check safety:
   ```kotlin
   val safetyResult = remember(node, path) {
       DeletionSafetyGuard.checkSafety(node, path, context)
   }
   val isStaged = stagedCleanupQueue.containsKey(node)
   ```
2. If `safetyResult is SafetyResult.Blocked`:
   Display a subtle protection badge with lock/shield icon and tooltip explaining the path is protected. Disable staging.
3. If `safetyResult is SafetyResult.Allowed`:
   Display **"Stage for Cleanup"** / **"Unstage"** button:
   ```kotlin
   Row(
       modifier = Modifier
           .clip(RoundedCornerShape(8.dp))
           .clickable {
               val item = StagedQueueItem(
                   node = node,
                   path = path,
                   reclaimableBytes = node.size,
                   isApp = isApp,
                   pkgName = pkgName
               )
               stagedCleanupQueue = CleanupQueueHelper.toggleItem(stagedCleanupQueue, item)
               selectedNode = null
               selectedPath = null
           }
   ) {
       MaterialSymbol(
           name = if (isStaged) "check_circle" else "add_circle_outline",
           active = isStaged,
           tint = if (isStaged) accentColor else Color.White
       )
       Spacer(modifier = Modifier.width(6.dp))
       Text(text = if (isStaged) "Unstage" else "Stage for Cleanup")
   }
   ```
4. Replace the direct delete icon button in the popup with quick stage/review or unstage.

- [ ] **Step 3: Connect `CleanupQueueReviewSheet` and Batch Execution**

In `MainActivity.kt`:
```kotlin
if (showCleanupReviewSheet) {
    CleanupQueueReviewSheet(
        stagedItems = stagedCleanupQueue.values.toList(),
        onUnstageItem = { item ->
            stagedCleanupQueue = stagedCleanupQueue - item.node
        },
        onClearAll = {
            stagedCleanupQueue = emptyMap()
        },
        onCommitCleanup = { isPermanent ->
            showCleanupReviewSheet = false
            val itemsToProcess = stagedCleanupQueue.values.map { it.node to it.path }
            scope.launch {
                isTreeDeleting = true
                val processedCount = FileMaintenanceEngine.deleteTreeNodes(
                    context = context,
                    items = itemsToProcess,
                    onProgress = { cur, tot, name, isTrash ->
                        treeDeleteCurrentCount = cur
                        treeDeleteTotalCount = tot
                        treeDeleteCurrentFileName = name
                        treeDeleteIsTrash = isTrash
                    }
                )
                isTreeDeleting = false
                val deletedNodes = stagedCleanupQueue.keys.toSet()
                stagedCleanupQueue = emptyMap()
                removeDeletedNodes(deletedNodes)
                AppNotifier.notify(
                    if (isPermanent) "Permanently cleaned up $processedCount items"
                    else "Moved $processedCount items to Recycle Bin"
                )
            }
        },
        onDismiss = { showCleanupReviewSheet = false }
    )
}
```

- [ ] **Step 4: Run unit tests and compilation check**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: BUILD SUCCESSFUL with 0 errors.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/kd/anddirstat/MainActivity.kt
git commit -m "feat(cleanup): wire staging cleanup queue and review sheet into MainActivity and tile popup"
```

---

## Verification & Acceptance Criteria

1. **Unit Test Gate:**
   - `./gradlew testDebugUnitTest` must pass 100%.
   - `DeletionSafetyGuardTest`: Validates `/`, `/storage/emulated/0`, `/system`, `/data/system`, `Android/data`, and synthetic nodes are blocked.
   - `CleanupModelsTest`: Validates `StagedQueueItem` addition, removal, and cumulative reclaimable calculation.

2. **Safety Boundary Gate:**
   - Verify that trying to stage `/storage/emulated/0` or `[System & OS]` is blocked and cannot be queued or deleted.

3. **User Flow Gate:**
   - In Treemap: Tapping a tile shows "Stage for Cleanup".
   - Staging tiles highlights them and immediately increments the floating Nav Pill counter: `"$count staged • $size reclaimable"`.
   - Tapping "Review" opens `CleanupQueueReviewSheet` showing all staged items.
   - Unstaging an item removes it from the queue and updates the pill in real time.
   - Committing batch cleanup executes the deletion, clears the queue, prunes memory tree nodes without lag, and updates storage trends.

4. **UI Performance Gate:**
   - Pinch-to-zoom and pan on `TreemapCanvas` retain 60fps with zero rendering regression.
