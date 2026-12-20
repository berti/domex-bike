# Ride & Stats Screen UI Ergonomics — Design Spec

**Date:** 2026-12-20  
**Scope:** Small change (`ui/ride/` layout, sizing helpers, and JVM tests)  
**Target Devices:** Pixel 9, Pixel 10 Pro XL, Galaxy Tab S10 FE (portrait & landscape)

---

## Intent & Why

Domex Bike sits on top of the bike console and is used while seated and pedaling. Today, hardcoded button height caps (`84 dp` in landscape, `92–108 dp` in portrait), small stat numbers (`20–44 sp`), and `SpaceBetween` card layouts leave large pockets of dead space—especially in landscape—making numbers harder to read at a glance and `-`/`+` buttons smaller than they need to be. This change reclaims that space so resistance controls are oversized tap targets and ride metrics are glanceable from a distance across phones and tablets.

---

## Goals, Non-Goals, and Anti-Goals

### Goals
- **Much bigger `-`/`+` buttons:** Stretch vertically to use the available height—filling the full middle row in landscape (with a slight width bump) and growing proportionally in portrait and tablet layouts instead of capping at `84–108 dp`.
- **Glanceable numbers & units:** Scale resistance readout and stat values/units substantially larger across both the main ride screen and stats screen, prioritizing **number + unit** over stat titles (which can stay compact and secondary).
- **Cleaner cards:** Remove the redundant `Lvl X/15` pill from `ResistanceControlCard` (keeping `1`/`15` slider bounds) and drop the visible `"Tap to switch"` footer from `PrimaryStatCard` (relying on the existing top-right swap icon, while keeping `hint_tap_to_cycle` for accessibility `onClick` semantics).
- **Regular unified stats grids:** Place stacked Pause/Reset buttons in the final cell of the stats grid across all four formats (`2×4` phone portrait, `4×2` phone landscape, `3×2` tablet landscape & portrait), eliminating uneven orphan rows and the separate bottom control bar.

### Non-Goals
- Changing the top app bar text, height, or actions.
- Resizing the resistance slider or enlarging Pause/Reset beyond fitting cleanly in their stacked grid cell.
- Changes to BLE, `RideSessionManager`, preferences, Connect screen, or Settings screen.
- Upgrading Compose BOM (`2024.10.01`) or `compileSdk` (`34`).

### Anti-Goals
- Clipping, wrapping, or colliding on long values (`1:23:45`, `128.4 km/h`), longer localized labels/units (German `Geschwindigkeit`, `U/min`, `Zurücksetzen`; Spanish `Frec. cardíaca`), or elevated Android system font scales.
- Breaking scroll fallbacks on unusually short or split-screen viewports.
- Mid-ride font-size jitter as values tick between 2 and 3 digits.

---

## Constraints

- **Stack:** Kotlin, Jetpack Compose BOM `2024.10.01` (Compose 1.7.x; no `TextAutoSize`), Material 3, `compileSdk = 34`, JVM-only unit tests in `app/src/test`.
- **Shared components:** `ResistanceControlCard`, `PrimaryStatCard`, `TimeStatCard`, `FullStatsGrid`/`MetricTileCard`, and `SessionControlsRow` serve portrait phone, landscape phone, portrait tablet, and landscape tablet simultaneously.
- **Locales:** Must stay clean across `values` (English), `values-de` (German), and `values-es` (Spanish).

---

## Approaches Considered

### Approach A: Container-Driven Pure Sizing Helpers + `BoxWithConstraints` *(Selected)*
Compute font sizes, button proportions, and icon sizes from each card's measured `maxWidth`, `maxHeight`, `fontScale`, and value/unit length using pure Kotlin helpers (mirroring `RideLayoutMode.kt` / `RideLayoutModeTest.kt`), paired with Compose flex weights / `fillMaxHeight()` for `-`/`+` buttons.
- **Trade-offs:** Leaves a small (~5–10%) safety margin compared to pixel-exact glyph measurement, in exchange for zero runtime measurement overhead, smooth adaptation across Pixel 9, Pixel 10 Pro XL, Tab S10 FE, display zoom, and split-screen, steady non-jittery numbers, and full JVM unit testability.

