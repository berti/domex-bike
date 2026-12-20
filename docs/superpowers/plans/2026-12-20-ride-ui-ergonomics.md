# Ride & Stats Screen UI Ergonomics Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminate wasted space on the ride and stats screens across phones and tablets by stretching `-`/`+` resistance buttons to fill available height, enlarging numbers and units relative to understated stat titles, decluttering redundant card hints, and unifying all four stats layouts into regular rectangular grids with Pause/Reset in the final tile slot.

**Architecture:** Extract pure Kotlin container-driven sizing helpers (`RideSizing.kt`) that compute typography and icon dimensions from each card's measured `maxWidth`, `maxHeight`, system `fontScale`, and stable text/unit widths so every component adapts smoothly to any phone or tablet without device-specific hardcoding. Wire those helpers into `ResistanceControlCard` and `RideMetricsComponents` inside `BoxWithConstraints`, then update `RideScreen` to use proportional flex weights and the unified `controlsSlot` grid across portrait phone (`2×4`), landscape phone (`4×2`), and portrait/landscape tablet (`3×2`).

**Tech Stack:** Kotlin, Jetpack Compose (`compose-bom:2024.10.01`, Compose 1.7.x), Material 3, `compileSdk = 34`, JUnit 4 (`./gradlew testDebugUnitTest`, `./gradlew assembleDebug`).

**Spec:** `docs/superpowers/specs/2026-12-20-ride-ui-ergonomics-design.md`

## Global Constraints

- Stay on `compose-bom:2024.10.01` (Compose 1.7.x — no `TextAutoSize`), `compileSdk = 34`, and zero new dependencies.
- Keep `TopAppBar` text, height, and actions untouched; keep the resistance `Slider` (with `1`/`15` end labels) and Pause/Reset dialog behavior untouched.
- Do NOT delete `R.string.resistance_level_of_max` (still used by `RideNotificationBuilder.kt`) or `R.string.hint_tap_to_cycle` (still used for `PrimaryStatCard` accessibility `onClick` semantics).
- Never hardcode dimensions to specific device models; all sizing must derive from container constraints (`maxWidth`, `maxHeight`, `fontScale`) so any phone, tablet, display-zoom, or split-screen viewport scales gracefully.
- Preserve existing scroll fallbacks in `RideLayoutMode.kt` / `RideScreen.kt` and keep all three locales (`values`, `values-de`, `values-es`) free of clipping or wrapping.

## Review Focus

- **Elevated Android system `fontScale` (`1.3f`, `1.5f`, `2.0f`):** Enlarged `sp` sizes must normalize by `fontScale` so rendered `dp` glyphs never overflow card width or height under accessibility text scaling (pinned in Task 1).
- **Long localized units and multi-digit decimals (`"128.4"` + `"km/h"`, `"120"` + `"U/min"`, `"999.9"` + `"km"`):** Narrow tiles must still fit value + gap + unit on one line without clipping or wrapping (pinned in Task 1).
- **Long ride durations (`"1:23:45"` vs `"24:15"`):** Crossing 1 hour switches from 5 to 7 characters (`H:MM:SS`) and must shrink cleanly to stay single-line while `"00:00"`–`"59:59"` stay identical in size (pinned in Task 1).
- **Mid-ride digit jitter (`"8"` → `"78"` → `"125"` RPM, `"9"` → `"10"` resistance):** Ticking between 1, 2, and 3 digits must not visibly jump font size (pinned in Task 1).
- **Extreme tiny or zero-sized containers (`100×64 dp`, `0×0 dp`):** Split-screen edges or transient measurement passes must clamp to valid positive font/icon sizes with `valueSp > unitSp` and `valueSp > titleSp`, never `NaN` or `<= 0` (pinned in Task 1).

---

## File Map

