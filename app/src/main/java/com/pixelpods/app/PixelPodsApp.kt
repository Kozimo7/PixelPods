package com.pixelpods.app

import android.app.Application
import com.pixelpods.app.data.PodsRepository
import org.lsposed.hiddenapibypass.HiddenApiBypass

class PixelPodsApp : Application() {

    lateinit var repository: PodsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        runCatching {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/")
        }
        repository = PodsRepository(applicationContext)
    }
}
