package com.clover.app.data.local

import android.content.Context
import com.clover.app.data.sync.GitHubRepoSyncClient
import com.clover.app.domain.PartnerRole
import com.clover.app.domain.SyncMerger
import com.clover.app.domain.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CloverSettings(
    val coupleCode: String = "CLVR26",
    val activeRole: PartnerRole = PartnerRole.PARTNER_A,
    val partnerAName: String = "Dalton",
    val partnerBName: String = "My Love",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val supabaseUrl: String = "",
    val supabaseAnonKey: String = "",
    val googlePlacesApiKey: String = "",
    val lastPartnerAddress: String = "",
    val githubSyncRepo: String = "",
    val githubSyncToken: String = "",
    val seeded: Boolean = false
) {
    val isSupabaseConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && supabaseAnonKey.isNotBlank()

    val isGitHubSyncConfigured: Boolean
        get() = githubSyncRepo.isNotBlank() && githubSyncToken.isNotBlank()

    fun nameFor(role: PartnerRole): String =
        if (role == PartnerRole.PARTNER_A) partnerAName else partnerBName

    val activePartnerName: String
        get() = nameFor(activeRole)

    val otherPartnerName: String
        get() = nameFor(activeRole.other())
}

class PreferencesStore(context: Context) {
    private val prefs = context.getSharedPreferences("clover_prefs", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<CloverSettings> = _settings.asStateFlow()

    private fun load(): CloverSettings {
        val code = prefs.getString("couple_code", null) ?: SyncMerger.generateCoupleCode().also {
            prefs.edit().putString("couple_code", it).apply()
        }
        return CloverSettings(
            coupleCode = code,
            activeRole = runCatching {
                PartnerRole.valueOf(prefs.getString("active_role", PartnerRole.PARTNER_A.name)!!)
            }.getOrDefault(PartnerRole.PARTNER_A),
            partnerAName = prefs.getString("partner_a_name", "Dalton") ?: "Dalton",
            partnerBName = prefs.getString("partner_b_name", "My Love") ?: "My Love",
            themeMode = runCatching {
                ThemeMode.valueOf(prefs.getString("theme_mode", ThemeMode.SYSTEM.name)!!)
            }.getOrDefault(ThemeMode.SYSTEM),
            supabaseUrl = prefs.getString("supabase_url", "") ?: "",
            supabaseAnonKey = prefs.getString("supabase_anon_key", "") ?: "",
            googlePlacesApiKey = prefs.getString("google_places_key", "") ?: "",
            lastPartnerAddress = prefs.getString("last_partner_address", "") ?: "",
            githubSyncRepo = prefs.getString("github_sync_repo", "") ?: "",
            githubSyncToken = prefs.getString("github_sync_token", "") ?: "",
            seeded = prefs.getBoolean("seeded", false)
        )
    }

    fun update(transform: (CloverSettings) -> CloverSettings) {
        val next = transform(_settings.value)
        val normalizedGitHubRepo = if (next.githubSyncRepo.isBlank()) {
            ""
        } else {
            GitHubRepoSyncClient.normalizeRepoSlug(next.githubSyncRepo).ifBlank { next.githubSyncRepo.trim() }
        }
        prefs.edit()
            .putString("couple_code", SyncMerger.normalizeCoupleCode(next.coupleCode).ifBlank { "CLVR26" })
            .putString("active_role", next.activeRole.name)
            .putString("partner_a_name", next.partnerAName.ifBlank { "Partner A" })
            .putString("partner_b_name", next.partnerBName.ifBlank { "Partner B" })
            .putString("theme_mode", next.themeMode.name)
            .putString("supabase_url", next.supabaseUrl.trim().trimEnd('/'))
            .putString("supabase_anon_key", next.supabaseAnonKey.trim())
            .putString("google_places_key", next.googlePlacesApiKey.trim())
            .putString("last_partner_address", next.lastPartnerAddress.trim())
            .putString("github_sync_repo", normalizedGitHubRepo)
            .putString("github_sync_token", next.githubSyncToken.trim())
            .putBoolean("seeded", next.seeded)
            .apply()
        _settings.value = load()
    }
}
