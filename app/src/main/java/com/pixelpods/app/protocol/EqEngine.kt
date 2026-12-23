package com.pixelpods.app.protocol

import com.pixelpods.app.model.BUILTIN_FLAT_ID
import com.pixelpods.app.model.EQ_BAND_COUNT
import com.pixelpods.app.model.EQ_CENTER_FREQUENCIES_HZ
import com.pixelpods.app.model.EqAction
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.model.EqPreset
import com.pixelpods.app.model.EqPresetCategory
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

data class EqReduction(
    val config: EqConfig,
    val notice: String? = null,
)

/**
 * Pure-Kotlin 10-band equalizer engine: presets, AutoEQ/Wavelet GraphicEQ log10 interpolation,
 * auto-preamp calculation, escaping-safe persistence serialization, and preset CRUD reducers.
 * Zero Android/AndroidX imports.
 */
object EqEngine {
    const val MIN_GAIN_DB = -12f
    const val MAX_GAIN_DB = 12f
    const val MIN_PREAMP_DB = -12f
    const val MAX_PREAMP_DB = 6f
    const val GAIN_STEP_DB = 0.1f
    const val MAX_CUSTOM_PRESETS = 32
    const val MAX_PRESET_NAME_LEN = 32

    const val BUILTIN_BASS_BOOST_ID = "builtin_bass_boost"
    const val BUILTIN_VOCAL_ID = "builtin_vocal"
    const val BUILTIN_TREBLE_ID = "builtin_treble"
    const val BUILTIN_V_SHAPE_ID = "builtin_v_shape"
    const val BUILTIN_STUDIO_ID = "builtin_studio"

    const val BUILTIN_GENRE_POP_ID = "builtin_genre_pop"
    const val BUILTIN_GENRE_ROCK_ID = "builtin_genre_rock"
    const val BUILTIN_GENRE_HIPHOP_ID = "builtin_genre_hiphop"
    const val BUILTIN_GENRE_EDM_ID = "builtin_genre_edm"
    const val BUILTIN_GENRE_RNB_ID = "builtin_genre_rnb"
    const val BUILTIN_GENRE_JAZZ_ID = "builtin_genre_jazz"
    const val BUILTIN_GENRE_CLASSICAL_ID = "builtin_genre_classical"
    const val BUILTIN_GENRE_ACOUSTIC_ID = "builtin_genre_acoustic"
    const val BUILTIN_GENRE_METAL_ID = "builtin_genre_metal"
    const val BUILTIN_GENRE_LOFI_ID = "builtin_genre_lofi"

    const val BUILTIN_SPOKEN_PODCAST_ID = "builtin_spoken_podcast"
    const val BUILTIN_SPOKEN_LATE_NIGHT_ID = "builtin_spoken_late_night"

    private const val MODIFIED_TOLERANCE_DB = 0.04f
    private val GRAPHIC_EQ_PREFIX = Regex("^graphiceq\\s*:", RegexOption.IGNORE_CASE)
    private val PREAMP_HEADER_LINE = Regex("^preamp\\s*:.*$", RegexOption.IGNORE_CASE)
    private val TOKEN_SPLIT = Regex("[\\s:=]+")
    private val DECIMAL_TOKEN = Regex("^[+-]?(?:\\d+(?:[.,]\\d+)?|[.,]\\d+)$")
    private val DOT_DECIMAL_TOKEN = Regex("^[+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+)$")

