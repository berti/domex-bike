package com.domex.bike.ui.ride

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.domex.bike.R
import com.domex.bike.ble.ConnectionState
import com.domex.bike.session.TimerStatus
import com.domex.bike.ui.MainUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RideScreen(
    uiState: MainUiState,
    layoutMode: RideLayoutMode,
    ridePage: Int,
    onRidePageChange: (Int) -> Unit,
    showResetDialog: Boolean,
    onShowResetDialogChange: (Boolean) -> Unit,
    onStepResistance: (Int) -> Unit,
    onSetResistance: (Int) -> Unit,
    onCyclePrimaryStat: () -> Unit,
    onTogglePause: () -> Unit,
    onResetSession: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWorkoutPicker: () -> Unit,
    onEndWorkout: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session = uiState.session
    val activeWorkout = session.activeWorkout
    var showEndWorkoutDialog by rememberSaveable { mutableStateOf(false) }
    var showWorkoutRemaining by rememberSaveable { mutableStateOf(true) }
    val activeWorkoutKey = activeWorkout?.let {
        "${it.plan.presetId}:${it.plan.durationOption.id}:${it.plan.difficulty}"
    }
    LaunchedEffect(activeWorkoutKey) {
        showWorkoutRemaining = true
        if (activeWorkoutKey == null) {
            showEndWorkoutDialog = false
        }
    }
    val onEndWorkoutClick = {
        val currentWorkout = session.activeWorkout
        if (currentWorkout != null) {
            if (currentWorkout.workoutElapsedSeconds > 0) {
                showEndWorkoutDialog = true
            } else {
                onEndWorkout()
            }
        }
    }
    val onToggleTimeMode = {
        showWorkoutRemaining = !showWorkoutRemaining
    }

    val connectionState = session.connectionState
    val isReconnecting = connectionState is ConnectionState.Reconnecting
    val controlsEnabled = connectionState is ConnectionState.Connected
    val bikeName = when (connectionState) {
        is ConnectionState.Connected -> connectionState.deviceName
        is ConnectionState.Reconnecting -> connectionState.deviceName
        else -> stringResource(R.string.app_name)
    }
    val compactTopBar = layoutMode == RideLayoutMode.LANDSCAPE_PHONE

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = if (compactTopBar) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConnectionStatusDot(isReconnecting = isReconnecting)
                        Text(
                            text = bikeName,
                            style = if (compactTopBar) {
                                MaterialTheme.typography.titleMedium
                            } else {
                                MaterialTheme.typography.titleLarge
                            },
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        PausedStatusBadge(timerStatus = session.timerStatus)
                    }
                },
                actions = {
                    val topBarTextButtonColors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onBackground
                    )
                    if (layoutMode == RideLayoutMode.PORTRAIT_PHONE) {
                        IconButton(onClick = onOpenWorkoutPicker) {
                            Icon(
                                imageVector = Icons.Rounded.FitnessCenter,
                                contentDescription = stringResource(R.string.action_workouts)
                            )
                        }
                        IconButton(onClick = onDisconnect) {
                            Icon(
                                imageVector = Icons.Rounded.LinkOff,
                                contentDescription = stringResource(R.string.action_disconnect)
                            )
                        }
                    } else {
                        TextButton(
                            onClick = onOpenWorkoutPicker,
                            colors = topBarTextButtonColors
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FitnessCenter,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_workouts),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onDisconnect,
                            colors = topBarTextButtonColors
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LinkOff,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_disconnect),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.action_settings)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (connectionState is ConnectionState.Reconnecting) {
                ReconnectingBanner(
                    attempt = connectionState.attempt,
                    maxAttempts = connectionState.maxAttempts
                )
            }

            when (layoutMode) {
                RideLayoutMode.PORTRAIT_PHONE -> PortraitPhoneRideLayout(
                    uiState = uiState,
                    ridePage = ridePage,
                    onRidePageChange = onRidePageChange,
                    controlsEnabled = controlsEnabled,
                    showWorkoutRemaining = showWorkoutRemaining,
                    onToggleTimeMode = onToggleTimeMode,
                    onEndWorkoutClick = onEndWorkoutClick,
                    onStepResistance = onStepResistance,
                    onSetResistance = onSetResistance,
                    onCyclePrimaryStat = onCyclePrimaryStat,
                    onTogglePause = onTogglePause,
                    onResetSession = onResetSession,
                    onRequestResetDialog = { onShowResetDialogChange(true) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )

                RideLayoutMode.LANDSCAPE_PHONE -> LandscapePhoneRideLayout(
                    uiState = uiState,
                    ridePage = ridePage,
                    onRidePageChange = onRidePageChange,
                    controlsEnabled = controlsEnabled,
                    showWorkoutRemaining = showWorkoutRemaining,
                    onToggleTimeMode = onToggleTimeMode,
                    onEndWorkoutClick = onEndWorkoutClick,
                    onStepResistance = onStepResistance,
                    onSetResistance = onSetResistance,
                    onCyclePrimaryStat = onCyclePrimaryStat,
                    onTogglePause = onTogglePause,
                    onResetSession = onResetSession,
                    onRequestResetDialog = { onShowResetDialogChange(true) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )

                RideLayoutMode.TABLET -> TabletRideLayout(
                    uiState = uiState,
                    controlsEnabled = controlsEnabled,
                    showWorkoutRemaining = showWorkoutRemaining,
                    onToggleTimeMode = onToggleTimeMode,
                    onEndWorkoutClick = onEndWorkoutClick,
                    onStepResistance = onStepResistance,
                    onSetResistance = onSetResistance,
                    onCyclePrimaryStat = onCyclePrimaryStat,
                    onTogglePause = onTogglePause,
                    onResetSession = onResetSession,
                    onRequestResetDialog = { onShowResetDialogChange(true) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }

    if (showResetDialog) {
        ResetSessionDialog(
            isWorkoutActive = activeWorkout != null,
            onConfirm = {
                onShowResetDialogChange(false)
                onResetSession()
            },
            onDismiss = {
                onShowResetDialogChange(false)
            }
        )
    }

    if (showEndWorkoutDialog && activeWorkout != null) {
        EndWorkoutDialog(
            onConfirm = {
                showEndWorkoutDialog = false
                onEndWorkout()
            },
            onDismiss = {
                showEndWorkoutDialog = false
            }
        )
    }
}

@Composable
private fun ConnectionStatusDot(isReconnecting: Boolean) {
    val dotAlpha = if (isReconnecting) {
        val transition = rememberInfiniteTransition(label = "reconnectingDot")
        val alpha by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dotAlpha"
        )
        alpha
    } else {
        1f
    }

    Box(
        modifier = Modifier
            .size(10.dp)
            .alpha(dotAlpha)
            .clip(CircleShape)
            .background(
                if (isReconnecting) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.secondary
                }
            )
    )
}

@Composable
private fun PausedStatusBadge(timerStatus: TimerStatus) {
    val badgeTextRes = when (timerStatus) {
        TimerStatus.AUTO_PAUSED -> R.string.badge_auto_paused
        TimerStatus.MANUAL_PAUSED -> R.string.badge_paused
        TimerStatus.IDLE,
        TimerStatus.RUNNING -> null
    } ?: return

    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
    ) {
        Text(
            text = stringResource(badgeTextRes),
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun ReconnectingBanner(
    attempt: Int,
    maxAttempts: Int
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Text(
                text = stringResource(
                    R.string.status_reconnecting_attempt,
                    attempt,
                    maxAttempts
                ),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PortraitPhoneRideLayout(
    uiState: MainUiState,
    ridePage: Int,
    onRidePageChange: (Int) -> Unit,
    controlsEnabled: Boolean,
    showWorkoutRemaining: Boolean,
    onToggleTimeMode: () -> Unit,
    onEndWorkoutClick: () -> Unit,
    onStepResistance: (Int) -> Unit,
    onSetResistance: (Int) -> Unit,
    onCyclePrimaryStat: () -> Unit,
    onTogglePause: () -> Unit,
    onResetSession: () -> Unit,
    onRequestResetDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session = uiState.session
    val activeWorkout = session.activeWorkout
    val units = uiState.preferences.unitSystem
    val pagerState = rememberPagerState(
        initialPage = ridePage.coerceIn(0, 1),
        pageCount = { 2 }
    )
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            onRidePageChange(page)
        }
    }
    LaunchedEffect(ridePage) {
        val target = ridePage.coerceIn(0, 1)
        if (pagerState.currentPage != target && !pagerState.isScrollInProgress) {
            pagerState.scrollToPage(target)
        }
    }

    Column(modifier = modifier) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { page ->
            when (page) {
                0 -> {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        if (activeWorkout == null) {
                            val useScrollFallback = maxHeight < 500.dp
                            val contentModifier = if (useScrollFallback) {
                                Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            } else {
                                Modifier.fillMaxSize()
                            }
                            Column(
                                modifier = contentModifier,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (useScrollFallback) {
                                                Modifier.height(132.dp)
                                            } else {
                                                Modifier.weight(0.28f)
                                            }
                                        ),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PrimaryStatCard(
                                        primaryStat = uiState.effectivePrimaryStat,
                                        session = session,
                                        unitSystem = units,
                                        onCyclePrimaryStat = onCyclePrimaryStat,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                    TimeStatCard(
                                        elapsedSeconds = session.elapsedSeconds,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }

                                ResistanceControlCard(
                                    targetResistance = session.targetResistance,
                                    reportedResistance = session.telemetry.resistance,
                                    enabled = controlsEnabled,
                                    horizontalControls = false,
                                    onStepResistance = onStepResistance,
                                    onSetResistance = onSetResistance,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (useScrollFallback) {
                                                Modifier.height(360.dp)
                                            } else {
                                                Modifier.weight(0.72f)
                                            }
                                        )
                                )
                            }
                        } else {
                            val useScrollFallback = maxHeight < 520.dp
                            val contentModifier = if (useScrollFallback) {
                                Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            } else {
                                Modifier.fillMaxSize()
                            }
                            Column(
                                modifier = contentModifier,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (useScrollFallback) {
                                                Modifier.height(148.dp)
                                            } else {
                                                Modifier.weight(0.26f)
                                            }
                                        ),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PrimaryStatCard(
                                        primaryStat = uiState.effectivePrimaryStat,
                                        session = session,
                                        unitSystem = units,
                                        onCyclePrimaryStat = onCyclePrimaryStat,
                                        cadenceTargetRange = activeWorkout.currentSegment.cadenceRange,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                    TimeStatCard(
                                        elapsedSeconds = session.elapsedSeconds,
                                        workoutRemainingSeconds = activeWorkout.workoutRemainingSeconds,
                                        showWorkoutRemaining = showWorkoutRemaining,
                                        onToggleTimeMode = onToggleTimeMode,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }

                                ActiveWorkoutCard(
                                    activeWorkout = activeWorkout,
                                    onEndClick = onEndWorkoutClick,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (useScrollFallback) {
                                                Modifier.height(200.dp)
                                            } else {
                                                Modifier.weight(0.42f)
                                            }
                                        )
                                )

                                ResistanceControlCard(
                                    targetResistance = session.targetResistance,
                                    reportedResistance = session.telemetry.resistance,
                                    enabled = controlsEnabled,
                                    horizontalControls = true,
                                    showSlider = false,
                                    plannedResistanceDelta = activeWorkout.displayedResistanceDelta,
                                    onStepResistance = onStepResistance,
                                    onSetResistance = onSetResistance,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            if (useScrollFallback) {
                                                Modifier.height(156.dp)
                                            } else {
                                                Modifier.weight(0.32f)
                                            }
                                        )
                                )
                            }
                        }
                    }
                }

                else -> {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        val canFillRows = maxHeight >= 452.dp
                        FullStatsGrid(
                            session = session,
                            unitSystem = units,
                            columns = 2,
                            includeTime = true,
                            fillRows = canFillRows,
                            controlsSlot = { slotModifier ->
                                SessionControlsRow(
                                    timerStatus = session.timerStatus,
                                    elapsedSeconds = session.elapsedSeconds,
                                    onTogglePause = onTogglePause,
                                    onResetSession = onResetSession,
                                    onRequestResetDialog = onRequestResetDialog,
                                    modifier = slotModifier
                                )
                            },
                            modifier = if (canFillRows) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            }
                        )
                    }
                }
            }
        }

        PagerDotsIndicator(
            pageCount = 2,
            currentPage = pagerState.currentPage,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
        )
    }
}

