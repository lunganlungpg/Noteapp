package com.lungan.noteapp

import android.app.Application

class NoteApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Future: init WorkManager, Timber, etc.
    }
}