    val builtInPresets: List<EqPreset> = listOf(
        // Signature
        EqPreset(
            id = BUILTIN_FLAT_ID,
            name = "Flat",
            bandGainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            isBuiltIn = true,
            category = EqPresetCategory.SIGNATURE,
        ),
        EqPreset(
            id = BUILTIN_BASS_BOOST_ID,
            name = "Bass Boost",
            bandGainsDb = listOf(4.5f, 4.0f, 3.0f, 1.5f, 0f, 0f, 0f, 0.5f, 0.5f, 0f),
            isBuiltIn = true,
            category = EqPresetCategory.SIGNATURE,
        ),
        EqPreset(
            id = BUILTIN_VOCAL_ID,
            name = "Vocal",
            bandGainsDb = listOf(-1.5f, -1.0f, -0.5f, 0.5f, 2.0f, 3.0f, 3.5f, 2.0f, 0.5f, 0f),
            isBuiltIn = true,
            category = EqPresetCategory.SIGNATURE,
        ),
        EqPreset(
            id = BUILTIN_TREBLE_ID,
            name = "Treble",
            bandGainsDb = listOf(-0.5f, -0.5f, 0f, 0f, 0f, 0.5f, 1.5f, 3.0f, 4.0f, 4.5f),
            isBuiltIn = true,
            category = EqPresetCategory.SIGNATURE,
        ),
        EqPreset(
            id = BUILTIN_V_SHAPE_ID,
            name = "V-Shape",
            bandGainsDb = listOf(4.0f, 3.5f, 2.0f, 0f, -1.5f, -1.5f, 0f, 2.0f, 3.5f, 4.0f),
            isBuiltIn = true,
            category = EqPresetCategory.SIGNATURE,
        ),
        EqPreset(
            id = BUILTIN_STUDIO_ID,
            name = "Neutral / Studio",
            bandGainsDb = listOf(0.5f, 0.5f, 0f, -0.5f, 0f, 0.5f, 0.5f, 0f, -0.5f, 0.5f),
            isBuiltIn = true,
            category = EqPresetCategory.SIGNATURE,
        ),
        // Genres
        EqPreset(
            id = BUILTIN_GENRE_POP_ID,
            name = "Pop",
            bandGainsDb = listOf(1.5f, 2.5f, 1.5f, 0f, -0.5f, 0.5f, 1.5f, 2.5f, 2.0f, 1.5f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_ROCK_ID,
            name = "Rock",
            bandGainsDb = listOf(3.0f, 2.5f, 1.0f, -0.5f, -1.0f, 0.5f, 2.0f, 3.0f, 2.5f, 1.5f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_HIPHOP_ID,
            name = "Hip-Hop",
            bandGainsDb = listOf(5.0f, 4.5f, 2.5f, 0.5f, -0.5f, 0f, 1.0f, 1.5f, 2.0f, 1.5f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_EDM_ID,
            name = "Electronic / EDM",
            bandGainsDb = listOf(4.5f, 4.0f, 1.5f, -0.5f, -1.0f, 0f, 1.5f, 3.0f, 3.5f, 2.5f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_RNB_ID,
            name = "R&B / Soul",
            bandGainsDb = listOf(3.5f, 3.0f, 2.0f, 0.5f, -0.5f, 0.5f, 1.5f, 1.5f, 1.0f, 0.5f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_JAZZ_ID,
            name = "Jazz",
            bandGainsDb = listOf(1.5f, 1.0f, 0.5f, 1.0f, 0.5f, 0f, 1.0f, 1.5f, 2.0f, 1.5f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_CLASSICAL_ID,
            name = "Classical",
            bandGainsDb = listOf(1.5f, 1.0f, 0f, 0f, 0f, 0.5f, 1.0f, 2.0f, 2.5f, 2.0f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_ACOUSTIC_ID,
            name = "Acoustic",
            bandGainsDb = listOf(1.0f, 1.5f, 1.0f, 0.5f, 0.5f, 1.0f, 2.0f, 2.5f, 2.0f, 1.0f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_METAL_ID,
            name = "Metal",
            bandGainsDb = listOf(3.5f, 2.5f, 0.5f, -1.5f, -2.0f, 0f, 2.5f, 3.5f, 3.0f, 2.0f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        EqPreset(
            id = BUILTIN_GENRE_LOFI_ID,
            name = "Lo-Fi / Warm",
            bandGainsDb = listOf(2.5f, 2.0f, 1.5f, 1.0f, 0f, -0.5f, -1.0f, -1.5f, -2.0f, -2.5f),
            isBuiltIn = true,
            category = EqPresetCategory.GENRES,
        ),
        // Spoken & Focus
        EqPreset(
            id = BUILTIN_SPOKEN_PODCAST_ID,
            name = "Podcast / Voice",
            bandGainsDb = listOf(-3.0f, -2.5f, -1.0f, 0.5f, 2.0f, 3.5f, 3.0f, 1.5f, -0.5f, -1.5f),
            isBuiltIn = true,
            category = EqPresetCategory.SPOKEN,
        ),
        EqPreset(
            id = BUILTIN_SPOKEN_LATE_NIGHT_ID,
            name = "Late Night",
            bandGainsDb = listOf(2.0f, 1.5f, 0.5f, 0f, 0f, 0.5f, 0.5f, 0f, -1.0f, -1.5f),
            isBuiltIn = true,
            category = EqPresetCategory.SPOKEN,
        ),
    )

    private val builtInIds: Set<String> = builtInPresets.mapTo(HashSet()) { it.id }

    fun allPresets(config: EqConfig): List<EqPreset> = builtInPresets + config.customPresets

    fun findPreset(config: EqConfig, presetId: String): EqPreset? =
        allPresets(config).firstOrNull { it.id == presetId }

    fun sanitizeGain(gainDb: Float): Float {
        if (!gainDb.isFinite()) return 0f
        val clamped = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        val rounded = (clamped * 10f).roundToInt() / 10f
        return if (rounded == 0f) 0f else rounded
    }

    fun sanitizeGains(gains: List<Float>): List<Float> =
        List(EQ_BAND_COUNT) { idx -> sanitizeGain(gains.getOrElse(idx) { 0f }) }

    fun sanitizePreamp(db: Float): Float {
        if (!db.isFinite()) return 0f
        val clamped = db.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB)
        val rounded = (clamped * 10f).roundToInt() / 10f
        return if (rounded == 0f) 0f else rounded
    }

    fun effectivePreampDb(config: EqConfig): Float {
        if (!config.autoPreampEnabled) {
            return sanitizePreamp(config.manualPreampDb)
        }
        val peak = sanitizeGains(config.bandGainsDb).maxOrNull() ?: 0f
        val auto = (-maxOf(0f, peak)).coerceIn(MIN_PREAMP_DB, 0f)
        val rounded = (auto * 10f).roundToInt() / 10f
        return if (rounded == 0f) 0f else rounded
    }

    fun isModifiedFromActivePreset(config: EqConfig): Boolean {
        val active = findPreset(config, config.activePresetId) ?: return true
        val current = sanitizeGains(config.bandGainsDb)
        val presetGains = sanitizeGains(active.bandGainsDb)
        for (i in 0 until EQ_BAND_COUNT) {
            if (abs(current[i] - presetGains[i]) > MODIFIED_TOLERANCE_DB) {
                return true
            }
        }
        return false
    }

    fun shouldApplyEffect(config: EqConfig, isAirPodsConnected: Boolean): Boolean =
        config.enabled && (!config.onlyWhenAirPodsConnected || isAirPodsConnected)

    /**
     * Parses AutoEQ / Wavelet / EqualizerAPO `GraphicEQ:` text and resamples onto
     * [EQ_CENTER_FREQUENCIES_HZ] via log10-frequency linear interpolation.
     */
    fun parseGraphicEq(text: String): List<Float>? {
        val rawPoints = mutableListOf<Pair<Double, Double>>()
        for (line in text.lineSequence()) {
            val withoutComment = line.substringBefore('#').trim()
            if (withoutComment.isEmpty()) continue
            if (PREAMP_HEADER_LINE.matches(withoutComment)) continue
            val body = withoutComment.replaceFirst(GRAPHIC_EQ_PREFIX, "").trim()
            if (body.isEmpty()) continue
            for (segment in body.split(';')) {
                val trimmed = segment.trim()
                if (trimmed.isEmpty()) continue
                val point = parseGraphicEqSegment(trimmed) ?: return null
                rawPoints += point
            }
        }
        if (rawPoints.size < 2) return null

        // Sort by frequency and deduplicate identical frequencies by averaging their gains.
        val sorted = rawPoints.sortedBy { it.first }
        val unique = mutableListOf<Pair<Double, Double>>()
        var i = 0
        while (i < sorted.size) {
            val freq = sorted[i].first
            var sumGain = sorted[i].second
            var count = 1
            while (i + 1 < sorted.size && sorted[i + 1].first == freq) {
                i++
                sumGain += sorted[i].second
                count++
            }
            unique += freq to (sumGain / count)
            i++
        }
        if (unique.size < 2) return null

        val logFreqs = DoubleArray(unique.size) { idx -> log10(unique[idx].first) }
        val gains = DoubleArray(unique.size) { idx -> unique[idx].second }

        return EQ_CENTER_FREQUENCIES_HZ.map { targetHz ->
            val targetLog = log10(targetHz.toDouble())
            val interpolated = when {
                targetLog <= logFreqs.first() -> gains.first()
                targetLog >= logFreqs.last() -> gains.last()
                else -> {
                    var lo = 0
                    var hi = logFreqs.lastIndex
                    while (lo + 1 < hi) {
                        val mid = (lo + hi) ushr 1
                        if (logFreqs[mid] <= targetLog) lo = mid else hi = mid
                    }
                    val span = logFreqs[hi] - logFreqs[lo]
                    if (span <= 0.0) {
                        gains[lo]
                    } else {
                        val t = (targetLog - logFreqs[lo]) / span
                        gains[lo] + t * (gains[hi] - gains[lo])
                    }
                }
            }
            sanitizeGain(interpolated.toFloat())
        }
    }

    fun exportGraphicEq(gains: List<Float>): String {
        val sanitized = sanitizeGains(gains)
        val pairs = EQ_CENTER_FREQUENCIES_HZ.zip(sanitized) { freq, gain ->
            String.format(Locale.US, "%d %.1f", freq, gain)
        }
        return "GraphicEQ: ${pairs.joinToString("; ")}"
    }

    fun serializeBandGains(gains: List<Float>): String =
        sanitizeGains(gains).joinToString(",") { String.format(Locale.US, "%.1f", it) }

    fun deserializeBandGains(raw: String?): List<Float> {
        if (raw.isNullOrBlank()) return List(EQ_BAND_COUNT) { 0f }
        val parts = raw.split(',')
        return List(EQ_BAND_COUNT) { idx ->
            val parsed = parts.getOrNull(idx)?.trim()?.toFloatOrNull() ?: 0f
            sanitizeGain(parsed)
        }
    }

    fun serializeCustomPresets(presets: List<EqPreset>): String =
        presets
            .filterNot { it.isBuiltIn || it.id in builtInIds }
            .take(MAX_CUSTOM_PRESETS)
            .joinToString("\n") { preset ->
                val id = escapeField(preset.id.trim())
                val name = escapeField(preset.name.trim().take(MAX_PRESET_NAME_LEN))
                val gains = serializeBandGains(preset.bandGainsDb)
                "$id|$name|$gains"
            }

    fun deserializeCustomPresets(raw: String?): List<EqPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        val result = mutableListOf<EqPreset>()
        val seenIds = HashSet<String>()
        for (line in raw.lineSequence()) {
            if (result.size >= MAX_CUSTOM_PRESETS) break
            val trimmedLine = line.trimEnd('\r')
            if (trimmedLine.isBlank()) continue
            val fields = splitEscapedFields(trimmedLine) ?: continue
            if (fields.size != 3) continue
            val id = unescapeField(fields[0]).trim()
            val name = unescapeField(fields[1]).trim().take(MAX_PRESET_NAME_LEN).trimEnd()
            if (id.isEmpty() || name.isEmpty() || id in builtInIds || !seenIds.add(id)) continue
            val gains = parseStrictBandGains(fields[2]) ?: continue
            result += EqPreset(
                id = id,
                name = name,
                bandGainsDb = gains,
                isBuiltIn = false,
            )
        }
        return result
    }

    fun selectPreset(config: EqConfig, presetId: String): EqConfig {
        val preset = findPreset(config, presetId) ?: return config
        return config.copy(
            activePresetId = preset.id,
            bandGainsDb = sanitizeGains(preset.bandGainsDb),
        )
    }

    fun setBandGain(config: EqConfig, bandIndex: Int, gainDb: Float): EqConfig {
        if (bandIndex !in 0 until EQ_BAND_COUNT) return config
        val updated = sanitizeGains(config.bandGainsDb).toMutableList()
        updated[bandIndex] = sanitizeGain(gainDb)
        return config.copy(bandGainsDb = updated)
    }

    fun resetBands(config: EqConfig): EqConfig = config.copy(
        activePresetId = BUILTIN_FLAT_ID,
        bandGainsDb = List(EQ_BAND_COUNT) { 0f },
    )

    fun saveCustomPreset(
        config: EqConfig,
        name: String,
        idGenerator: () -> String = ::defaultIdGenerator,
    ): EqReduction {
        val trimmed = name.trim().take(MAX_PRESET_NAME_LEN).trimEnd()
        if (trimmed.isEmpty()) {
            return EqReduction(config, notice = "Enter a preset name.")
        }
        if (config.customPresets.size >= MAX_CUSTOM_PRESETS) {
            return EqReduction(config, notice = "Maximum of $MAX_CUSTOM_PRESETS custom presets reached.")
        }
        val uniqueName = uniquePresetName(trimmed, allPresets(config))
        val newId = nextUniqueId(config, idGenerator)
        val gains = sanitizeGains(config.bandGainsDb)
        val preset = EqPreset(
            id = newId,
            name = uniqueName,
            bandGainsDb = gains,
            isBuiltIn = false,
        )
        return EqReduction(
            config = config.copy(
                activePresetId = preset.id,
                bandGainsDb = gains,
                customPresets = config.customPresets + preset,
            ),
            notice = "Saved \"${preset.name}\".",
        )
    }

    fun updateCustomPreset(config: EqConfig, presetId: String): EqReduction {
        if (presetId in builtInIds) {
            return EqReduction(config, notice = "Built-in presets cannot be overwritten.")
        }
        val idx = config.customPresets.indexOfFirst { it.id == presetId }
        if (idx < 0) {
            return EqReduction(config, notice = "Preset not found.")
        }
        val gains = sanitizeGains(config.bandGainsDb)
        val existing = config.customPresets[idx]
        val updatedPresets = config.customPresets.toMutableList().apply {
            this[idx] = existing.copy(bandGainsDb = gains, isBuiltIn = false)
        }
        return EqReduction(
            config = config.copy(
                activePresetId = presetId,
                bandGainsDb = gains,
                customPresets = updatedPresets,
            ),
            notice = "Updated \"${existing.name}\".",
        )
    }

    fun renameCustomPreset(config: EqConfig, presetId: String, newName: String): EqReduction {
        if (presetId in builtInIds) {
            return EqReduction(config, notice = "Built-in presets cannot be renamed.")
        }
        val idx = config.customPresets.indexOfFirst { it.id == presetId }
        if (idx < 0) {
            return EqReduction(config, notice = "Preset not found.")
        }
        val trimmed = newName.trim().take(MAX_PRESET_NAME_LEN).trimEnd()
        if (trimmed.isEmpty()) {
            return EqReduction(config, notice = "Preset name cannot be empty.")
        }
        val conflict = allPresets(config).any {
            it.id != presetId && it.name.equals(trimmed, ignoreCase = true)
        }
        if (conflict) {
            return EqReduction(config, notice = "A preset named \"$trimmed\" already exists.")
        }
        val updatedPresets = config.customPresets.toMutableList().apply {
            this[idx] = this[idx].copy(name = trimmed, isBuiltIn = false)
        }
        return EqReduction(
            config = config.copy(customPresets = updatedPresets),
            notice = "Renamed to \"$trimmed\".",
        )
    }

    fun duplicatePreset(
        config: EqConfig,
        presetId: String,
        idGenerator: () -> String = ::defaultIdGenerator,
    ): EqReduction {
        val source = findPreset(config, presetId)
            ?: return EqReduction(config, notice = "Preset not found.")
        if (config.customPresets.size >= MAX_CUSTOM_PRESETS) {
            return EqReduction(config, notice = "Maximum of $MAX_CUSTOM_PRESETS custom presets reached.")
        }
        val baseCopyName = buildCopyBaseName(source.name)
        val copyName = uniquePresetName(baseCopyName, allPresets(config))
        val newId = nextUniqueId(config, idGenerator)
        val gains = sanitizeGains(source.bandGainsDb)
        val copy = EqPreset(
            id = newId,
            name = copyName,
            bandGainsDb = gains,
            isBuiltIn = false,
        )
        return EqReduction(
            config = config.copy(
                activePresetId = copy.id,
                bandGainsDb = gains,
                customPresets = config.customPresets + copy,
            ),
            notice = "Created \"${copy.name}\".",
        )
    }

    fun deleteCustomPreset(config: EqConfig, presetId: String): EqReduction {
        if (presetId in builtInIds) {
            return EqReduction(config, notice = "Built-in presets cannot be deleted.")
        }
        val target = config.customPresets.firstOrNull { it.id == presetId }
            ?: return EqReduction(config, notice = "Preset not found.")
        val remaining = config.customPresets.filterNot { it.id == presetId }
        val nextConfig = if (config.activePresetId == presetId) {
            config.copy(
                activePresetId = BUILTIN_FLAT_ID,
                bandGainsDb = List(EQ_BAND_COUNT) { 0f },
                customPresets = remaining,
            )
        } else {
            config.copy(customPresets = remaining)
        }
        return EqReduction(
            config = nextConfig,
            notice = "Deleted \"${target.name}\".",
        )
    }

    fun importGraphicEq(
        config: EqConfig,
        rawText: String,
        suggestedName: String? = null,
        idGenerator: () -> String = ::defaultIdGenerator,
    ): EqReduction {
        val gains = parseGraphicEq(rawText)
            ?: return EqReduction(config, notice = "Could not parse GraphicEQ data.")
        if (config.customPresets.size >= MAX_CUSTOM_PRESETS) {
            return EqReduction(
                config = config.copy(bandGainsDb = gains),
                notice = "Imported curve applied (custom preset limit reached).",
            )
        }
        val desired = suggestedName?.trim()?.takeIf { it.isNotEmpty() } ?: "Imported EQ"
        val uniqueName = uniquePresetName(desired, allPresets(config))
        val newId = nextUniqueId(config, idGenerator)
        val preset = EqPreset(
            id = newId,
            name = uniqueName,
            bandGainsDb = gains,
            isBuiltIn = false,
        )
        return EqReduction(
            config = config.copy(
                activePresetId = preset.id,
                bandGainsDb = gains,
                customPresets = config.customPresets + preset,
            ),
            notice = "Imported \"${preset.name}\".",
        )
    }

    fun reduceAction(config: EqConfig, action: EqAction): EqReduction = when (action) {
        is EqAction.SetEnabled -> EqReduction(config.copy(enabled = action.enabled))
        is EqAction.SetOnlyWhenAirPodsConnected ->
            EqReduction(config.copy(onlyWhenAirPodsConnected = action.enabled))
        is EqAction.SetAutoPreamp -> EqReduction(config.copy(autoPreampEnabled = action.enabled))
        is EqAction.SetManualPreamp -> EqReduction(config.copy(manualPreampDb = sanitizePreamp(action.db)))
        is EqAction.SetLimiterEnabled -> EqReduction(config.copy(limiterEnabled = action.enabled))
        is EqAction.SetBandGain -> EqReduction(setBandGain(config, action.bandIndex, action.gainDb))
        EqAction.ResetBands -> EqReduction(resetBands(config))
        is EqAction.SelectPreset -> EqReduction(selectPreset(config, action.presetId))
        is EqAction.SaveCustomPreset -> saveCustomPreset(config, action.name)
        is EqAction.UpdateCustomPreset -> updateCustomPreset(config, action.presetId)
        is EqAction.RenameCustomPreset -> renameCustomPreset(config, action.presetId, action.newName)
        is EqAction.DuplicatePreset -> duplicatePreset(config, action.presetId)
        is EqAction.DeleteCustomPreset -> deleteCustomPreset(config, action.presetId)
        is EqAction.ImportGraphicEq -> importGraphicEq(config, action.rawText, action.suggestedName)
        EqAction.DismissNotice,
        EqAction.Reattach,
        is EqAction.SetHardwareEq,
        is EqAction.SetSwapLeftRightTelemetry -> EqReduction(config)
    }

    private fun defaultIdGenerator(): String = "custom_${UUID.randomUUID()}"

    private fun nextUniqueId(config: EqConfig, idGenerator: () -> String): String {
        val existingIds = allPresets(config).mapTo(HashSet()) { it.id }
        var candidate = idGenerator().trim()
        var counter = 2
        while (candidate.isEmpty() || candidate in existingIds) {
            val base = candidate.ifEmpty { "custom" }
            candidate = "${base}_$counter"
            counter++
        }
        return candidate
    }

    private fun buildCopyBaseName(sourceName: String): String {
        val suffix = " Copy"
        val maxBaseLen = (MAX_PRESET_NAME_LEN - suffix.length).coerceAtLeast(1)
        return sourceName.trim().take(maxBaseLen).trimEnd() + suffix
    }

    private fun uniquePresetName(desired: String, existing: List<EqPreset>): String {
        val base = desired.trim().take(MAX_PRESET_NAME_LEN).trimEnd()
        if (existing.none { it.name.equals(base, ignoreCase = true) }) {
            return base
        }
        var suffix = 2
        while (true) {
            val tag = " ($suffix)"
            val maxBaseLen = (MAX_PRESET_NAME_LEN - tag.length).coerceAtLeast(1)
            val candidate = base.take(maxBaseLen).trimEnd() + tag
            if (existing.none { it.name.equals(candidate, ignoreCase = true) }) {
                return candidate
            }
            suffix++
        }
    }

    private fun parseGraphicEqSegment(segment: String): Pair<Double, Double>? {
        val tokens = segment.split(TOKEN_SPLIT).filter { it.isNotEmpty() }
        val (freqToken, gainToken, dotOnly) = when {
            tokens.size == 2 -> {
                val first = if (tokens[0].endsWith(',')) tokens[0].dropLast(1) else tokens[0]
                Triple(first, tokens[1], false)
            }
            tokens.size == 3 && tokens[1] == "," -> Triple(tokens[0], tokens[2], false)
            tokens.size == 1 -> {
                val csv = tokens[0].split(',')
                if (csv.size != 2) return null
                Triple(csv[0], csv[1], true)
            }
            else -> return null
        }
        val freq = parseDecimalNumber(freqToken, dotOnly) ?: return null
        val gain = parseDecimalNumber(gainToken, dotOnly) ?: return null
        if (!freq.isFinite() || freq <= 0.0 || !gain.isFinite()) return null
        return freq to gain
    }

    private fun parseDecimalNumber(token: String, dotOnly: Boolean): Double? {
        val pattern = if (dotOnly) DOT_DECIMAL_TOKEN else DECIMAL_TOKEN
        if (!pattern.matches(token)) return null
        return token.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun parseStrictBandGains(raw: String): List<Float>? {
        val parts = raw.split(',')
        if (parts.size != EQ_BAND_COUNT) return null
        val gains = ArrayList<Float>(EQ_BAND_COUNT)
        for (part in parts) {
            val parsed = part.trim().toFloatOrNull() ?: return null
            if (!parsed.isFinite()) return null
            gains += sanitizeGain(parsed)
        }
        return gains
    }

    private fun escapeField(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '|' -> append("\\|")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(ch)
            }
        }
    }

    private fun splitEscapedFields(line: String): List<String>? {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in line) {
            if (escaped) {
                current.append('\\').append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '|') {
                fields += current.toString()
                current.clear()
            } else {
                current.append(ch)
            }
        }
        if (escaped) return null // dangling trailing escape -> corrupt row
        fields += current.toString()
        return fields
    }

    private fun unescapeField(value: String): String = buildString(value.length) {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    '\\' -> append('\\')
                    '|' -> append('|')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    else -> append(next)
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }
}
