package com.pixelpods.app.bluetooth

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent

interface MediaControlPort {
    fun isMusicActive(): Boolean
    fun isInCall(): Boolean
    fun pauseMedia()
    fun resumeMedia()
}

class AndroidAudioMediaAdapter(context: Context) : MediaControlPort {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    override fun isMusicActive(): Boolean = audioManager?.isMusicActive == true

    override fun isInCall(): Boolean {
        val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        return mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    override fun pauseMedia() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
    }

    override fun resumeMedia() {
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val am = audioManager ?: return
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }
}
