package com.pixelpods.app

import android.app.Application
import com.pixelpods.app.data.PodsRepository
import org.lsposed.hiddenapibypass.HiddenApiBypass

class PixelPodsApp : Application() {

    lateinit var repository: PodsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val bypassStatus = runCatching {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/")
            "Active"
        }.getOrElse { err ->
            "Failed: ${err.javaClass.simpleName}: ${err.message}"
        }
        repository = PodsRepository(
            context = applicationContext,
            hiddenApiBypassStatus = bypassStatus,
        )
    }
}
