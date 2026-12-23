package com.pixelpods.app.protocol

import com.pixelpods.app.model.BUILTIN_FLAT_ID
import com.pixelpods.app.model.EQ_BAND_COUNT
import com.pixelpods.app.model.EQ_BAND_LABELS
import com.pixelpods.app.model.EQ_CENTER_FREQUENCIES_HZ
import com.pixelpods.app.model.EQ_UPPER_CUTOFFS_HZ
import com.pixelpods.app.model.EqAction
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.model.EqPreset
import com.pixelpods.app.model.EqPresetCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

class EqEngineTest {

    @Test
    fun constantsAndBuiltInPresetsAreWellFormed() {
        assertEquals(10, EQ_BAND_COUNT)
        assertEquals(10, EQ_CENTER_FREQUENCIES_HZ.size)
        assertEquals(10, EQ_BAND_LABELS.size)
        assertEquals(10, EQ_UPPER_CUTOFFS_HZ.size)
        assertEquals(18, EqEngine.builtInPresets.size)
        assertEquals(BUILTIN_FLAT_ID, EqEngine.builtInPresets.first().id)

        assertEquals(6, EqEngine.builtInPresets.count { it.category == EqPresetCategory.SIGNATURE })
        assertEquals(10, EqEngine.builtInPresets.count { it.category == EqPresetCategory.GENRES })
        assertEquals(2, EqEngine.builtInPresets.count { it.category == EqPresetCategory.SPOKEN })
        assertEquals(0, EqEngine.builtInPresets.count { it.category == EqPresetCategory.CUSTOM })

        val ids = EqEngine.builtInPresets.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        val names = EqEngine.builtInPresets.map { it.name.lowercase(Locale.US) }
        assertEquals(names.size, names.toSet().size)

        EqEngine.builtInPresets.forEach { preset ->
            assertTrue(preset.isBuiltIn)
            assertEquals(EQ_BAND_COUNT, preset.bandGainsDb.size)
            preset.bandGainsDb.forEach { g ->
                assertTrue(g in EqEngine.MIN_GAIN_DB..EqEngine.MAX_GAIN_DB)
            }
        }
    }

    @Test
    fun effectivePreampComputesAutoAndManualWithClamping() {
        // Auto preamp negates highest positive band gain
        val boosted = EqConfig(
            autoPreampEnabled = true,
            bandGainsDb = listOf(4.5f, 2f, 0f, -3f, 0f, 1f, 0f, 0f, 0f, 0f),
        )
        assertEquals(-4.5f, EqEngine.effectivePreampDb(boosted), 0.001f)

        // All cut/flat bands -> auto preamp is 0.0f (never positive, never -0.0f)
        val allCut = EqConfig(
            autoPreampEnabled = true,
            bandGainsDb = listOf(-4f, -2f, 0f, -1f, -3f, -2f, -1f, 0f, -1f, -2f),
        )
        val zeroPreamp = EqEngine.effectivePreampDb(allCut)
        assertEquals(0f, zeroPreamp, 0.001f)
        assertEquals(0, zeroPreamp.compareTo(0f)) // distinguishes +0.0f from -0.0f

        // Manual preamp clamps to [-12, +6] and handles non-finite
        assertEquals(6f, EqEngine.effectivePreampDb(EqConfig(autoPreampEnabled = false, manualPreampDb = 15f)), 0.001f)
        assertEquals(-12f, EqEngine.effectivePreampDb(EqConfig(autoPreampEnabled = false, manualPreampDb = -25f)), 0.001f)
        assertEquals(0f, EqEngine.effectivePreampDb(EqConfig(autoPreampEnabled = false, manualPreampDb = Float.NaN)), 0.001f)
    }

