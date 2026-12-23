package com.domex.bike.workout

import com.domex.bike.protocol.DomyosProtocol

object WorkoutCatalog {
    const val REST_PHASE_POSITIVE_OFFSET_CAP = 5

    private val allDifficulties = WorkoutDifficulty.entries

    val presets: List<WorkoutPreset> = listOf(
        WorkoutPreset(
            id = WorkoutPresetId.ENDURANCE,
            defaultDurationId = "30m",
            durationOptions = listOf(
                WorkoutDurationOption(id = "20m", totalMinutes = 20),
                WorkoutDurationOption(id = "30m", totalMinutes = 30),
                WorkoutDurationOption(id = "45m", totalMinutes = 45),
                WorkoutDurationOption(id = "60m", totalMinutes = 60)
            ),
            difficultyOptions = allDifficulties
        ),
        WorkoutPreset(
            id = WorkoutPresetId.ROLLING_HILLS,
            defaultDurationId = "30m",
            durationOptions = listOf(
                WorkoutDurationOption(id = "24m", totalMinutes = 24, repeatCountHint = 3),
                WorkoutDurationOption(id = "30m", totalMinutes = 30, repeatCountHint = 4),
                WorkoutDurationOption(id = "36m", totalMinutes = 36, repeatCountHint = 5),
                WorkoutDurationOption(id = "42m", totalMinutes = 42, repeatCountHint = 6)
            ),
            difficultyOptions = allDifficulties
        ),
        WorkoutPreset(
            id = WorkoutPresetId.HILL_PYRAMID,
            defaultDurationId = "30m",
            durationOptions = listOf(
                WorkoutDurationOption(id = "22m", totalMinutes = 22),
                WorkoutDurationOption(id = "30m", totalMinutes = 30),
                WorkoutDurationOption(id = "38m", totalMinutes = 38)
            ),
            difficultyOptions = allDifficulties
        ),
        WorkoutPreset(
            id = WorkoutPresetId.CARDIO_4X4,
            defaultDurationId = "35m",
            durationOptions = listOf(
                WorkoutDurationOption(id = "28m", totalMinutes = 28, repeatCountHint = 3),
                WorkoutDurationOption(id = "35m", totalMinutes = 35, repeatCountHint = 4),
                WorkoutDurationOption(id = "42m", totalMinutes = 42, repeatCountHint = 5)
            ),
            difficultyOptions = allDifficulties
        ),
        WorkoutPreset(
            id = WorkoutPresetId.QUICK_HIIT,
            defaultDurationId = "20m",
            durationOptions = listOf(
                WorkoutDurationOption(id = "16m", totalMinutes = 16, repeatCountHint = 8),
                WorkoutDurationOption(id = "20m", totalMinutes = 20, repeatCountHint = 12),
                WorkoutDurationOption(id = "24m", totalMinutes = 24, repeatCountHint = 16),
                WorkoutDurationOption(id = "28m", totalMinutes = 28, repeatCountHint = 20)
            ),
            difficultyOptions = allDifficulties
        )
    )

    private val presetsById: Map<WorkoutPresetId, WorkoutPreset> = presets.associateBy { it.id }

    fun preset(id: WorkoutPresetId): WorkoutPreset =
        requireNotNull(presetsById[id]) { "Unknown workout preset: $id" }

    fun buildPlan(
        presetId: WorkoutPresetId,
        durationId: String,
        difficulty: WorkoutDifficulty
    ): WorkoutPlan {
        val preset = preset(presetId)
        val duration = preset.durationOptions.find { it.id == durationId }
            ?: requireNotNull(preset.durationOptions.find { it.id == preset.defaultDurationId })
        val resolvedDifficulty = if (difficulty in preset.difficultyOptions) {
            difficulty
        } else {
            preset.defaultDifficulty
        }

        val segments = when (presetId) {
            WorkoutPresetId.ENDURANCE -> buildEnduranceSegments(duration, resolvedDifficulty)
            WorkoutPresetId.ROLLING_HILLS -> buildRollingHillsSegments(duration, resolvedDifficulty)
            WorkoutPresetId.HILL_PYRAMID -> buildHillPyramidSegments(duration, resolvedDifficulty)
            WorkoutPresetId.CARDIO_4X4 -> buildCardio4x4Segments(duration, resolvedDifficulty)
            WorkoutPresetId.QUICK_HIIT -> buildQuickHiitSegments(duration, resolvedDifficulty)
        }

        return WorkoutPlan(
            presetId = presetId,
            difficulty = resolvedDifficulty,
            durationOption = duration,
            segments = segments
        )
    }

