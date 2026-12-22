package com.pixelpods.app.data

import android.content.Context
import androidx.core.content.edit
import com.pixelpods.app.model.AutoResumeGrace
import com.pixelpods.app.model.BUILTIN_FLAT_ID
import com.pixelpods.app.model.EqConfig
import com.pixelpods.app.model.PodsPreferences
import com.pixelpods.app.protocol.EqEngine
import com.pixelpods.app.protocol.ProximityCrypto

interface PreferencesStore {
    fun load(): PodsPreferences
    fun save(prefs: PodsPreferences)
    fun loadProximityKeys(): Pair<ByteArray?, ByteArray?> = null to null
    fun saveProximityKeys(irk: ByteArray?, encKey: ByteArray?) = Unit
    fun loadEqConfig(): EqConfig = EqConfig()
    fun saveEqConfig(config: EqConfig) = Unit
}

class SharedPrefsStore(context: Context) : PreferencesStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): PodsPreferences = PodsPreferences(
        associatedAddress = prefs.getString(KEY_ADDRESS, null),
        associatedName = prefs.getString(KEY_NAME, null),
        oneBudAncEnabled = prefs.getBoolean(KEY_ONE_BUD_ANC, true),
        autoPauseEnabled = prefs.getBoolean(KEY_AUTO_PAUSE, true),
        autoResumeGrace = AutoResumeGrace.fromSeconds(
            prefs.getInt(KEY_AUTO_RESUME_GRACE, AutoResumeGrace.SEC_60.seconds),
        ),
        autoConnectOnLidOpen = prefs.getBoolean(KEY_AUTO_CONNECT_LID, true),
        lowBatteryAlertsEnabled = prefs.getBoolean(KEY_LOW_BATTERY_ALERTS, true),
        caseOpenPopupEnabled = prefs.getBoolean(KEY_CASE_OPEN_POPUP, true),
        swapLeftRightTelemetry = prefs.getBoolean(KEY_SWAP_LR, false),
    )

    override fun save(prefs: PodsPreferences) {
        this.prefs.edit {
            putString(KEY_ADDRESS, prefs.associatedAddress)
            putString(KEY_NAME, prefs.associatedName)
            putBoolean(KEY_ONE_BUD_ANC, prefs.oneBudAncEnabled)
            putBoolean(KEY_AUTO_PAUSE, prefs.autoPauseEnabled)
            putInt(KEY_AUTO_RESUME_GRACE, prefs.autoResumeGrace.seconds)
            putBoolean(KEY_AUTO_CONNECT_LID, prefs.autoConnectOnLidOpen)
            putBoolean(KEY_LOW_BATTERY_ALERTS, prefs.lowBatteryAlertsEnabled)
            putBoolean(KEY_CASE_OPEN_POPUP, prefs.caseOpenPopupEnabled)
            putBoolean(KEY_SWAP_LR, prefs.swapLeftRightTelemetry)
        }
    }

    override fun loadProximityKeys(): Pair<ByteArray?, ByteArray?> {
        val irk = prefs.getString(KEY_PROXIMITY_IRK, null)
            ?.let(ProximityCrypto::hexToBytes)
            ?.takeIf { it.size == ProximityCrypto.KEY_LENGTH_BYTES }
        val encKey = prefs.getString(KEY_PROXIMITY_ENC, null)
            ?.let(ProximityCrypto::hexToBytes)
            ?.takeIf { it.size == ProximityCrypto.KEY_LENGTH_BYTES }
        return irk to encKey
    }

    override fun saveProximityKeys(irk: ByteArray?, encKey: ByteArray?) {
        prefs.edit {
            if (irk != null && irk.size == ProximityCrypto.KEY_LENGTH_BYTES) {
                putString(KEY_PROXIMITY_IRK, ProximityCrypto.bytesToHex(irk))
            } else {
                remove(KEY_PROXIMITY_IRK)
            }
            if (encKey != null && encKey.size == ProximityCrypto.KEY_LENGTH_BYTES) {
                putString(KEY_PROXIMITY_ENC, ProximityCrypto.bytesToHex(encKey))
            } else {
                remove(KEY_PROXIMITY_ENC)
            }
        }
    }

    override fun loadEqConfig(): EqConfig {
        val customPresets = EqEngine.deserializeCustomPresets(
            prefs.getString(KEY_EQ_CUSTOM_PRESETS, null),
        )
        val savedActiveId = prefs.getString(KEY_EQ_ACTIVE_PRESET_ID, BUILTIN_FLAT_ID)
            ?.takeIf { it.isNotBlank() }
            ?: BUILTIN_FLAT_ID
        val bandGains = EqEngine.deserializeBandGains(
            prefs.getString(KEY_EQ_BAND_GAINS, null),
        )
        val loaded = EqConfig(
            enabled = prefs.getBoolean(KEY_EQ_ENABLED, false),
            onlyWhenAirPodsConnected = prefs.getBoolean(KEY_EQ_ONLY_AIRPODS, true),
            autoPreampEnabled = prefs.getBoolean(KEY_EQ_AUTO_PREAMP, true),
            manualPreampDb = EqEngine.sanitizePreamp(prefs.getFloat(KEY_EQ_MANUAL_PREAMP, 0f)),
            limiterEnabled = prefs.getBoolean(KEY_EQ_LIMITER, true),
            activePresetId = savedActiveId,
            bandGainsDb = bandGains,
            customPresets = customPresets,
        )
        return if (EqEngine.findPreset(loaded, loaded.activePresetId) != null) {
            loaded
        } else {
            loaded.copy(activePresetId = BUILTIN_FLAT_ID)
        }
    }

    override fun saveEqConfig(config: EqConfig) {
        prefs.edit {
            putBoolean(KEY_EQ_ENABLED, config.enabled)
            putBoolean(KEY_EQ_ONLY_AIRPODS, config.onlyWhenAirPodsConnected)
            putBoolean(KEY_EQ_AUTO_PREAMP, config.autoPreampEnabled)
            putFloat(KEY_EQ_MANUAL_PREAMP, EqEngine.sanitizePreamp(config.manualPreampDb))
            putBoolean(KEY_EQ_LIMITER, config.limiterEnabled)
            putString(KEY_EQ_ACTIVE_PRESET_ID, config.activePresetId)
            putString(KEY_EQ_BAND_GAINS, EqEngine.serializeBandGains(config.bandGainsDb))
            putString(KEY_EQ_CUSTOM_PRESETS, EqEngine.serializeCustomPresets(config.customPresets))
        }
    }

    private companion object {
        const val PREFS_NAME = "pixelpods_prefs"
        const val KEY_ADDRESS = "associated_address"
        const val KEY_NAME = "associated_name"
        const val KEY_ONE_BUD_ANC = "one_bud_anc"
        const val KEY_AUTO_PAUSE = "auto_pause"
        const val KEY_AUTO_RESUME_GRACE = "auto_resume_grace_seconds"
        const val KEY_AUTO_CONNECT_LID = "auto_connect_lid"
        const val KEY_LOW_BATTERY_ALERTS = "low_battery_alerts"
        const val KEY_CASE_OPEN_POPUP = "case_open_popup"
        const val KEY_SWAP_LR = "swap_left_right_telemetry"
        const val KEY_PROXIMITY_IRK = "proximity_irk_hex"
        const val KEY_PROXIMITY_ENC = "proximity_enc_hex"
        const val KEY_EQ_ENABLED = "eq_enabled"
        const val KEY_EQ_ONLY_AIRPODS = "eq_only_when_airpods_connected"
        const val KEY_EQ_AUTO_PREAMP = "eq_auto_preamp"
        const val KEY_EQ_MANUAL_PREAMP = "eq_manual_preamp_db"
        const val KEY_EQ_LIMITER = "eq_limiter_enabled"
        const val KEY_EQ_ACTIVE_PRESET_ID = "eq_active_preset_id"
        const val KEY_EQ_BAND_GAINS = "eq_band_gains"
        const val KEY_EQ_CUSTOM_PRESETS = "eq_custom_presets"
    }
}