### Approach B: Exact Glyph Auto-Fit via `rememberTextMeasurer()`
Use `rememberTextMeasurer()` inside `BoxWithConstraints` to step down from a max size until the rendered value + unit fits on one line.
- **Trade-offs:** Squeezes out the last few percent of size for any font/locale, but adds Compose-side measurement plumbing that can't be JVM unit-tested and requires stable reference strings to prevent mid-ride size jumps.

### Approach C: Fixed Size Presets per Layout Mode
Define static `dp`/`sp` lookup tables for each of the four layout modes.
- **Trade-offs:** Smallest diff, but rigid across Pixel 9 vs. Pixel 10 Pro XL, tablet display zoom, and split-screen viewports.

**Decision:** Selected **Approach A** for clean fit with the existing `BoxWithConstraints` + JVM-tested helper architecture, smooth scaling across all three devices, and easy future tuning.

---

## Decided Layout & UI Behavior

- **Main Ride — Phone Landscape (`horizontalControls = true`):**
  - Keep `58%` Resistance / `42%` stacked Primary Stat + Total Time split.
  - Inside `ResistanceControlCard`: remove `Lvl X/15` pill; keep `RESISTANCE` label and slider with `1`/`15` end labels; let the `[ - ] [ readout ] [ + ]` row take `weight(1f)` with `-` and `+` filling the full row height (`fillMaxHeight()`, `heightIn(min = 96.dp)`, no `128.dp` cap) and nudged to `31% / 38% / 31%` width *(proposed & confirmed in mockups)*.
  - Remove the `compact` size ceiling on right-column `PrimaryStatCard` and `TimeStatCard` so numbers + units fill their wide landscape cards.
- **Main Ride — Phone Portrait (`horizontalControls = false`):**
  - Rebalance vertical split from `32/68` to `28/72` *(proposed & confirmed in mockups)* so top stat cards stay punchy with large numbers while the resistance card gets extra room.
  - Inside `ResistanceControlCard`: remove `Lvl X/15` pill; share vertical space between readout (`~38–42%`) and `-`/`+` buttons (`~46–50%`) using flex weights instead of capping buttons at `92–108 dp`.
- **Stat Cards (`PrimaryStatCard`, `TimeStatCard`, `MetricTileCard`):**
  - Remove `"Tap to switch"` text from `PrimaryStatCard` (and matching bottom `Spacer` in `TimeStatCard`); keep top-right swap icon and TalkBack `hint_tap_to_cycle` action label.
  - Keep stat titles compact at the top; vertically center a bold, oversized number + clearly legible unit in the remaining card area.
- **Unified Regular Stats Grids (All Formats):**
  - **Phone Portrait Stats:** `2×4` grid (7 metrics + stacked Pause/Reset in cell 8); remove separate bottom `SessionControlsRow`.
  - **Phone Landscape Stats:** `4×2` grid (7 metrics + stacked Pause/Reset in cell 8).
  - **Tablet Landscape & Portrait:** `3×2` grid (5 remaining metrics + stacked Pause/Reset in cell 6); remove separate bottom `SessionControlsRow` and relax overly tight top-stat `max = 160/164 dp` caps where appropriate so the 10.9" screen breathes naturally.

---

## Left to the Builder

- Exact sizing equations, clamping bounds, icon sizing, and safety margins in `RideSizing.kt`, verified with JVM unit tests covering Pixel 9, Pixel 10 Pro XL, Tab S10 FE, long durations (`1:23:45`), multi-digit values, `fontScale > 1f`, and German/Spanish units (`U/min`, `km/h`).
- Inner card padding, corner radii, and spacing tweaks to keep visual rhythm crisp without dead space.
- Updating scroll fallback thresholds in `RideLayoutMode.kt` / `RideScreen.kt` to match the unified grid (and removing any dead non-stacked `SessionControlsRow` code if unused).
- Visual verification on local phone and tablet emulators (portrait & landscape, Demo Bike, and German locale check).
