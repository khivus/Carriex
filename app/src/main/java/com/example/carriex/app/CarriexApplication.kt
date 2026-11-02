package com.example.carriex.app

import android.app.Application
import com.example.carriex.diagnostics.AppDiagnostics

class CarriexApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppDiagnostics.initialize(this)
    }
}
