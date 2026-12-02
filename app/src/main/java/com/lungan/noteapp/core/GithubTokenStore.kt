package com.lungan.noteapp.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.githubTokenStore: DataStore<Preferences> by preferencesDataStore(
    name = "github_token"
)

/**
 * Stores the user's GitHub Personal Access Token (PAT) with the `gist` scope.
 * Used by [CloudExporter] to authenticate POST requests to the GitHub Gist API.
 */
class GithubTokenStore(private val context: Context) {
    private object Keys {
        val TOKEN = stringPreferencesKey("github_pat")
    }

    val token: Flow<String> = context.githubTokenStore.data.map { it[Keys.TOKEN] ?: "" }

    suspend fun setToken(token: String) {
        context.githubTokenStore.edit { it[Keys.TOKEN] = token.trim() }
    }

    suspend fun clearToken() {
        context.githubTokenStore.edit { it.remove(Keys.TOKEN) }
    }
}