    @Test
    fun shouldApplyEffectAndModifiedDetectionWorkAccurately() {
        assertFalse(EqEngine.shouldApplyEffect(EqConfig(enabled = false), isAirPodsConnected = true))
        assertFalse(
            EqEngine.shouldApplyEffect(
                EqConfig(enabled = true, onlyWhenAirPodsConnected = true),
                isAirPodsConnected = false,
            ),
        )
        assertTrue(
            EqEngine.shouldApplyEffect(
                EqConfig(enabled = true, onlyWhenAirPodsConnected = true),
                isAirPodsConnected = true,
            ),
        )
        assertTrue(
            EqEngine.shouldApplyEffect(
                EqConfig(enabled = true, onlyWhenAirPodsConnected = false),
                isAirPodsConnected = false,
            ),
        )

        val bass = EqEngine.selectPreset(EqConfig(), EqEngine.BUILTIN_BASS_BOOST_ID)
        assertFalse(EqEngine.isModifiedFromActivePreset(bass))
        val tweaked = EqEngine.setBandGain(bass, bandIndex = 0, gainDb = 4.6f)
        assertTrue(EqEngine.isModifiedFromActivePreset(tweaked))
        val unknownActive = bass.copy(activePresetId = "nonexistent")
        assertTrue(EqEngine.isModifiedFromActivePreset(unknownActive))
    }

    @Test
    fun sanitizeGainsPadsTruncatesRoundsClampsAndRemovesNonFinite() {
        val dirty = listOf(15.26f, -14.89f, Float.NaN, Float.POSITIVE_INFINITY, -0.02f, 1.24f)
        val clean = EqEngine.sanitizeGains(dirty)
        assertEquals(EQ_BAND_COUNT, clean.size)
        assertEquals(listOf(12f, -12f, 0f, 0f, 0f, 1.2f, 0f, 0f, 0f, 0f), clean)
        assertEquals(0, clean[4].compareTo(0f)) // not -0.0f
    }

    @Test
    fun parseGraphicEqResamplesViaLog10InterpolationAndHandles127BandAutoEq() {
        // Exact log10 midpoint: 100 Hz -> 0 dB, 10000 Hz -> 10 dB => 1000 Hz must be 5.0 dB
        val twoPoint = EqEngine.parseGraphicEq("GraphicEQ: 100 0.0; 10000 10.0")
        assertNotNull(twoPoint)
        twoPoint!!
        assertEquals(0.0f, twoPoint[0], 0.001f) // 31 Hz clamped to min endpoint
        assertEquals(0.0f, twoPoint[1], 0.001f) // 62 Hz clamped to min endpoint
        assertEquals(5.0f, twoPoint[5], 0.001f) // 1000 Hz exact log10 midpoint
        assertEquals(10.0f, twoPoint[9], 0.001f) // 16000 Hz clamped to max endpoint

        // Full 127-band AutoEQ profile (20 Hz .. 20 kHz, log-spaced) following g(f) = 4 * (log10(f) - 3)
        // Expected at target f: 4 * (log10(f) - 3), clamped [-12, +12], rounded 0.1 dB
        val autoEq127 = buildString {
            append("# AutoEQ AirPods Pro 3 127-band\n")
            append("graphiceq: ")
            val logMin = log10(20.0)
            val logMax = log10(20000.0)
            for (i in 0 until 127) {
                if (i > 0) append("; ")
                val logF = logMin + (logMax - logMin) * i / 126.0
                val freq = 10.0.pow(logF)
                val gain = 4.0 * (logF - 3.0)
                append(String.format(Locale.US, "%.2f %.3f", freq, gain))
            }
        }
        val resampled = EqEngine.parseGraphicEq(autoEq127)
        assertNotNull(resampled)
        resampled!!
        EQ_CENTER_FREQUENCIES_HZ.forEachIndexed { idx, hz ->
            val expected = EqEngine.sanitizeGain((4.0 * (log10(hz.toDouble()) - 3.0)).toFloat())
            assertEquals("Band $hz Hz", expected, resampled[idx], 0.11f)
        }

        // Multiline, unsorted, colon/equals separators, duplicate frequencies averaged, clamping
        val messy = """
            # Header comment
            16000=18.0
            31: -15.0 # inline comment
            1000 2.0
            1000 4.0
        """.trimIndent()
        val parsedMessy = EqEngine.parseGraphicEq(messy)!!
        assertEquals(-12.0f, parsedMessy[0], 0.001f) // clamped
        assertEquals(3.0f, parsedMessy[5], 0.001f) // averaged (2.0 + 4.0) / 2
        assertEquals(12.0f, parsedMessy[9], 0.001f) // clamped
    }