- **Create:** `app/src/main/java/com/domex/bike/ui/ride/RideSizing.kt` — Pure Kotlin container-driven sizing models and calculators (`StatTextSizing`, `ResistanceSizing`, `computeStatTextSizing`, `computeResistanceSizing`).
- **Create:** `app/src/test/java/com/domex/bike/ui/ride/RideSizingTest.kt` — JVM unit tests verifying reference phone/tablet viewports and all five Review Focus failure modes.
- **Modify:** `app/src/main/java/com/domex/bike/ui/ride/ResistanceControlCard.kt` — Remove `Lvl X/15` pill, stretch `-`/`+` buttons proportionally in both horizontal (`31/38/31`, `fillMaxHeight()`) and vertical (`0.42/0.58`) modes, and apply `computeResistanceSizing`.
- **Modify:** `app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt` — Remove visible `"Tap to switch"` footer and matching `TimeStatCard` spacer, wire `computeStatTextSizing` with vertically centered number + unit below compact titles, and refine stacked `SessionControlsRow`.
- **Modify:** `app/src/main/java/com/domex/bike/ui/ride/RideScreen.kt` — Rebalance phone portrait ride split (`0.28/0.72`), remove `compact = true` throttling on landscape ride stat cards, unify `FullStatsGrid` + `controlsSlot` across portrait phone (`2×4`), landscape phone (`4×2`), and portrait/landscape tablet (`3×2`), and relax restrictive tablet stat height caps.

---

### Task 1: Container-Driven Sizing Engine

**Files:**
- Create: `app/src/main/java/com/domex/bike/ui/ride/RideSizing.kt`
- Test: `app/src/test/java/com/domex/bike/ui/ride/RideSizingTest.kt`

**Interfaces:**
- Consumes: none (pure Kotlin stdlib only)
- Produces (in package `com.domex.bike.ui.ride`):
  - `internal data class StatTextSizing(val titleSp: Float, val valueSp: Float, val unitSp: Float, val horizontalPaddingDp: Float, val verticalPaddingDp: Float)`
  - `internal data class ResistanceSizing(val labelSp: Float, val readoutSp: Float, val iconDp: Float)`
  - `internal fun computeStatTextSizing(cardWidthDp: Float, cardHeightDp: Float, fontScale: Float, valueText: String, unitText: String?, emphasized: Boolean = false): StatTextSizing`
  - `internal fun computeResistanceSizing(cardWidthDp: Float, cardHeightDp: Float, horizontalControls: Boolean, fontScale: Float): ResistanceSizing`

- [ ] **Step 1: Write the failing JVM unit tests in `RideSizingTest.kt`**

Create `app/src/test/java/com/domex/bike/ui/ride/RideSizingTest.kt` covering:
- `portraitPhonePrimaryStat_enlargesValueAndKeepsTitleUnderstated`: at `184×190 dp`, `fontScale = 1f`, `"78"` + `"RPM"`, `emphasized = true` → `valueSp >= 46f`, `unitSp >= 15f`, `titleSp in 12f..15f`, `valueSp > unitSp`, `valueSp > titleSp * 3f`.
- `landscapePhonePrimaryStat_usesWideCardWithoutCompactCap`: at `360×148 dp`, `fontScale = 1f`, `"78"` + `"RPM"`, `emphasized = true` → `valueSp >= 60f`, `unitSp >= 19f`.
- `statsTiles_scaleLargerThanLegacyCapsAcrossPhoneAndTablet`:
  - portrait phone `2×4` tile (`184×165 dp`, `"26.4"`, `"km/h"`, `emphasized = false`) → `valueSp >= 40f`, `unitSp >= 14f`.
  - landscape phone `4×2` tile (`212×148 dp`, `"26.4"`, `"km/h"`, `emphasized = false`) → `valueSp >= 44f`, `unitSp >= 15f`.
  - tablet `3×2` tile (`205×190 dp`, `"78"`, `"RPM"`, `emphasized = false`) → `valueSp >= 50f`, `unitSp >= 17f`.
- `midRideDigitChanges_doNotCauseFontJitter`:
  - `"8"`, `"78"`, `"125"` with `"RPM"` on `184×165 dp` produce identical `StatTextSizing`.
  - `"00:00"`, `"24:15"`, `"59:59"` with `unitText = null` on `184×165 dp` produce identical `StatTextSizing`.
- `longDurationAndLocalizedUnits_fitWithinCardWidthBudget`:
  - For each `(widthDp, value, unit)` in `(184f, "1:23:45", null)`, `(156f, "128.4", "km/h")`, `(156f, "120", "U/min")`, `(156f, "999.9", "km")` at `heightDp = 120f`, `fontScale = 1f`:
    - `valueSp` for `"1:23:45"` is strictly less than `valueSp` for `"24:15"` on `156×120 dp`.
    - Estimated rendered line width (`valueWidthDp + gap + unitWidthDp`, using `0.64f` em per digit/letter and `0.36f` em per `.`/`:`) is `<= widthDp - 2 * horizontalPaddingDp`.
