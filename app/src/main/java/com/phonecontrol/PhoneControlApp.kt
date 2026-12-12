package com.phonecontrol

import android.app.Application

class PhoneControlApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }
}