    @Test
    fun parseGraphicEqHandlesDecimalCommasCsvPairsAndPreampHeader() {
        // European decimal commas (space-separated)
        val euro = EqEngine.parseGraphicEq("GraphicEQ: 31 -1,5; 1000 2,5; 16000 -0,5")
        assertNotNull(euro)
        euro!!
        assertEquals(-1.5f, euro[0], 0.001f)
        assertEquals(2.5f, euro[5], 0.001f)
        assertEquals(-0.5f, euro[9], 0.001f)

        // EqualizerAPO export with Preamp header line + decimal commas
        val apoExport = """
            Preamp: -4.2 dB
            # Generated by AutoEQ
            GraphicEQ: 31,0 4,2; 1000,0 0,0; 16000,0 -2,4
        """.trimIndent()
        val parsedApo = EqEngine.parseGraphicEq(apoExport)
        assertNotNull(parsedApo)
        parsedApo!!
        assertEquals(4.2f, parsedApo[0], 0.001f)
        assertEquals(0.0f, parsedApo[5], 0.001f)
        assertEquals(-2.4f, parsedApo[9], 0.001f)

        // CSV comma-separated pairs (both with and without space after comma)
        val csvSpaced = "31, 2.0\n62, -1.5\n16000, 3.0"
        val parsedCsvSpaced = EqEngine.parseGraphicEq(csvSpaced)
        assertNotNull(parsedCsvSpaced)
        parsedCsvSpaced!!
        assertEquals(2.0f, parsedCsvSpaced[0], 0.001f)
        assertEquals(-1.5f, parsedCsvSpaced[1], 0.001f)
        assertEquals(3.0f, parsedCsvSpaced[9], 0.001f)

        val csvCompact = "31,2.0\n62,-1.5\n16000,3.0"
        assertEquals(parsedCsvSpaced, EqEngine.parseGraphicEq(csvCompact))

        val csvSpacesAroundComma = "31 , 2.0; 62 , -1.5; 16000 , 3.0"
        assertEquals(parsedCsvSpaced, EqEngine.parseGraphicEq(csvSpacesAroundComma))
    }

    @Test
    fun parseGraphicEqRejectsMalformedInputs() {
        assertNull(EqEngine.parseGraphicEq(""))
        assertNull(EqEngine.parseGraphicEq("   \n # only comments"))
        assertNull(EqEngine.parseGraphicEq("Preamp: -4.2 dB"))
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 100 2.0")) // only 1 point
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 100 2.0; 100 4.0")) // only 1 unique frequency
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 0 2.0; 100 1.0")) // freq == 0
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: -50 2.0; 100 1.0")) // negative freq
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 50 NaN; 100 1.0"))
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 50 1.0; garbage; 100 2.0"))
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 50 1.0 2.0; 100 2.0"))
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 50 1,2,3; 100 2.0"))
        assertNull(EqEngine.parseGraphicEq("GraphicEQ: 50 1.2,3; 100 2.0"))
        assertNull(EqEngine.parseGraphicEq("31,, 2.0\n62, 1.0"))
        assertNull(EqEngine.parseGraphicEq("31,2.0,3.0\n62,1.0"))
    }

    @Test
    fun exportGraphicEqFormatsWithUsLocaleAndRoundTrips() {
        val gains = listOf(3.5f, 2.1f, 0f, -1.2f, -2.5f, 0.5f, 1.8f, 3.0f, 2.4f, -0.5f)
        val exported = EqEngine.exportGraphicEq(gains)
        assertTrue(exported.startsWith("GraphicEQ: 31 3.5; 62 2.1;"))
        assertTrue(exported.endsWith("16000 -0.5"))
        assertEquals(gains, EqEngine.parseGraphicEq(exported))
    }