- `elevatedFontScale_normalizesRenderedDpWithinCardBounds`:
  - Across `fontScale` in `listOf(1.0f, 1.3f, 1.5f, 2.0f)` on `184×140 dp` with `"26.4"` + `"km/h"`:
    - `sizing.valueSp * fontScale` stays within `[20f, 90f]` and estimated rendered width `<= 184f - 2 * sizing.horizontalPaddingDp`.
    - Rendered value height (`sizing.valueSp * fontScale * 1.05f`) + rendered title height (`sizing.titleSp * fontScale * 1.25f`) + `2 * sizing.verticalPaddingDp` `<= 140f`.
  - Same check for `computeResistanceSizing` across `fontScale` in `listOf(1.0f, 1.5f, 2.0f)` on both `510×295 dp` (`horizontalControls = true`) and `380×520 dp` (`horizontalControls = false`).
- `resistanceSizing_scalesReadoutAndIconsAcrossOrientations`:
  - Landscape phone (`510×295 dp`, `horizontalControls = true`, `fontScale = 1f`) → `readoutSp >= 92f`, `iconDp >= 64f`.
  - Portrait phone (`380×520 dp`, `horizontalControls = false`, `fontScale = 1f`) → `readoutSp >= 100f`, `iconDp >= 68f`.
  - Tablet landscape (`520×620 dp`, `horizontalControls = false`, `fontScale = 1f`) → `readoutSp >= 120f`, `iconDp >= 76f`.
- `tinyAndZeroContainers_clampSafelyWithoutNaNOrInversion`:
  - For `(100f, 64f)` and `(0f, 0f)` on both `computeStatTextSizing` and `computeResistanceSizing`: all returned floats are finite (`!isNaN()`), positive, and for stats `valueSp > unitSp` and `valueSp > titleSp`.

- [ ] **Step 2: Run the new test to verify it fails**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.ride.RideSizingTest"`
Expected: FAIL with unresolved references (`computeStatTextSizing`, `computeResistanceSizing`).

- [ ] **Step 3: Implement `RideSizing.kt`**

Create `app/src/main/java/com/domex/bike/ui/ride/RideSizing.kt` with the exact signatures from **Interfaces** above and these sizing rules:
- Guard `safeWidth = cardWidthDp.coerceAtLeast(1f)`, `safeHeight = cardHeightDp.coerceAtLeast(1f)`, `safeFontScale = fontScale.coerceAtLeast(1f)`.
- `estimateTextEmWidth(text: String): Float` — sums `0.36f` for `.` and `:`, `0.64f` for all other characters.
- In `computeStatTextSizing`:
  - `horizontalPaddingDp = if (safeWidth < 150f || safeHeight < 105f) 10f else 14f`
  - `verticalPaddingDp = if (safeHeight < 110f) 8f else 12f`
  - Keep title compact and cap its rendered dp size: `targetTitleDp = if (emphasized && safeWidth >= 180f) 14f else 13f`, `titleSp = (targetTitleDp / safeFontScale).coerceIn(10f / safeFontScale, targetTitleDp)`.
  - Stable reference width (prevents mid-ride jitter):
    - `effectiveValueEm = maxOf(estimateTextEmWidth(valueText), if (unitText == null) 2.92f else 1.92f)`
    - `unitRatio = 0.35f`
    - `unitEmInValueScale = if (unitText.isNullOrEmpty()) 0f else estimateTextEmWidth(unitText) * unitRatio`
    - `unitGapDp = if (unitText.isNullOrEmpty()) 0f else 6f`
  - Available interior budget:
    - `usableWidthDp = (safeWidth - 2f * horizontalPaddingDp - unitGapDp).coerceAtLeast(24f) * 0.94f`
    - `titleBlockDp = titleSp * safeFontScale * 1.3f + 4f`
    - `usableHeightDp = (safeHeight - 2f * verticalPaddingDp - titleBlockDp).coerceAtLeast(24f)`
  - Compute target rendered dp size:
    - `maxByWidthDp = usableWidthDp / (effectiveValueEm + unitEmInValueScale)`
    - `maxByHeightDp = usableHeightDp * if (emphasized) 0.76f else 0.72f`
    - `maxCeilingDp = if (emphasized) 76f else 62f`
    - `valueDp = minOf(maxByWidthDp, maxByHeightDp, maxCeilingDp).coerceAtLeast(20f)`
    - `unitDp = (valueDp * unitRatio).coerceIn(11f, (valueDp * 0.65f).coerceAtLeast(11f))`
  - Convert to `sp` by dividing by `safeFontScale`, ensuring `valueSp > unitSp` and `valueSp > titleSp`.