@Composable
private fun LandscapePhoneRideLayout(
    uiState: MainUiState,
    ridePage: Int,
    onRidePageChange: (Int) -> Unit,
    controlsEnabled: Boolean,
    showWorkoutRemaining: Boolean,
    onToggleTimeMode: () -> Unit,
    onEndWorkoutClick: () -> Unit,
    onStepResistance: (Int) -> Unit,
    onSetResistance: (Int) -> Unit,
    onCyclePrimaryStat: () -> Unit,
    onTogglePause: () -> Unit,
    onResetSession: () -> Unit,
    onRequestResetDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session = uiState.session
    val activeWorkout = session.activeWorkout
    val units = uiState.preferences.unitSystem
    val pagerState = rememberPagerState(
        initialPage = ridePage.coerceIn(0, 1),
        pageCount = { 2 }
    )
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            onRidePageChange(page)
        }
    }
    LaunchedEffect(ridePage) {
        val target = ridePage.coerceIn(0, 1)
        if (pagerState.currentPage != target && !pagerState.isScrollInProgress) {
            pagerState.scrollToPage(target)
        }
    }

    Column(modifier = modifier) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { page ->
            when (page) {
                0 -> {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        if (activeWorkout == null) {
                            val useScrollFallback = shouldScrollLandscapePhone(maxHeight.value)
                            val rowModifier = if (useScrollFallback) {
                                Modifier
                                    .fillMaxWidth()
                                    .height(LANDSCAPE_PHONE_MIN_INNER_HEIGHT_DP.dp)
                            } else {
                                Modifier.fillMaxSize()
                            }
                            Box(
                                modifier = if (useScrollFallback) {
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                } else {
                                    Modifier.fillMaxSize()
                                }
                            ) {
                                Row(
                                    modifier = rowModifier,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ResistanceControlCard(
                                        targetResistance = session.targetResistance,
                                        reportedResistance = session.telemetry.resistance,
                                        enabled = controlsEnabled,
                                        horizontalControls = true,
                                        onStepResistance = onStepResistance,
                                        onSetResistance = onSetResistance,
                                        modifier = Modifier
                                            .weight(0.58f)
                                            .fillMaxHeight()
                                    )

                                    Column(
                                        modifier = Modifier
                                            .weight(0.42f)
                                            .fillMaxHeight(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        PrimaryStatCard(
                                            primaryStat = uiState.effectivePrimaryStat,
                                            session = session,
                                            unitSystem = units,
                                            onCyclePrimaryStat = onCyclePrimaryStat,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                        )
                                        TimeStatCard(
                                            elapsedSeconds = session.elapsedSeconds,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        } else {
                            // 3-column landscape workout layout: Resistance | Active Workout | Stats
                            val minWorkoutInnerHeightDp = 240f
                            val useScrollFallback = maxHeight.value < minWorkoutInnerHeightDp
                            val rowModifier = if (useScrollFallback) {
                                Modifier
                                    .fillMaxWidth()
                                    .height(minWorkoutInnerHeightDp.dp)
                            } else {
                                Modifier.fillMaxSize()
                            }
                            Box(
                                modifier = if (useScrollFallback) {
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState())
                                } else {
                                    Modifier.fillMaxSize()
                                }
                            ) {
                                Row(
                                    modifier = rowModifier,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    ResistanceControlCard(
                                        targetResistance = session.targetResistance,
                                        reportedResistance = session.telemetry.resistance,
                                        enabled = controlsEnabled,
                                        horizontalControls = false,
                                        showSlider = false,
                                        plannedResistanceDelta = activeWorkout.displayedResistanceDelta,
                                        onStepResistance = onStepResistance,
                                        onSetResistance = onSetResistance,
                                        modifier = Modifier
                                            .weight(0.27f)
                                            .fillMaxHeight()
                                    )

                                    ActiveWorkoutCard(
                                        activeWorkout = activeWorkout,
                                        onEndClick = onEndWorkoutClick,
                                        modifier = Modifier
                                            .weight(0.46f)
                                            .fillMaxHeight()
                                    )

                                    Column(
                                        modifier = Modifier
                                            .weight(0.27f)
                                            .fillMaxHeight(),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        PrimaryStatCard(
                                            primaryStat = uiState.effectivePrimaryStat,
                                            session = session,
                                            unitSystem = units,
                                            onCyclePrimaryStat = onCyclePrimaryStat,
                                            cadenceTargetRange = activeWorkout.currentSegment.cadenceRange,
                                            wideLayout = false,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                        )
                                        TimeStatCard(
                                            elapsedSeconds = session.elapsedSeconds,
                                            workoutRemainingSeconds = activeWorkout.workoutRemainingSeconds,
                                            showWorkoutRemaining = showWorkoutRemaining,
                                            onToggleTimeMode = onToggleTimeMode,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        val useScrollFallback = shouldScrollLandscapePhone(maxHeight.value)
                        Box(
                            modifier = if (useScrollFallback) {
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                            } else {
                                Modifier.fillMaxSize()
                            }
                        ) {
                            FullStatsGrid(
                                session = session,
                                unitSystem = units,
                                columns = 4,
                                includeTime = true,
                                compact = true,
                                fillRows = !useScrollFallback,
                                controlsSlot = { slotModifier ->
                                    SessionControlsRow(
                                        timerStatus = session.timerStatus,
                                        elapsedSeconds = session.elapsedSeconds,
                                        onTogglePause = onTogglePause,
                                        onResetSession = onResetSession,
                                        onRequestResetDialog = onRequestResetDialog,
                                        modifier = slotModifier
                                    )
                                },
                                modifier = if (useScrollFallback) {
                                    Modifier.fillMaxWidth()
                                } else {
                                    Modifier.fillMaxSize()
                                }
                            )
                        }
                    }
                }
            }
        }

        PagerDotsIndicator(
            pageCount = 2,
            currentPage = pagerState.currentPage,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
        )
    }
}

@Composable
private fun TabletRideLayout(
    uiState: MainUiState,
    controlsEnabled: Boolean,
    showWorkoutRemaining: Boolean,
    onToggleTimeMode: () -> Unit,
    onEndWorkoutClick: () -> Unit,
    onStepResistance: (Int) -> Unit,
    onSetResistance: (Int) -> Unit,
    onCyclePrimaryStat: () -> Unit,
    onTogglePause: () -> Unit,
    onResetSession: () -> Unit,
    onRequestResetDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session = uiState.session
    val activeWorkout = session.activeWorkout
    val units = uiState.preferences.unitSystem

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        val layoutConfig = resolveTabletLayoutConfig(
            innerWidthDp = maxWidth.value,
            innerHeightDp = maxHeight.value
        )

        if (layoutConfig.isPortrait) {
            if (activeWorkout == null) {
                val horizontalResistance = layoutConfig.horizontalResistance
                val useScrollFallback = layoutConfig.useScrollFallback
                val columnModifier = if (useScrollFallback) {
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                } else {
                    Modifier.fillMaxSize()
                }

                Column(
                    modifier = columnModifier,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (useScrollFallback) {
                                    Modifier.height(140.dp)
                                } else {
                                    Modifier.weight(0.20f)
                                }
                            ),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        PrimaryStatCard(
                            primaryStat = uiState.effectivePrimaryStat,
                            session = session,
                            unitSystem = units,
                            onCyclePrimaryStat = onCyclePrimaryStat,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        TimeStatCard(
                            elapsedSeconds = session.elapsedSeconds,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    ResistanceControlCard(
                        targetResistance = session.targetResistance,
                        reportedResistance = session.telemetry.resistance,
                        enabled = controlsEnabled,
                        horizontalControls = horizontalResistance,
                        onStepResistance = onStepResistance,
                        onSetResistance = onSetResistance,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (useScrollFallback) {
                                    Modifier.height(if (horizontalResistance) 236.dp else 360.dp)
                                } else {
                                    Modifier.weight(0.46f)
                                }
                            )
                    )

                    FullStatsGrid(
                        session = session,
                        unitSystem = units,
                        columns = 3,
                        includeTime = false,
                        excludedStat = uiState.effectivePrimaryStat,
                        fillRows = !useScrollFallback,
                        controlsSlot = { slotModifier ->
                            SessionControlsRow(
                                timerStatus = session.timerStatus,
                                elapsedSeconds = session.elapsedSeconds,
                                onTogglePause = onTogglePause,
                                onResetSession = onResetSession,
                                onRequestResetDialog = onRequestResetDialog,
                                modifier = slotModifier
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (useScrollFallback) Modifier else Modifier.weight(0.34f))
                    )
                }
            } else {
                val useWorkoutScrollFallback = maxHeight < 760.dp
                val columnModifier = if (useWorkoutScrollFallback) {
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                } else {
                    Modifier.fillMaxSize()
                }

                Column(
                    modifier = columnModifier,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (useWorkoutScrollFallback) {
                                    Modifier.height(148.dp)
                                } else {
                                    Modifier.weight(0.18f)
                                }
                            ),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        PrimaryStatCard(
                            primaryStat = uiState.effectivePrimaryStat,
                            session = session,
                            unitSystem = units,
                            onCyclePrimaryStat = onCyclePrimaryStat,
                            cadenceTargetRange = activeWorkout.currentSegment.cadenceRange,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        TimeStatCard(
                            elapsedSeconds = session.elapsedSeconds,
                            workoutRemainingSeconds = activeWorkout.workoutRemainingSeconds,
                            showWorkoutRemaining = showWorkoutRemaining,
                            onToggleTimeMode = onToggleTimeMode,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }

                    ActiveWorkoutCard(
                        activeWorkout = activeWorkout,
                        onEndClick = onEndWorkoutClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (useWorkoutScrollFallback) {
                                    Modifier.height(200.dp)
                                } else {
                                    Modifier.weight(0.28f)
                                }
                            )
                    )

                    ResistanceControlCard(
                        targetResistance = session.targetResistance,
                        reportedResistance = session.telemetry.resistance,
                        enabled = controlsEnabled,
                        horizontalControls = true,
                        showSlider = false,
                        plannedResistanceDelta = activeWorkout.displayedResistanceDelta,
                        onStepResistance = onStepResistance,
                        onSetResistance = onSetResistance,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (useWorkoutScrollFallback) {
                                    Modifier.height(152.dp)
                                } else {
                                    Modifier.weight(0.20f)
                                }
                            )
                    )

                    FullStatsGrid(
                        session = session,
                        unitSystem = units,
                        columns = 3,
                        includeTime = false,
                        excludedStat = uiState.effectivePrimaryStat,
                        fillRows = !useWorkoutScrollFallback,
                        controlsSlot = { slotModifier ->
                            SessionControlsRow(
                                timerStatus = session.timerStatus,
                                elapsedSeconds = session.elapsedSeconds,
                                onTogglePause = onTogglePause,
                                onResetSession = onResetSession,
                                onRequestResetDialog = onRequestResetDialog,
                                modifier = slotModifier
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (useWorkoutScrollFallback) Modifier else Modifier.weight(0.34f))
                    )
                }
            }
        } else {
            val useOuterScroll = layoutConfig.useScrollFallback
            val outerContainerModifier = if (useOuterScroll) {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxSize()
            }
            val rowModifier = if (useOuterScroll) {
                Modifier
                    .fillMaxWidth()
                    .height(LANDSCAPE_TABLET_SCROLL_THRESHOLD_DP.dp)
            } else {
                Modifier.fillMaxSize()
            }
            Box(modifier = outerContainerModifier) {
                Row(
                    modifier = rowModifier,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    if (activeWorkout == null) {
                        ResistanceControlCard(
                            targetResistance = session.targetResistance,
                            reportedResistance = session.telemetry.resistance,
                            enabled = controlsEnabled,
                            horizontalControls = layoutConfig.horizontalResistance,
                            onStepResistance = onStepResistance,
                            onSetResistance = onSetResistance,
                            modifier = Modifier
                                .weight(0.45f)
                                .fillMaxHeight()
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .weight(0.45f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            ActiveWorkoutCard(
                                activeWorkout = activeWorkout,
                                onEndClick = onEndWorkoutClick,
                                modifier = Modifier
                                    .weight(0.60f)
                                    .fillMaxWidth()
                            )
                            ResistanceControlCard(
                                targetResistance = session.targetResistance,
                                reportedResistance = session.telemetry.resistance,
                                enabled = controlsEnabled,
                                horizontalControls = true,
                                showSlider = false,
                                plannedResistanceDelta = activeWorkout.displayedResistanceDelta,
                                onStepResistance = onStepResistance,
                                onSetResistance = onSetResistance,
                                modifier = Modifier
                                    .weight(0.40f)
                                    .fillMaxWidth()
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.55f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (useOuterScroll) {
                                        Modifier.height(148.dp)
                                    } else {
                                        Modifier.weight(0.36f)
                                    }
                                ),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            PrimaryStatCard(
                                primaryStat = uiState.effectivePrimaryStat,
                                session = session,
                                unitSystem = units,
                                onCyclePrimaryStat = onCyclePrimaryStat,
                                cadenceTargetRange = activeWorkout?.currentSegment?.cadenceRange,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                            TimeStatCard(
                                elapsedSeconds = session.elapsedSeconds,
                                workoutRemainingSeconds = activeWorkout?.workoutRemainingSeconds,
                                showWorkoutRemaining = showWorkoutRemaining,
                                onToggleTimeMode = if (activeWorkout != null) onToggleTimeMode else null,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }

                        if (useOuterScroll) {
                            FullStatsGrid(
                                session = session,
                                unitSystem = units,
                                columns = 3,
                                includeTime = false,
                                excludedStat = uiState.effectivePrimaryStat,
                                fillRows = false,
                                controlsSlot = { slotModifier ->
                                    SessionControlsRow(
                                        timerStatus = session.timerStatus,
                                        elapsedSeconds = session.elapsedSeconds,
                                        onTogglePause = onTogglePause,
                                        onResetSession = onResetSession,
                                        onRequestResetDialog = onRequestResetDialog,
                                        modifier = slotModifier
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(0.64f)
                                    .fillMaxWidth()
                            ) {
                                val canFillRows = maxHeight >= 220.dp
                                FullStatsGrid(
                                    session = session,
                                    unitSystem = units,
                                    columns = 3,
                                    includeTime = false,
                                    excludedStat = uiState.effectivePrimaryStat,
                                    fillRows = canFillRows,
                                    controlsSlot = { slotModifier ->
                                        SessionControlsRow(
                                            timerStatus = session.timerStatus,
                                            elapsedSeconds = session.elapsedSeconds,
                                            onTogglePause = onTogglePause,
                                            onResetSession = onResetSession,
                                            onRequestResetDialog = onRequestResetDialog,
                                            modifier = slotModifier
                                        )
                                    },
                                    modifier = if (canFillRows) {
                                        Modifier.fillMaxSize()
                                    } else {
                                        Modifier
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState())
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PagerDotsIndicator(
    pageCount: Int,
    currentPage: Int,
    modifier: Modifier = Modifier
) {
    val pageLabel = stringResource(
        if (currentPage == 0) R.string.page_ride else R.string.page_stats
    )
    Row(
        modifier = modifier.semantics { contentDescription = pageLabel },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(pageCount) { index ->
            val selected = index == currentPage
            val width by animateDpAsState(
                targetValue = if (selected) 24.dp else 8.dp,
                label = "pagerDotWidth"
            )
            val color by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                },
                label = "pagerDotColor"
            )
            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}
