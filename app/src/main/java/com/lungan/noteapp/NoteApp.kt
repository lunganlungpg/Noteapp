package com.lungan.noteapp

import android.app.Application
import com.lungan.noteapp.ai.ApiKeyStore
import com.lungan.noteapp.ai.GeminiClient
import com.lungan.noteapp.data.NoteRepository
import com.lungan.noteapp.pen.SettingsRepository
import com.lungan.noteapp.typeset.TypesetPainter
import com.lungan.noteapp.typeset.UserFonts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/** App-wide services, created once. */
class NoteApp : Application() {
    lateinit var repo: NoteRepository; private set
    lateinit var settings: SettingsRepository; private set
    lateinit var painter: TypesetPainter; private set
    lateinit var fonts: UserFonts; private set
    lateinit var keys: ApiKeyStore; private set
    lateinit var gemini: GeminiClient; private set

    /** Model chosen in Settings; read by the Gemini client for every request. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile var geminiModel: String = GeminiClient.DEFAULT_MODEL

    override fun onCreate() {
        super.onCreate()
        instance = this
        repo = NoteRepository(this)
        settings = SettingsRepository(this)
        painter = TypesetPainter(this)
        fonts = UserFonts(this, painter)
        keys = ApiKeyStore(this)
        gemini = GeminiClient(apiKey = { keys.key.value }, model = { geminiModel })
        scope.launch {
            settings.settings.collect {
                val m = it.geminiModel.ifBlank { GeminiClient.DEFAULT_MODEL }
                if (m != geminiModel) gemini.useChosenModel()
                geminiModel = m
            }
        }
        // a retired or unknown model is replaced automatically; remember the replacement
        gemini.onModelReplaced = { m -> scope.launch { settings.update({ s -> s.copy(geminiModel = m) }, settings.settings.first()) } }
    }

    companion object {
        lateinit var instance: NoteApp; private set
    }
}