    @Test
    fun serializationEscapesSpecialCharactersAndToleratesCorruptRows() {
        val gains = listOf(1.5f, -2.3f, 0f, 4.0f, 0f, -0.5f, 2.2f, 3.1f, 1.0f, -4.5f)
        val rawGains = EqEngine.serializeBandGains(gains)
        assertEquals(gains, EqEngine.deserializeBandGains(rawGains))
        assertEquals(List(EQ_BAND_COUNT) { 0f }, EqEngine.deserializeBandGains(null))

        val presets = listOf(
            EqPreset("c_1", "Rock | Metal \\ Live", gains, isBuiltIn = false),
            EqPreset("c_2", "Line1\nLine2\rEnd", List(EQ_BAND_COUNT) { 1f }, isBuiltIn = false),
        )
        val serialized = EqEngine.serializeCustomPresets(presets)
        val decoded = EqEngine.deserializeCustomPresets(serialized)
        assertEquals(2, decoded.size)
        assertEquals("Rock | Metal \\ Live", decoded[0].name)
        assertEquals(gains, decoded[0].bandGainsDb)
        assertEquals("Line1\nLine2\rEnd", decoded[1].name)

        // Mix valid rows with corrupt rows, built-in ID collision, and duplicate ID
        val corrupted = buildString {
            appendLine(serialized)
            appendLine("corrupt_missing_pipe")
            appendLine("a|b|c|extra")
            appendLine("dangling|escape\\")
            appendLine("${BUILTIN_FLAT_ID}|Fake Flat|0,0,0,0,0,0,0,0,0,0")
            appendLine("c_1|Duplicate ID|0,0,0,0,0,0,0,0,0,0")
            appendLine("c_3|Wrong Count|0,1,2")
            appendLine("c_4|Bad Float|0,abc,0,0,0,0,0,0,0,0")
            appendLine("c_5|Valid Survivor|1,1,1,1,1,1,1,1,1,1")
        }
        val survivors = EqEngine.deserializeCustomPresets(corrupted)
        assertEquals(listOf("c_1", "c_2", "c_5"), survivors.map { it.id })
    }

