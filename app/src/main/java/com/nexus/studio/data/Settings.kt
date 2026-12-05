package com.nexus.studio.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Secrets (GitHub PAT, agent API keys live per-profile) kept in EncryptedSharedPreferences. */
class Settings(context: Context) {
    private val prefs: SharedPreferences = run {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "nexus_secrets", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private val _githubToken = MutableStateFlow(prefs.getString("github_token", "") ?: "")
    val githubToken: StateFlow<String> = _githubToken

    fun setGithubToken(token: String) {
        prefs.edit().putString("github_token", token.trim()).apply()
        _githubToken.value = token.trim()
    }

    val hasGithubToken: Boolean get() = _githubToken.value.isNotBlank()

    // Per-agent API keys live here (encrypted), not in Room.
    fun agentKey(id: Long): String = prefs.getString("agent_key_$id", "") ?: ""
    fun setAgentKey(id: Long, key: String) {
        prefs.edit().putString("agent_key_$id", key.trim()).apply()
    }
    fun clearAgentKey(id: Long) { prefs.edit().remove("agent_key_$id").apply() }

    // Execution bridge (Slice 3.5) — local agent-bridge /v1/exec endpoint.
    private val _execToken = MutableStateFlow(prefs.getString("exec_token", "") ?: "")
    val execToken: StateFlow<String> = _execToken
    private val _execUrl = MutableStateFlow(
        prefs.getString("exec_url", "") ?: "http://127.0.0.1:8787")
    val execUrl: StateFlow<String> = _execUrl

    fun setExecToken(token: String) {
        prefs.edit().putString("exec_token", token.trim()).apply()
        _execToken.value = token.trim()
    }
    fun setExecUrl(url: String) {
        prefs.edit().putString("exec_url", url.trim()).apply()
        _execUrl.value = url.trim()
    }
    val hasExecBridge: Boolean get() = _execToken.value.isNotBlank() && _execUrl.value.isNotBlank()
}