    fun baseEffectiveResistance(segment: WorkoutSegment, liveOffset: Int): Int {
        val raw = (segment.plannedResistance + liveOffset)
            .coerceIn(DomyosProtocol.MIN_RESISTANCE, DomyosProtocol.MAX_RESISTANCE)
        return if (liveOffset > 0 && segment.phase.isRestPhase) {
            minOf(raw, maxOf(segment.plannedResistance, REST_PHASE_POSITIVE_OFFSET_CAP))
        } else {
            raw
        }
    }

    private fun buildEnduranceSegments(
        duration: WorkoutDurationOption,
        difficulty: WorkoutDifficulty
    ): List<WorkoutSegment> {
        val warmupLevels = when (difficulty) {
            WorkoutDifficulty.EASIER -> 2 to 3
            WorkoutDifficulty.STANDARD -> 3 to 4
            WorkoutDifficulty.HARDER, WorkoutDifficulty.PEAK -> 3 to 5
        }
        val mainResistance = when (difficulty) {
            WorkoutDifficulty.EASIER -> 4
            WorkoutDifficulty.STANDARD -> 6
            WorkoutDifficulty.HARDER -> 7
            WorkoutDifficulty.PEAK -> 8
        }
        val mainSeconds = (duration.totalMinutes - 6) * 60
        return buildList {
            addAll(twoStepWarmup(90, 90, warmupLevels, 75..85))
            add(segment(WorkoutPhase.STEADY, mainSeconds, mainResistance, 80..90))
            add(cooldown(180))
        }
    }

    private fun buildRollingHillsSegments(
        duration: WorkoutDurationOption,
        difficulty: WorkoutDifficulty
    ): List<WorkoutSegment> {
        val warmupLevels = if (difficulty == WorkoutDifficulty.EASIER) 2 to 3 else 3 to 4
        val (tempoLevel, climbLevel, valleyLevel) = when (difficulty) {
            WorkoutDifficulty.EASIER -> Triple(5, 8, 4)
            WorkoutDifficulty.STANDARD -> Triple(7, 10, 5)
            WorkoutDifficulty.HARDER -> Triple(9, 12, 5)
            WorkoutDifficulty.PEAK -> Triple(10, 13, 5)
        }
        val repeats = duration.repeatCountHint ?: 4
        return buildList {
            addAll(twoStepWarmup(90, 90, warmupLevels, 75..85))
            for (index in 1..repeats) {
                add(segment(WorkoutPhase.TEMPO, 120, tempoLevel, 80..90, index, repeats))
                add(segment(WorkoutPhase.CLIMB, 120, climbLevel, 70..80, index, repeats))
                add(segment(WorkoutPhase.RECOVERY, 120, valleyLevel, 80..90))
            }
            add(cooldown(180))
        }
    }

    private fun buildHillPyramidSegments(
        duration: WorkoutDurationOption,
        difficulty: WorkoutDifficulty
    ): List<WorkoutSegment> {
        val warmupLevels = if (difficulty == WorkoutDifficulty.EASIER) 2 to 4 else 3 to 5
        val stepMinutes = when (duration.id) {
            "22m" -> listOf(2, 2, 2, 2, 2, 2, 2)
            "38m" -> listOf(4, 4, 4, 6, 4, 4, 4)
            else -> listOf(3, 3, 3, 4, 3, 3, 3)
        }
        val stepResistances = when (difficulty) {
            WorkoutDifficulty.EASIER -> listOf(5, 7, 9, 10, 9, 7, 5)
            WorkoutDifficulty.STANDARD -> listOf(7, 9, 11, 12, 11, 9, 7)
            WorkoutDifficulty.HARDER -> listOf(8, 10, 12, 13, 12, 10, 8)
            WorkoutDifficulty.PEAK -> listOf(9, 11, 13, 14, 13, 11, 9)
        }
        val stepPhases = listOf(
            WorkoutPhase.TEMPO,
            WorkoutPhase.CLIMB,
            WorkoutPhase.CLIMB,
            WorkoutPhase.CLIMB,
            WorkoutPhase.CLIMB,
            WorkoutPhase.CLIMB,
            WorkoutPhase.TEMPO
        )
        val stepCadences = listOf(
            75..85,
            70..80,
            65..75,
            65..75,
            65..75,
            70..80,
            75..85
        )
        return buildList {
            addAll(twoStepWarmup(120, 120, warmupLevels, 75..85))
            for (i in stepMinutes.indices) {
                add(
                    segment(
                        phase = stepPhases[i],
                        durationSeconds = stepMinutes[i] * 60,
                        plannedResistance = stepResistances[i],
                        cadenceRange = stepCadences[i]
                    )
                )
            }
            add(cooldown(240))
        }
    }