- In `computeResistanceSizing`:
  - `labelTargetDp = if (horizontalControls) 13f else 14f`, `labelSp = (labelTargetDp / safeFontScale).coerceAtLeast(10f)`.
  - Fixed 2-digit reference width `readoutEm = 1.28f` (so `9 → 10` never jitters).
  - Reserve header (`~22 dp`), slider + end labels (`~66 dp`), adjusting hint (`~22 dp`), and padding/gaps (`~30 dp` horizontal / `~42 dp` vertical):
    - When `horizontalControls`:
      - `middleRowH = (safeHeight - 118f).coerceAtLeast(64f)`
      - `centerW = ((safeWidth - 32f - 20f) * 0.38f).coerceAtLeast(48f)`
      - `buttonW = ((safeWidth - 32f - 20f) * 0.31f).coerceAtLeast(48f)`
      - `readoutDp = minOf(centerW * 0.90f / readoutEm, (middleRowH - 22f).coerceAtLeast(36f) * 0.80f).coerceIn(42f, 128f)`
      - `iconDp = (minOf(buttonW, middleRowH) * 0.48f).coerceIn(44f, 84f)`
    - When `!horizontalControls`:
      - `interiorH = (safeHeight - 130f).coerceAtLeast(120f)`
      - `readoutBandH = interiorH * 0.42f`
      - `buttonBandH = interiorH * 0.58f`
      - `innerW = (safeWidth - 40f).coerceAtLeast(96f)`
      - `buttonW = ((innerW - 16f) * 0.5f).coerceAtLeast(48f)`
      - `readoutDp = minOf(innerW * 0.85f / readoutEm, (readoutBandH - 22f).coerceAtLeast(44f) * 0.84f).coerceIn(52f, 156f)`
      - `iconDp = (minOf(buttonW, buttonBandH) * 0.46f).coerceIn(48f, 88f)`
  - Return `ResistanceSizing(labelSp = labelSp, readoutSp = readoutDp / safeFontScale, iconDp = iconDp)`.

- [ ] **Step 4: Run `RideSizingTest` to verify it passes**

Run: `./gradlew testDebugUnitTest --tests "com.domex.bike.ui.ride.RideSizingTest"`
Expected: PASS (all tests green).

- [ ] **Step 5: Commit Task 1**

```bash
git add app/src/main/java/com/domex/bike/ui/ride/RideSizing.kt app/src/test/java/com/domex/bike/ui/ride/RideSizingTest.kt
git commit -m "feat: add container-driven ride sizing helpers"
```

---

### Task 2: Responsive `ResistanceControlCard` (Bigger `-`/`+`, Larger Readout, Remove `Lvl X/15`)

**Files:**
- Modify: `app/src/main/java/com/domex/bike/ui/ride/ResistanceControlCard.kt`

**Interfaces:**
- Consumes: `computeResistanceSizing(cardWidthDp: Float, cardHeightDp: Float, horizontalControls: Boolean, fontScale: Float): ResistanceSizing` from Task 1.
- Produces: unchanged public signature `fun ResistanceControlCard(targetResistance: Int, reportedResistance: Int, enabled: Boolean, horizontalControls: Boolean, onStepResistance: (Int) -> Unit, onSetResistance: (Int) -> Unit, modifier: Modifier = Modifier)`.

- [ ] **Step 1: Update `ResistanceControlCard.kt` layout and sizing**

In `app/src/main/java/com/domex/bike/ui/ride/ResistanceControlCard.kt`:
- Read `val fontScale = LocalDensity.current.fontScale` and compute:
  `val sizing = computeResistanceSizing(cardWidthDp = maxWidth.value, cardHeightDp = if (hasBoundedHeight) maxHeight.value else 360f, horizontalControls = horizontalControls, fontScale = fontScale)`
