package com.lungan.noteapp

import android.app.Application
import com.lungan.noteapp.data.NoteRepository
import com.lungan.noteapp.pen.SettingsRepository
import com.lungan.noteapp.recog.CalibrationStore
import com.lungan.noteapp.recog.InkTextRecognizer
import com.lungan.noteapp.typeset.TypesetPainter

/** App-wide services, created once. */
class NoteApp : Application() {
    lateinit var repo: NoteRepository; private set
    lateinit var settings: SettingsRepository; private set
    lateinit var calibration: CalibrationStore; private set
    lateinit var ink: InkTextRecognizer; private set
    lateinit var painter: TypesetPainter; private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        repo = NoteRepository(this)
        settings = SettingsRepository(this)
        calibration = CalibrationStore(this)
        ink = InkTextRecognizer()
        painter = TypesetPainter(this)
    }

    companion object {
        lateinit var instance: NoteApp; private set
    }
}
