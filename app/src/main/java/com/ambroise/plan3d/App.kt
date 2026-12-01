package com.ambroise.plan3d

import android.app.Application
import com.ambroise.plan3d.ui.Palette

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Palette.load(this)
    }
}