- **Header row:** Remove the `Surface` / `R.string.resistance_level_of_max` pill completely; keep only the uppercase `RESISTANCE` `Text` aligned start, sized with `sizing.labelSp.sp`.
- **Horizontal mode (`horizontalControls = true`):**
  - Remove the `cardMaxHeight >= 200.dp` guard on `Modifier.weight(1f)` — whenever `hasBoundedHeight`, give the `[ - ] [ readout ] [ + ]` `Row` `Modifier.fillMaxWidth().weight(1f)`.
  - Set `-` and `+` `ResistanceStepButton` modifiers to:
    `Modifier.weight(0.31f).then(if (hasBoundedHeight) Modifier.fillMaxHeight().heightIn(min = 96.dp) else Modifier.height(112.dp))` (removing `max = 128.dp` so buttons fill the full row height).
  - Set the middle readout `Column` to `Modifier.weight(0.38f)`.
- **Vertical mode (`horizontalControls = false`):**
  - Use `Arrangement.spacedBy(if (tightVertical) 8.dp else 12.dp)` on the outer `Column` (instead of `Arrangement.SpaceBetween`) so space goes into the readout and buttons rather than blank gaps.
  - Readout `Column`: `Modifier.fillMaxWidth().then(if (hasBoundedHeight) Modifier.weight(0.42f) else Modifier)`.
  - Buttons `Row`: `Modifier.fillMaxWidth().then(if (hasBoundedHeight) Modifier.weight(0.58f) else Modifier.height(136.dp))`, `horizontalArrangement = Arrangement.spacedBy(16.dp)`, with each `ResistanceStepButton` using `Modifier.weight(1f).fillMaxHeight().heightIn(min = 96.dp)`.
- Update `ResistanceReadout` to take `fontSizeSp: Float` (using `fontSize = fontSizeSp.sp`, `lineHeight = (fontSizeSp * 1.04f).sp`, `softWrap = false`, `maxLines = 1`) instead of hardcoded `52/64/92.sp`.
- Update `ResistanceStepButton` to accept `iconSizeDp: Float` (`Modifier.size(iconSizeDp.dp)` instead of fixed `48.dp`).
- Leave `Slider`, `SliderDefaults.Thumb`, `SliderDefaults.Track`, and the `1` / `15` end labels unchanged.

- [ ] **Step 2: Build and run all JVM unit tests**

Run: `./gradlew testDebugUnitTest`
Expected: BUILD SUCCESSFUL, all unit tests pass.

- [ ] **Step 3: Commit Task 2**

```bash
git add app/src/main/java/com/domex/bike/ui/ride/ResistanceControlCard.kt
git commit -m "feat: scale resistance buttons and readout to fill card space"
```

---

### Task 3: Glanceable Stat Cards & Refined Stacked `SessionControlsRow`

**Files:**
- Modify: `app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt`

**Interfaces:**
- Consumes: `computeStatTextSizing(cardWidthDp: Float, cardHeightDp: Float, fontScale: Float, valueText: String, unitText: String?, emphasized: Boolean): StatTextSizing` from Task 1.
- Produces:
  - `PrimaryStatCard`, `TimeStatCard`, `FullStatsGrid`, `SessionControlsRow` (keep existing `compact: Boolean = false` and `stacked: Boolean = false` defaults temporarily in this task so `RideScreen.kt` compiles cleanly before Task 4 cleans up call sites).

- [ ] **Step 1: Update `PrimaryStatCard`, `TimeStatCard`, `MetricTileCard`, and `SessionControlsRow` in `RideMetricsComponents.kt`**

In `app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt`:
- **`PrimaryStatCard`:**
  - Keep `val tapHint = stringResource(R.string.hint_tap_to_cycle)` inside `semantics { onClick(label = tapHint) { ... } }`, and **remove** the visible bottom `"Tap to switch"` `Text`.
  - Inside `BoxWithConstraints(Modifier.fillMaxSize())`, resolve `val unitText = stat.unitRes?.let { stringResource(it) }` and call `computeStatTextSizing(cardWidthDp = maxWidth.value, cardHeightDp = maxHeight.value, fontScale = LocalDensity.current.fontScale, valueText = stat.value, unitText = unitText, emphasized = true)`.
  - Render a `Column` with padding `horizontal = sizing.horizontalPaddingDp.dp, vertical = sizing.verticalPaddingDp.dp`:
    - Top `Row`: uppercase stat label (`fontSize = sizing.titleSp.sp`, `maxLines = 1`, `TextOverflow.Ellipsis`, `Modifier.weight(1f)`) + `Icons.Rounded.SwapHoriz` (`18.dp`).
    - Body `Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart)`: `Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp))` with bold `tnum` value (`fontSize = sizing.valueSp.sp`, `lineHeight = (sizing.valueSp * 1.04f).sp`, `maxLines = 1`, `softWrap = false`) and optional unit (`fontSize = sizing.unitSp.sp`, `fontWeight = FontWeight.SemiBold`, `maxLines = 1`, `softWrap = false`, small baseline padding `bottom = (sizing.valueSp * 0.08f).dp`).