    private fun buildCardio4x4Segments(
        duration: WorkoutDurationOption,
        difficulty: WorkoutDifficulty
    ): List<WorkoutSegment> {
        val warmupLevels = if (difficulty == WorkoutDifficulty.EASIER) 2 to 4 else 3 to 5
        val (hardLevel, recoveryLevel) = intervalLevels(difficulty)
        val repeats = duration.repeatCountHint ?: 4
        return buildList {
            addAll(twoStepWarmup(180, 120, warmupLevels, 75..85))
            for (index in 1..repeats) {
                add(segment(WorkoutPhase.HARD, 240, hardLevel, 85..95, index, repeats))
                if (index < repeats) {
                    add(segment(WorkoutPhase.RECOVERY, 180, recoveryLevel, 70..80))
                }
            }
            add(cooldown(300))
        }
    }

    private fun buildQuickHiitSegments(
        duration: WorkoutDurationOption,
        difficulty: WorkoutDifficulty
    ): List<WorkoutSegment> {
        val warmupLevels = if (difficulty == WorkoutDifficulty.EASIER) 2 to 4 else 3 to 5
        val (hardLevel, recoveryLevel) = intervalLevels(difficulty)
        val repeats = duration.repeatCountHint ?: 12
        return buildList {
            addAll(twoStepWarmup(120, 120, warmupLevels, 80..90))
            for (index in 1..repeats) {
                add(segment(WorkoutPhase.HARD, 40, hardLevel, 90..105, index, repeats))
                add(segment(WorkoutPhase.RECOVERY, 20, recoveryLevel, 70..80))
            }
            add(cooldown(240))
        }
    }

    private fun intervalLevels(difficulty: WorkoutDifficulty): Pair<Int, Int> = when (difficulty) {
        WorkoutDifficulty.EASIER -> 9 to 3
        WorkoutDifficulty.STANDARD -> 11 to 3
        WorkoutDifficulty.HARDER -> 13 to 4
        WorkoutDifficulty.PEAK -> 14 to 4
    }

    private fun twoStepWarmup(
        firstSeconds: Int,
        secondSeconds: Int,
        levels: Pair<Int, Int>,
        cadenceRange: IntRange
    ): List<WorkoutSegment> = listOf(
        segment(WorkoutPhase.WARMUP, firstSeconds, levels.first, cadenceRange),
        segment(WorkoutPhase.WARMUP, secondSeconds, levels.second, cadenceRange)
    )

    private fun cooldown(durationSeconds: Int): WorkoutSegment =
        segment(WorkoutPhase.COOLDOWN, durationSeconds, 2, 70..80)

    private fun segment(
        phase: WorkoutPhase,
        durationSeconds: Int,
        plannedResistance: Int,
        cadenceRange: IntRange,
        intervalIndex: Int? = null,
        intervalCount: Int? = null
    ): WorkoutSegment = WorkoutSegment(
        phase = phase,
        durationSeconds = durationSeconds,
        plannedResistance = plannedResistance.coerceIn(
            DomyosProtocol.MIN_RESISTANCE,
            DomyosProtocol.MAX_RESISTANCE
        ),
        cadenceRange = cadenceRange,
        intervalIndex = intervalIndex,
        intervalCount = intervalCount
    )
}
