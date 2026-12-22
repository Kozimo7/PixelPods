package com.pixelpods.app.data

import android.content.Context
import androidx.core.content.edit
import com.pixelpods.app.model.AutoResumeGrace
import com.pixelpods.app.model.PodsPreferences
import com.pixelpods.app.protocol.ProximityCrypto

interface PreferencesStore {
    fun load(): PodsPreferences
    fun save(prefs: PodsPreferences)
    fun loadProximityKeys(): Pair<ByteArray?, ByteArray?> = null to null
    fun saveProximityKeys(irk: ByteArray?, encKey: ByteArray?) = Unit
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
        const val KEY_PROXIMITY_IRK = "proximity_irk_hex"
        const val KEY_PROXIMITY_ENC = "proximity_enc_hex"
    }
}