- **`TimeStatCard`:**
  - Remove the bottom `Spacer(14.dp)`.
  - Inside `BoxWithConstraints(Modifier.fillMaxSize())`, call `computeStatTextSizing(cardWidthDp = maxWidth.value, cardHeightDp = maxHeight.value, fontScale = LocalDensity.current.fontScale, valueText = formatted, unitText = null, emphasized = true)`.
  - Render the same top label + `Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart)` bold `tnum` value layout.
- **`MetricTileCard`:**
  - Wrap card interior in `BoxWithConstraints(Modifier.fillMaxSize())` and call `computeStatTextSizing(cardWidthDp = maxWidth.value, cardHeightDp = maxHeight.value, fontScale = LocalDensity.current.fontScale, valueText = stat.value, unitText = unitText, emphasized = false)`.
  - Render compact uppercase title at top (`sizing.titleSp.sp`, `maxLines = 1`, `TextOverflow.Ellipsis`) and vertically centered bold `tnum` value (`sizing.valueSp.sp`, `maxLines = 1`, `softWrap = false`) + unit (`sizing.unitSp.sp`, `maxLines = 1`, `softWrap = false`) in `Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart)`.
- **`SessionControlsRow` (stacked branch):**
  - Wrap the stacked `Column` in `BoxWithConstraints` so when the cell is roomy (`maxHeight >= 130.dp && maxWidth >= 150.dp`, e.g., portrait phone `2×4` and tablet `3×2`), buttons use `MaterialTheme.typography.titleMedium` + `20.dp` icons, while tighter cells (landscape phone `4×2`) keep `MaterialTheme.typography.labelLarge` + `18.dp` icons with `maxLines = 1`, `TextOverflow.Ellipsis` (keeping German `"Zurücksetzen"` cleanly unclipped).
  - Keep Pause/Reset `min = 48.dp` height floor, `weight(1f)` per button, and existing `ResetSessionDialog` behavior unchanged.

- [ ] **Step 2: Build and run all JVM unit tests**

Run: `./gradlew testDebugUnitTest`
Expected: BUILD SUCCESSFUL, all unit tests pass.

- [ ] **Step 3: Commit Task 3**

```bash
git add app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt
git commit -m "feat: scale stat card numbers and units dynamically and declutter hints"
```

---

### Task 4: Unified Regular Grids & Rebalanced Splits in `RideScreen`

**Files:**
- Modify: `app/src/main/java/com/domex/bike/ui/ride/RideScreen.kt`
- Modify: `app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt` (remove dead `compact` and non-stacked `SessionControlsRow` branches once all call sites are migrated)
- Test: `app/src/test/java/com/domex/bike/ui/ride/RideLayoutModeTest.kt` (verify existing thresholds continue to pass)

**Interfaces:**
- Consumes: `PrimaryStatCard`, `TimeStatCard`, `FullStatsGrid`, `SessionControlsRow` from Task 3; `ResistanceControlCard` from Task 2; `resolveRideLayoutMode`, `shouldScrollLandscapePhone`, `resolveTabletLayoutConfig` from `RideLayoutMode.kt`.
- Produces: Final simplified signatures in `RideMetricsComponents.kt` (no unused `compact` on `PrimaryStatCard`/`TimeStatCard`; `SessionControlsRow` always renders its stacked tile layout).

- [ ] **Step 1: Update `RideScreen.kt` across all four layouts**

In `app/src/main/java/com/domex/bike/ui/ride/RideScreen.kt`:
- **`PortraitPhoneRideLayout` — Page 0 (Ride):**
  - Change top stat row / resistance card vertical weights from `0.32f` / `0.68f` to `0.28f` / `0.72f`.