    @Test
    fun presetCrudEdgeCasesRespectImmutabilityLimitsAndFallbacks() {
        var counter = 0
        val nextId = { "custom_${++counter}" }

        // Select built-in preset & tweak band
        var cfg = EqEngine.selectPreset(EqConfig(), EqEngine.BUILTIN_VOCAL_ID)
        assertEquals(EqEngine.BUILTIN_VOCAL_ID, cfg.activePresetId)
        assertEquals(3.5f, cfg.bandGainsDb[6], 0.001f)
        cfg = EqEngine.setBandGain(cfg, 6, 5.0f)
        assertTrue(EqEngine.isModifiedFromActivePreset(cfg))
        // Out-of-bounds band index is a no-op
        assertEquals(cfg, EqEngine.setBandGain(cfg, -1, 3f))
        assertEquals(cfg, EqEngine.setBandGain(cfg, 10, 3f))

        // Blank preset name rejected
        val blankSave = EqEngine.saveCustomPreset(cfg, "   ", nextId)
        assertEquals(0, blankSave.config.customPresets.size)
        assertNotNull(blankSave.notice)

        // Long name truncated to MAX_PRESET_NAME_LEN
        val longName = "A".repeat(45)
        val saved1 = EqEngine.saveCustomPreset(cfg, longName, nextId)
        cfg = saved1.config
        assertEquals(1, cfg.customPresets.size)
        assertEquals(EqEngine.MAX_PRESET_NAME_LEN, cfg.customPresets[0].name.length)
        assertEquals("custom_1", cfg.activePresetId)
        assertFalse(EqEngine.isModifiedFromActivePreset(cfg))

        // Duplicate name auto-disambiguates while staying <= MAX_PRESET_NAME_LEN
        val savedDup = EqEngine.saveCustomPreset(cfg, longName, nextId)
        cfg = savedDup.config
        assertEquals(2, cfg.customPresets.size)
        assertTrue(cfg.customPresets[1].name.endsWith(" (2)"))
        assertTrue(cfg.customPresets[1].name.length <= EqEngine.MAX_PRESET_NAME_LEN)

        // Update built-in is rejected; update custom succeeds
        val updateBuiltIn = EqEngine.updateCustomPreset(cfg, BUILTIN_FLAT_ID)
        assertEquals(cfg, updateBuiltIn.config)
        cfg = EqEngine.setBandGain(cfg, 0, 6.0f)
        val updateCustom = EqEngine.updateCustomPreset(cfg, "custom_1")
        cfg = updateCustom.config
        assertEquals(6.0f, cfg.customPresets.first { it.id == "custom_1" }.bandGainsDb[0], 0.001f)

        // Rename built-in rejected; rename to existing preset rejected; rename self case-only allowed
        assertEquals(cfg, EqEngine.renameCustomPreset(cfg, BUILTIN_FLAT_ID, "New").config)
        val renamed = EqEngine.renameCustomPreset(cfg, "custom_1", "My Studio").config
        assertEquals("My Studio", renamed.customPresets.first { it.id == "custom_1" }.name)
        val caseOnly = EqEngine.renameCustomPreset(renamed, "custom_1", "my studio").config
        assertEquals("my studio", caseOnly.customPresets.first { it.id == "custom_1" }.name)
        val clash = EqEngine.renameCustomPreset(caseOnly, "custom_2", "My Studio")
        assertEquals(caseOnly, clash.config)
        cfg = caseOnly

        // Duplicate built-in preset creates custom copy
        val dupBuiltIn = EqEngine.duplicatePreset(cfg, EqEngine.BUILTIN_BASS_BOOST_ID, nextId)
        cfg = dupBuiltIn.config
        assertEquals("Bass Boost Copy", cfg.customPresets.last().name)
        assertEquals(cfg.customPresets.last().id, cfg.activePresetId)

        // Delete built-in rejected
        assertEquals(cfg, EqEngine.deleteCustomPreset(cfg, BUILTIN_FLAT_ID).config)

        // Delete active custom preset falls back to Flat & 0 dB
        val activeId = cfg.activePresetId
        val afterDeleteActive = EqEngine.deleteCustomPreset(cfg, activeId).config
        assertEquals(BUILTIN_FLAT_ID, afterDeleteActive.activePresetId)
        assertEquals(List(EQ_BAND_COUNT) { 0f }, afterDeleteActive.bandGainsDb)

        // Delete inactive custom preset keeps current active preset
        val withVocalActive = EqEngine.selectPreset(afterDeleteActive, EqEngine.BUILTIN_VOCAL_ID)
        val afterDeleteInactive = EqEngine.deleteCustomPreset(withVocalActive, "custom_2").config
        assertEquals(EqEngine.BUILTIN_VOCAL_ID, afterDeleteInactive.activePresetId)

        // Reset bands returns to Flat & 0 dB
        val reset = EqEngine.resetBands(withVocalActive)
        assertEquals(BUILTIN_FLAT_ID, reset.activePresetId)
        assertEquals(List(EQ_BAND_COUNT) { 0f }, reset.bandGainsDb)

        // Enforce MAX_CUSTOM_PRESETS = 32
        var full = EqConfig()
        repeat(EqEngine.MAX_CUSTOM_PRESETS) { i ->
            full = EqEngine.saveCustomPreset(full, "Preset $i", nextId).config
        }
        assertEquals(EqEngine.MAX_CUSTOM_PRESETS, full.customPresets.size)
        val overflowSave = EqEngine.saveCustomPreset(full, "Overflow", nextId)
        assertEquals(EqEngine.MAX_CUSTOM_PRESETS, overflowSave.config.customPresets.size)
        assertNotNull(overflowSave.notice)
        val overflowDup = EqEngine.duplicatePreset(full, BUILTIN_FLAT_ID, nextId)
        assertEquals(EqEngine.MAX_CUSTOM_PRESETS, overflowDup.config.customPresets.size)

        // Import GraphicEQ creates preset; when at limit, still applies curve with notice
        val imported = EqEngine.importGraphicEq(
            EqConfig(),
            "GraphicEQ: 31 4.0; 16000 -2.0",
            suggestedName = "AirPods Pro 3 Target",
            idGenerator = nextId,
        )
        assertEquals(1, imported.config.customPresets.size)
        assertEquals("AirPods Pro 3 Target", imported.config.customPresets[0].name)
        assertEquals(4.0f, imported.config.bandGainsDb[0], 0.001f)
        assertEquals(-2.0f, imported.config.bandGainsDb[9], 0.001f)

        val importedAtLimit = EqEngine.importGraphicEq(full, "GraphicEQ: 31 3.0; 16000 3.0", null, nextId)
        assertEquals(EqEngine.MAX_CUSTOM_PRESETS, importedAtLimit.config.customPresets.size)
        assertEquals(3.0f, importedAtLimit.config.bandGainsDb[0], 0.001f)

        // reduceAction wires toggles & preamp cleanly
        val toggled = EqEngine.reduceAction(EqConfig(), EqAction.SetEnabled(true)).config
        assertTrue(toggled.enabled)
        val manual = EqEngine.reduceAction(toggled, EqAction.SetManualPreamp(-3.5f)).config
        assertEquals(-3.5f, manual.manualPreampDb, 0.001f)
    }
}
