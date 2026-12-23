package com.domex.bike.ui.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.domex.bike.R
import com.domex.bike.workout.ActiveWorkoutState
import com.domex.bike.workout.WorkoutCatalog
import com.domex.bike.workout.WorkoutDifficulty
import com.domex.bike.workout.WorkoutPlan
import com.domex.bike.workout.WorkoutPreset
import com.domex.bike.workout.WorkoutPresetId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutPickerScreen(
    isTablet: Boolean,
    controlsEnabled: Boolean,
    activeWorkout: ActiveWorkoutState?,
    onClose: () -> Unit,
    onStartWorkout: (WorkoutPlan) -> Unit,
    modifier: Modifier = Modifier
) {
    val presets = WorkoutCatalog.presets
    var selectedPresetId by rememberSaveable {
        mutableStateOf(activeWorkout?.plan?.presetId ?: presets.first().id)
    }
    var showingDetailOnPhone by rememberSaveable { mutableStateOf(false) }

    val selectedDurationByPreset = remember {
        mutableStateMapOf<WorkoutPresetId, String>().apply {
            activeWorkout?.plan?.let { put(it.presetId, it.durationOption.id) }
        }
    }
    val selectedDifficultyByPreset = remember {
        mutableStateMapOf<WorkoutPresetId, WorkoutDifficulty>().apply {
            activeWorkout?.plan?.let { put(it.presetId, it.difficulty) }
        }
    }

    var pendingReplacePlan by remember { mutableStateOf<WorkoutPlan?>(null) }

    val handleBack = {
        if (!isTablet && showingDetailOnPhone) {
            showingDetailOnPhone = false
        } else {
            onClose()
        }
    }

    BackHandler(onBack = handleBack)

    val selectedPreset = WorkoutCatalog.preset(selectedPresetId)
    val selectedDurationId = selectedDurationByPreset[selectedPreset.id] ?: selectedPreset.defaultDurationId
    val selectedDifficulty = selectedDifficultyByPreset[selectedPreset.id] ?: selectedPreset.defaultDifficulty
    val selectedPlan = WorkoutCatalog.buildPlan(
        presetId = selectedPreset.id,
        durationId = selectedDurationId,
        difficulty = selectedDifficulty
    )

    val requestStartWorkout: (WorkoutPlan) -> Unit = { plan ->
        if (activeWorkout != null && activeWorkout.workoutElapsedSeconds > 0) {
            pendingReplacePlan = plan
        } else {
            onStartWorkout(plan)
        }
    }

    val topBarTitle = if (!isTablet && showingDetailOnPhone) {
        stringResource(workoutPresetTitleRes(selectedPreset.id))
    } else {
        stringResource(R.string.workout_picker_title)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight
        val compactTopBar = !isTablet && isLandscape

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    expandedHeight = if (compactTopBar) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                    title = {
                        Text(
                            text = topBarTitle,
                            style = if (compactTopBar) {
                                MaterialTheme.typography.titleMedium
                            } else {
                                MaterialTheme.typography.titleLarge
                            },
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = handleBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            }
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val contentIsLandscape = maxWidth > maxHeight
                if (isTablet) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        WorkoutCatalogList(
                            presets = presets,
                            selectedPresetId = selectedPresetId,
                            highlightSelection = true,
                            durationForPreset = { preset ->
                                selectedDurationByPreset[preset.id] ?: preset.defaultDurationId
                            },
                            difficultyForPreset = { preset ->
                                selectedDifficultyByPreset[preset.id] ?: preset.defaultDifficulty
                            },
                            onSelectPreset = { presetId -> selectedPresetId = presetId },
                            contentPadding = PaddingValues(bottom = 16.dp),
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight()
                        )
                        WorkoutDetailPane(
                            preset = selectedPreset,
                            plan = selectedPlan,
                            selectedDurationId = selectedDurationId,
                            selectedDifficulty = selectedDifficulty,
                            controlsEnabled = controlsEnabled,
                            onSelectDuration = { selectedDurationByPreset[selectedPreset.id] = it },
                            onSelectDifficulty = { selectedDifficultyByPreset[selectedPreset.id] = it },
                            onStartClick = { requestStartWorkout(selectedPlan) },
                            showHeaderTitle = true,
                            sideBySide = false,
                            modifier = Modifier
                                .weight(0.58f)
                                .fillMaxHeight()
                        )
                    }
                } else if (!showingDetailOnPhone) {
                    if (contentIsLandscape && maxWidth >= 560.dp) {
                        WorkoutCatalogGrid(
                            presets = presets,
                            durationForPreset = { preset ->
                                selectedDurationByPreset[preset.id] ?: preset.defaultDurationId
                            },
                            difficultyForPreset = { preset ->
                                selectedDifficultyByPreset[preset.id] ?: preset.defaultDifficulty
                            },
                            onSelectPreset = { presetId ->
                                selectedPresetId = presetId
                                showingDetailOnPhone = true
                            },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            WorkoutCatalogList(
                                presets = presets,
                                selectedPresetId = selectedPresetId,
                                highlightSelection = false,
                                durationForPreset = { preset ->
                                    selectedDurationByPreset[preset.id] ?: preset.defaultDurationId
                                },
                                difficultyForPreset = { preset ->
                                    selectedDifficultyByPreset[preset.id] ?: preset.defaultDifficulty
                                },
                                onSelectPreset = { presetId ->
                                    selectedPresetId = presetId
                                    showingDetailOnPhone = true
                                },
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 640.dp)
                            )
                        }
                    }
                } else {
                    val useTwoColumnDetail = contentIsLandscape && maxWidth >= 560.dp
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        WorkoutDetailPane(
                            preset = selectedPreset,
                            plan = selectedPlan,
                            selectedDurationId = selectedDurationId,
                            selectedDifficulty = selectedDifficulty,
                            controlsEnabled = controlsEnabled,
                            onSelectDuration = { selectedDurationByPreset[selectedPreset.id] = it },
                            onSelectDifficulty = { selectedDifficultyByPreset[selectedPreset.id] = it },
                            onStartClick = { requestStartWorkout(selectedPlan) },
                            showHeaderTitle = false,
                            sideBySide = useTwoColumnDetail,
                            modifier = if (useTwoColumnDetail) {
                                Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 640.dp)
                                    .padding(horizontal = 20.dp, vertical = 12.dp)
                            }
                        )
                    }
                }
            }
        }
    }

    val replaceTarget = pendingReplacePlan
    if (replaceTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingReplacePlan = null },
            title = { Text(text = stringResource(R.string.dialog_replace_workout_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = stringResource(R.string.dialog_replace_workout_message))
                    if (!controlsEnabled) {
                        Text(
                            text = stringResource(R.string.workout_picker_reconnecting_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = controlsEnabled,
                    onClick = {
                        pendingReplacePlan = null
                        onStartWorkout(replaceTarget)
                    }
                ) {
                    Text(text = stringResource(R.string.action_replace_workout))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplacePlan = null }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun WorkoutCatalogGrid(
    presets: List<WorkoutPreset>,
    durationForPreset: (WorkoutPreset) -> String,
    difficultyForPreset: (WorkoutPreset) -> WorkoutDifficulty,
    onSelectPreset: (WorkoutPresetId) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "subtitle", span = { GridItemSpan(2) }) {
            Text(
                text = stringResource(R.string.workout_picker_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 2.dp)
            )
        }
        items(items = presets, key = { it.id.name }) { preset ->
            val previewPlan = WorkoutCatalog.buildPlan(
                presetId = preset.id,
                durationId = durationForPreset(preset),
                difficulty = difficultyForPreset(preset)
            )
            WorkoutCatalogCard(
                preset = preset,
                plan = previewPlan,
                selected = false,
                compact = true,
                onClick = { onSelectPreset(preset.id) }
            )
        }
    }
}

@Composable
private fun WorkoutCatalogList(
    presets: List<WorkoutPreset>,
    selectedPresetId: WorkoutPresetId,
    highlightSelection: Boolean,
    durationForPreset: (WorkoutPreset) -> String,
    difficultyForPreset: (WorkoutPreset) -> WorkoutDifficulty,
    onSelectPreset: (WorkoutPresetId) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "subtitle") {
            Text(
                text = stringResource(R.string.workout_picker_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        items(items = presets, key = { it.id.name }) { preset ->
            val previewPlan = WorkoutCatalog.buildPlan(
                presetId = preset.id,
                durationId = durationForPreset(preset),
                difficulty = difficultyForPreset(preset)
            )
            WorkoutCatalogCard(
                preset = preset,
                plan = previewPlan,
                selected = highlightSelection && preset.id == selectedPresetId,
                compact = false,
                onClick = { onSelectPreset(preset.id) }
            )
        }
    }
}

@Composable
private fun WorkoutCatalogCard(
    preset: WorkoutPreset,
    plan: WorkoutPlan,
    selected: Boolean,
    compact: Boolean,
    onClick: () -> Unit
) {
    val resistanceRange = workoutResistanceRange(plan)
    val cadenceRange = workoutHeadlineCadenceRange(plan)
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = border,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 14.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(workoutPresetTitleRes(preset.id)),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                ) {
                    Text(
                        text = workoutDurationLabel(plan.durationOption),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = stringResource(workoutPresetTaglineRes(preset.id)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            WorkoutProfileChart(
                segments = plan.segments,
                effectiveResistanceAt = { index -> plan.segments[index].plannedResistance },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 36.dp else 44.dp)
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = workoutResistanceRangeLabel(resistanceRange),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.workout_cadence_range,
                        cadenceRange.first,
                        cadenceRange.last
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WorkoutDetailPane(
    preset: WorkoutPreset,
    plan: WorkoutPlan,
    selectedDurationId: String,
    selectedDifficulty: WorkoutDifficulty,
    controlsEnabled: Boolean,
    onSelectDuration: (String) -> Unit,
    onSelectDifficulty: (WorkoutDifficulty) -> Unit,
    onStartClick: () -> Unit,
    showHeaderTitle: Boolean,
    sideBySide: Boolean,
    modifier: Modifier = Modifier
) {
    val workRange = workoutWorkResistanceRange(plan)

    if (sideBySide) {
        // Landscape phone 2-column detail: fixed live preview on left, scrollable options + Start on right
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            WorkoutPreviewCard(
                preset = preset,
                plan = plan,
                showHeaderTitle = showHeaderTitle,
                fillHeight = true,
                compact = true,
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight()
            )
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    WorkoutCustomizationCard(
                        preset = preset,
                        selectedDurationId = selectedDurationId,
                        selectedDifficulty = selectedDifficulty,
                        workRange = workRange,
                        onSelectDuration = onSelectDuration,
                        onSelectDifficulty = onSelectDifficulty,
                        compact = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                StartWorkoutFooter(
                    controlsEnabled = controlsEnabled,
                    compact = true,
                    onStartClick = onStartClick
                )
            }
        }
    } else {
        // Portrait phone & Tablet detail: fixed preview on top, scrollable options in middle, pinned Start at bottom
        BoxWithConstraints(modifier = modifier) {
            val tightVertical = maxHeight < 480.dp
            val compactDetail = maxHeight < 620.dp
            if (tightVertical) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        WorkoutPreviewCard(
                            preset = preset,
                            plan = plan,
                            showHeaderTitle = showHeaderTitle,
                            fillHeight = false,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        WorkoutCustomizationCard(
                            preset = preset,
                            selectedDurationId = selectedDurationId,
                            selectedDifficulty = selectedDifficulty,
                            workRange = workRange,
                            onSelectDuration = onSelectDuration,
                            onSelectDifficulty = onSelectDifficulty,
                            compact = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    StartWorkoutFooter(
                        controlsEnabled = controlsEnabled,
                        compact = true,
                        onStartClick = onStartClick
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WorkoutPreviewCard(
                        preset = preset,
                        plan = plan,
                        showHeaderTitle = showHeaderTitle,
                        fillHeight = false,
                        compact = compactDetail,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        WorkoutCustomizationCard(
                            preset = preset,
                            selectedDurationId = selectedDurationId,
                            selectedDifficulty = selectedDifficulty,
                            workRange = workRange,
                            onSelectDuration = onSelectDuration,
                            onSelectDifficulty = onSelectDifficulty,
                            compact = compactDetail,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    StartWorkoutFooter(
                        controlsEnabled = controlsEnabled,
                        compact = false,
                        onStartClick = onStartClick
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkoutPreviewCard(
    preset: WorkoutPreset,
    plan: WorkoutPlan,
    showHeaderTitle: Boolean,
    fillHeight: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
                .padding(if (compact) 14.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
        ) {
            if (showHeaderTitle) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(workoutPresetTitleRes(preset.id)),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(workoutPresetTaglineRes(preset.id)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = stringResource(workoutPresetTaglineRes(preset.id)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val chartModifier = if (fillHeight) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .heightIn(min = 64.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .height(if (compact) 92.dp else 116.dp)
            }

            WorkoutProfileChart(
                segments = plan.segments,
                effectiveResistanceAt = { index -> plan.segments[index].plannedResistance },
                showGridLines = true,
                modifier = chartModifier
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = workoutDurationLabel(plan.durationOption),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = workoutResistanceRangeLabel(workoutResistanceRange(plan)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.workout_section_structure),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = workoutStructureSummary(plan),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (compact) 3 else 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutCustomizationCard(
    preset: WorkoutPreset,
    selectedDurationId: String,
    selectedDifficulty: WorkoutDifficulty,
    workRange: IntRange,
    onSelectDuration: (String) -> Unit,
    onSelectDifficulty: (WorkoutDifficulty) -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 14.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
        ) {
            Text(
                text = stringResource(R.string.workout_section_duration),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                preset.durationOptions.forEach { option ->
                    FilterChip(
                        selected = option.id == selectedDurationId,
                        onClick = { onSelectDuration(option.id) },
                        label = { Text(text = workoutDurationLabel(option)) }
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = stringResource(R.string.workout_section_difficulty),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                preset.difficultyOptions.forEach { difficulty ->
                    FilterChip(
                        selected = difficulty == selectedDifficulty,
                        onClick = { onSelectDifficulty(difficulty) },
                        label = { Text(text = stringResource(workoutDifficultyLabelRes(difficulty))) }
                    )
                }
            }

            Text(
                text = workoutWorkResistanceRangeLabel(workRange) +
                    " · " +
                    stringResource(R.string.workout_recovery_stays_low_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StartWorkoutFooter(
    controlsEnabled: Boolean,
    compact: Boolean,
    onStartClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (!controlsEnabled) {
            Text(
                text = stringResource(R.string.workout_picker_reconnecting_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
        Button(
            onClick = onStartClick,
            enabled = controlsEnabled,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 46.dp else 52.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null
            )
            Text(
                text = stringResource(R.string.action_start_workout),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}