- **`PortraitPhoneRideLayout` — Page 1 (Stats):**
  - Remove the separate bottom `SessionControlsRow`.
  - Pass `controlsSlot = { slotModifier -> SessionControlsRow(..., modifier = slotModifier) }` directly into `FullStatsGrid(columns = 2, includeTime = true, fillRows = canFillRows, ...)` so the 7 metrics + Pause/Reset form a symmetric `2×4` grid filling the page.
- **`LandscapePhoneRideLayout` — Page 0 (Ride):**
  - Keep `0.58f` Resistance / `0.42f` stacked stats split; remove `compact = true` from `PrimaryStatCard` and `TimeStatCard` so `BoxWithConstraints` scales them up to fill the wide right column.
- **`LandscapePhoneRideLayout` — Page 1 (Stats):**
  - Keep the existing `4×2` `FullStatsGrid` with `controlsSlot`.
- **`TabletRideLayout` — Portrait (`layoutConfig.isPortrait == true`):**
  - Remove the separate bottom `SessionControlsRow`.
  - Pass `controlsSlot = { slotModifier -> SessionControlsRow(..., modifier = slotModifier) }` into `FullStatsGrid(columns = 3, includeTime = false, excludedStat = uiState.preferences.primaryStat, fillRows = !useScrollFallback, ...)` so 5 remaining stats + Pause/Reset form a symmetric `3×2` grid.
  - When `!useScrollFallback`, use balanced proportional weights: top stat row `Modifier.weight(0.20f)`, `ResistanceControlCard` `Modifier.weight(0.46f)`, bottom `FullStatsGrid` `Modifier.weight(0.34f)` (removing `heightIn(min = 128.dp, max = 160.dp)`). When `useScrollFallback`, keep explicit heights (`140.dp` top row, `if (horizontalResistance) 236.dp else 360.dp` resistance card, natural `FullStatsGrid` height).
- **`TabletRideLayout` — Landscape (`layoutConfig.isPortrait == false`):**
  - Remove the separate bottom `SessionControlsRow`.
  - Pass `controlsSlot` into `FullStatsGrid(columns = 3, includeTime = false, excludedStat = uiState.preferences.primaryStat, ...)` so the right pane holds a top highlight row + a symmetric `3×2` grid.
  - When `!useOuterScroll`, replace the top row's `heightIn(min = 124.dp, max = 164.dp)` with `Modifier.weight(0.36f)` and give the `3×2` `FullStatsGrid` container `Modifier.weight(0.64f)`. When `useOuterScroll`, give the top row `Modifier.height(148.dp)` and let `FullStatsGrid(fillRows = false)` size its 2 rows cleanly.
- Clean up `RideMetricsComponents.kt` to remove the now-unused `compact` parameter on `PrimaryStatCard`/`TimeStatCard` and the dead non-stacked branch of `SessionControlsRow` (keeping `compact` on `FullStatsGrid` only for grid spacing `10.dp` vs `12.dp`).

- [ ] **Step 2: Run full JVM test suite and assemble debug APK**

Run: `./gradlew testDebugUnitTest assembleDebug`
Expected: BUILD SUCCESSFUL, all tests in `RideSizingTest`, `RideLayoutModeTest`, and the rest of the suite pass, and `app/build/outputs/apk/debug/app-debug.apk` builds cleanly.

- [ ] **Step 3: Commit Task 4**

```bash
git add app/src/main/java/com/domex/bike/ui/ride/RideScreen.kt app/src/main/java/com/domex/bike/ui/ride/RideMetricsComponents.kt
git commit -m "feat: unify rectangular stats grids and rebalance ride screen splits"
```

---

## Verification Checklist (Post-Implementation)

- [ ] Run `./gradlew testDebugUnitTest assembleDebug` and confirm exit code 0 with zero warnings/errors introduced in `ui/ride/`.
- [ ] Optional visual check on local emulator (`scripts/emulator.sh`) with Demo Bike across phone portrait, phone landscape, tablet portrait, tablet landscape, and German locale (`de`) to confirm `-`/`+` fill height, numbers + units dominate cards, `Lvl X/15` and `Tap to switch` are gone, top app bar is unchanged, and German labels/units (`Geschwindigkeit`, `U/min`, `Zurücksetzen`) fit cleanly.
