package com.mrndstvndv.search.manager

import android.content.Context
import android.net.Uri
import com.mrndstvndv.search.alias.AliasEntry
import com.mrndstvndv.search.alias.AliasRepository
import com.mrndstvndv.search.provider.ProviderRankingRepository
import com.mrndstvndv.search.provider.settings.ColorPalette
import com.mrndstvndv.search.provider.settings.FileSearchSettings
import com.mrndstvndv.search.provider.settings.SettingsRepository
import com.mrndstvndv.search.provider.settings.SettingsRegistry
import com.mrndstvndv.search.provider.settings.ProviderSettingsRepository
import com.mrndstvndv.search.provider.settings.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Manages backup and restore operations for app settings.
 * Exports/imports settings as JSON using Storage Access Framework (SAF).
 */
class BackupRestoreManager(
    private val context: Context,
) {
    companion object {
        const val CURRENT_VERSION = 1
        const val BACKUP_FILE_PREFIX = "search_backup_"
        const val BACKUP_FILE_EXTENSION = ".json"
        const val MIME_TYPE_JSON = "application/json"

        // JSON Keys
        private const val KEY_VERSION = "version"
        private const val KEY_TIMESTAMP = "timestamp"
        private const val KEY_APP_VERSION_CODE = "appVersionCode"
        private const val KEY_APP_VERSION_NAME = "appVersionName"
        private const val KEY_PROVIDER_SETTINGS = "providerSettings"
        private const val KEY_PROVIDER_RANKINGS = "providerRankings"
        private const val KEY_ALIASES = "aliases"

        private const val KEY_APPEARANCE = "appearance"
        private const val KEY_BEHAVIOR = "behavior"
        private const val KEY_ENABLED_PROVIDERS = "enabledProviders"

        // Appearance Keys
        private const val KEY_TRANSLUCENT_RESULTS = "translucentResults"
        private const val KEY_BACKGROUND_OPACITY = "backgroundOpacity"
        private const val KEY_SEARCH_BAR_TRANSPARENCY = "searchBarTransparency"
        private const val KEY_SEARCH_BAR_BORDER_THICKNESS = "searchBarBorderThickness"
        private const val KEY_APP_LIST_ICON_BACKGROUND_TRANSPARENCY = "appListIconBackgroundTransparency"
        private const val KEY_SEARCH_BAR_POSITION = "searchBarPosition"
        private const val KEY_BACKGROUND_BLUR_STRENGTH = "backgroundBlurStrength"
        private const val KEY_FIRST_RESULT_HIGHLIGHT_ENABLED = "firstResultHighlightEnabled"
        private const val KEY_FIRST_RESULT_HIGHLIGHT_MODE = "firstResultHighlightMode"
        private const val KEY_FIRST_RESULT_BORDER_THICKNESS = "firstResultBorderThickness"
        private const val KEY_FIRST_RESULT_CHANGE_ANIMATION_ENABLED = "firstResultChangeAnimationEnabled"
        private const val KEY_FIRST_RESULT_COLOR_ANIMATION_ENABLED = "firstResultColorAnimationEnabled"
        private const val KEY_ALWAYS_SHOW_ENTER_BADGE = "alwaysShowEnterBadge"
        private const val KEY_THEME_MODE = "themeMode"
        private const val KEY_COLOR_PALETTE = "colorPalette"
        private const val KEY_PURE_BLACK = "pureBlack"
        private const val KEY_DECEMBER_SNOW_ENABLED = "decemberSnowEnabled"

        // Behavior Keys
        private const val KEY_ANIMATIONS_ENABLED = "animationsEnabled"
        private const val KEY_ACTIVITY_INDICATOR_DELAY_MS = "activityIndicatorDelayMs"
        private const val KEY_BACKGROUND_ANIMATION_DELAY_MS = "backgroundAnimationDelayMs"
        private const val KEY_REVEAL_ANIMATION_ENABLED = "revealAnimationEnabled"

        // Ranking Keys
        private const val KEY_PROVIDER_ORDER = "providerOrder"
        private const val KEY_RESULT_FREQUENCY = "resultFrequency"
        private const val KEY_USE_FREQUENCY_RANKING = "useFrequencyRanking"
    }

    /**
     * Result of a backup operation.
     */
    sealed class BackupResult {
        data class Success(
            val uri: Uri,
            val sizeBytes: Long,
        ) : BackupResult()

        data class Error(
            val message: String,
        ) : BackupResult()
    }

    /**
     * Result of a restore operation.
     */
    sealed class RestoreResult {
        data class Success(
            val settingsRestored: Int,
            val aliasesRestored: Int,
            val warnings: List<String>,
        ) : RestoreResult()

        data class Error(
            val message: String,
        ) : RestoreResult()
    }

    /**
     * Preview data for confirmation dialog before restore.
     */
    data class BackupPreview(
        val version: Int,
        val timestamp: Long,
        val webSearchSitesCount: Int,
        val quicklinksCount: Int,
        val aliasesCount: Int,
        val fileSearchRootsCount: Int,
        val enabledProvidersCount: Int,
        val termuxCommandsCount: Int,
        val hasAppearanceSettings: Boolean,
        val hasBehaviorSettings: Boolean,
    ) {
        fun formattedTimestamp(): String {
            val date = Date(timestamp)
            val format = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())
            return format.format(date)
        }
    }

    /**
     * Creates a backup JSON containing all app settings.
     */
    suspend fun createBackup(
        settingsRepository: SettingsRepository,
        rankingRepository: ProviderRankingRepository,
        aliasRepository: AliasRepository,
    ): JSONObject =
        withContext(Dispatchers.IO) {
            val backup = JSONObject()

            // Metadata
            backup.put(KEY_VERSION, CURRENT_VERSION)
            backup.put(KEY_TIMESTAMP, System.currentTimeMillis())
            backup.put(KEY_APP_VERSION_CODE, getAppVersionCode())
            backup.put(KEY_APP_VERSION_NAME, getAppVersionName())

            // Provider Settings (dynamically from registry)
            val providerSettings = SettingsRegistry.exportAll()

            // Appearance settings
            val appearance = JSONObject()
            appearance.put(
                KEY_TRANSLUCENT_RESULTS,
                settingsRepository.translucentResultsEnabled.value,
            )
            appearance.put(
                KEY_BACKGROUND_OPACITY,
                settingsRepository.backgroundOpacity.value.toDouble(),
            )
            appearance.put(
                KEY_SEARCH_BAR_TRANSPARENCY,
                settingsRepository.searchBarTransparency.value.toDouble(),
            )
            appearance.put(
                KEY_SEARCH_BAR_BORDER_THICKNESS,
                settingsRepository.searchBarBorderThickness.value.toDouble(),
            )
            appearance.put(
                KEY_APP_LIST_ICON_BACKGROUND_TRANSPARENCY,
                settingsRepository.appListIconBackgroundTransparency.value.toDouble(),
            )
            appearance.put(
                KEY_BACKGROUND_BLUR_STRENGTH,
                settingsRepository.backgroundBlurStrength.value.toDouble(),
            )
            appearance.put(KEY_SEARCH_BAR_POSITION, settingsRepository.searchBarPosition.value.name)
            appearance.put(
                KEY_FIRST_RESULT_HIGHLIGHT_ENABLED,
                settingsRepository.firstResultHighlightEnabled.value,
            )
            appearance.put(
                KEY_FIRST_RESULT_HIGHLIGHT_MODE,
                settingsRepository.firstResultHighlightMode.value.name,
            )
            appearance.put(
                KEY_FIRST_RESULT_BORDER_THICKNESS,
                settingsRepository.firstResultBorderThickness.value.toDouble(),
            )
            appearance.put(
                KEY_FIRST_RESULT_CHANGE_ANIMATION_ENABLED,
                settingsRepository.firstResultChangeAnimationEnabled.value,
            )
            appearance.put(
                KEY_FIRST_RESULT_COLOR_ANIMATION_ENABLED,
                settingsRepository.firstResultColorAnimationEnabled.value,
            )
            appearance.put(
                KEY_ALWAYS_SHOW_ENTER_BADGE,
                settingsRepository.alwaysShowEnterBadge.value,
            )
            appearance.put(KEY_THEME_MODE, settingsRepository.themePreferences.value.mode.name)
            appearance.put(KEY_COLOR_PALETTE, settingsRepository.themePreferences.value.palette.name)
            appearance.put(KEY_PURE_BLACK, settingsRepository.themePreferences.value.pureBlack)
            appearance.put(KEY_DECEMBER_SNOW_ENABLED, settingsRepository.decemberSnowEnabled.value)
            providerSettings.put(KEY_APPEARANCE, appearance)

            // Behavior settings
            val behavior = JSONObject()
            behavior.put(
                KEY_ANIMATIONS_ENABLED,
                settingsRepository.motionPreferences.value.animationsEnabled,
            )
            behavior.put(
                KEY_ACTIVITY_INDICATOR_DELAY_MS,
                settingsRepository.activityIndicatorDelayMs.value,
            )
            behavior.put(
                KEY_BACKGROUND_ANIMATION_DELAY_MS,
                settingsRepository.backgroundAnimationDelayMs.value,
            )
            behavior.put(
                KEY_REVEAL_ANIMATION_ENABLED,
                settingsRepository.revealAnimationEnabled.value,
            )
            providerSettings.put(KEY_BEHAVIOR, behavior)

            // Enabled providers
            providerSettings.put(
                KEY_ENABLED_PROVIDERS,
                JSONObject(settingsRepository.enabledProviders.value),
            )

            backup.put(KEY_PROVIDER_SETTINGS, providerSettings)

            // Provider Rankings
            val rankings = JSONObject()
            rankings.put(KEY_PROVIDER_ORDER, JSONArray(rankingRepository.providerOrder.value))
            rankings.put(KEY_RESULT_FREQUENCY, JSONObject(rankingRepository.resultFrequency.value))
            rankings.put(KEY_USE_FREQUENCY_RANKING, rankingRepository.useFrequencyRanking.value)
            backup.put(KEY_PROVIDER_RANKINGS, rankings)

            // Aliases
            val aliasesArray = JSONArray()
            aliasRepository.aliases.value.forEach { entry ->
                aliasesArray.put(entry.toJson())
            }
            backup.put(KEY_ALIASES, aliasesArray)

            backup
        }

    /**
     * Writes a backup JSON to the specified URI.
     */
    suspend fun writeBackupToUri(
        uri: Uri,
        backupJson: JSONObject,
    ): BackupResult =
        withContext(Dispatchers.IO) {
            try {
                val bytes = backupJson.toString(2).toByteArray(Charsets.UTF_8)
                context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(bytes)
                } ?: return@withContext BackupResult.Error("Could not open file for writing")

                BackupResult.Success(uri, bytes.size.toLong())
            } catch (e: IOException) {
                BackupResult.Error("Failed to save backup: ${e.message}")
            } catch (e: SecurityException) {
                BackupResult.Error("Permission denied: ${e.message}")
            }
        }

    /**
     * Reads and validates a backup JSON from the specified URI.
     */
    suspend fun readBackupFromUri(uri: Uri): Result<JSONObject> =
        withContext(Dispatchers.IO) {
            try {
                val jsonString =
                    context.contentResolver.openInputStream(uri)?.use { inputStream ->
                        inputStream.bufferedReader().readText()
                    } ?: return@withContext Result.failure(IOException("Could not open file for reading"))

                val json = JSONObject(jsonString)

                // Basic validation
                if (!json.has(KEY_VERSION)) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Invalid backup file: missing version"),
                    )
                }

                val version = json.optInt(KEY_VERSION, -1)
                if (version < 1) {
                    return@withContext Result.failure(
                        IllegalArgumentException("Invalid backup file: invalid version"),
                    )
                }

                if (version > CURRENT_VERSION) {
                    return@withContext Result.failure(
                        IllegalArgumentException(
                            "Backup was created with a newer app version. Please update the app first.",
                        ),
                    )
                }

                Result.success(json)
            } catch (e: IOException) {
                Result.failure(IOException("Failed to read backup file: ${e.message}"))
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Invalid backup file: not a valid JSON"))
            } catch (e: SecurityException) {
                Result.failure(SecurityException("Permission denied: ${e.message}"))
            }
        }

    /**
     * Parses a backup JSON to create a preview for the confirmation dialog.
     */
    fun parseBackupPreview(backupJson: JSONObject): BackupPreview? =
        try {
            val version = backupJson.optInt(KEY_VERSION, -1)
            val timestamp = backupJson.optLong(KEY_TIMESTAMP, 0L)

            val providerSettings = backupJson.optJSONObject(KEY_PROVIDER_SETTINGS)

            // Web search
            val webSearch =
                providerSettings?.let {
                    SettingsRegistry.getProviderJson(
                        it,
                        "web-search",
                    )
                }
            val sitesCount = webSearch?.optJSONArray("sites")?.length() ?: 0
            val quicklinksCount = webSearch?.optJSONArray("quicklinks")?.length() ?: 0

            // File search
            val fileSearch =
                providerSettings?.let {
                    SettingsRegistry.getProviderJson(
                        it,
                        "file-search",
                    )
                }
            val rootsCount = fileSearch?.optJSONArray("roots")?.length() ?: 0

            // Enabled providers
            val enabledProviders = providerSettings?.optJSONObject(KEY_ENABLED_PROVIDERS)
            val enabledCount = enabledProviders?.length() ?: 0

            // Termux commands
            val termux = providerSettings?.let { SettingsRegistry.getProviderJson(it, "termux") }
            val termuxCount = termux?.optJSONArray("commands")?.length() ?: 0

            // Appearance and behavior
            val hasAppearance = providerSettings?.has(KEY_APPEARANCE) == true
            val hasBehavior = providerSettings?.has(KEY_BEHAVIOR) == true

            // Aliases
            val aliasesCount = backupJson.optJSONArray(KEY_ALIASES)?.length() ?: 0

            BackupPreview(
                version = version,
                timestamp = timestamp,
                webSearchSitesCount = sitesCount,
                quicklinksCount = quicklinksCount,
                aliasesCount = aliasesCount,
                fileSearchRootsCount = rootsCount,
                enabledProvidersCount = enabledCount,
                termuxCommandsCount = termuxCount,
                hasAppearanceSettings = hasAppearance,
                hasBehaviorSettings = hasBehavior,
            )
        } catch (e: Exception) {
            null
        }

    /**
     * Restores settings from a backup JSON.
     * Uses partial restore strategy: continues on individual failures and collects warnings.
     */
    suspend fun restoreFromBackup(
        backupJson: JSONObject,
        settingsRepository: SettingsRepository,
        rankingRepository: ProviderRankingRepository,
        aliasRepository: AliasRepository,
    ): RestoreResult =
        withContext(Dispatchers.IO) {
            val warnings = mutableListOf<String>()
            var settingsRestored = 0
            var aliasesRestored = 0

            try {
                val providerSettings = backupJson.optJSONObject(KEY_PROVIDER_SETTINGS)

                // Restore generic provider settings dynamically via registry
                if (providerSettings != null) {
                    val importResults = SettingsRegistry.importAll(providerSettings)
                    importResults.forEach { (id, success) ->
                        if (success) {
                            settingsRestored++
                            if (id == "file-search") {
                                @Suppress("UNCHECKED_CAST")
                                val fileSearchRepo =
                                    SettingsRegistry.get(
                                        "file-search",
                                    ) as? ProviderSettingsRepository<FileSearchSettings>
                                fileSearchRepo?.value?.roots?.takeIf { it.isNotEmpty() }?.let {
                                        roots ->
                                    warnings.add(
                                        "${roots.size} file search folder(s) may need permission",
                                    )
                                }
                            }
                        } else {
                            if (SettingsRegistry.getProviderJson(providerSettings, id) != null) {
                                warnings.add("Failed to restore settings for provider: $id")
                            }
                        }
                    }
                }

                // Restore Appearance Settings (still using old repository for global settings)
                providerSettings?.optJSONObject(KEY_APPEARANCE)?.let { appearanceJson ->
                    try {
                        settingsRepository.setTranslucentResultsEnabled(
                            appearanceJson.optBoolean(KEY_TRANSLUCENT_RESULTS, true),
                        )
                        settingsRepository.setBackgroundOpacity(
                            appearanceJson.optDouble(KEY_BACKGROUND_OPACITY, 0.35).toFloat(),
                        )
                        settingsRepository.setSearchBarTransparency(
                            appearanceJson.optDouble(KEY_SEARCH_BAR_TRANSPARENCY, 0.0).toFloat(),
                        )
                        settingsRepository.setSearchBarBorderThickness(
                            appearanceJson.optDouble(KEY_SEARCH_BAR_BORDER_THICKNESS, 0.0).toFloat(),
                        )
                        settingsRepository.setAppListIconBackgroundTransparency(
                            appearanceJson.optDouble(KEY_APP_LIST_ICON_BACKGROUND_TRANSPARENCY, 0.0).toFloat(),
                        )
                        settingsRepository.setBackgroundBlurStrength(
                            appearanceJson.optDouble(KEY_BACKGROUND_BLUR_STRENGTH, 0.5).toFloat(),
                        )
                        settingsRepository.setFirstResultHighlightEnabled(
                            appearanceJson.optBoolean(KEY_FIRST_RESULT_HIGHLIGHT_ENABLED, true),
                        )
                        appearanceJson.optString(
                            KEY_FIRST_RESULT_HIGHLIGHT_MODE,
                        )?.takeIf { it.isNotBlank() }?.let {
                                modeName ->
                            settingsRepository.setFirstResultHighlightMode(
                                com.mrndstvndv.search.provider.settings.FirstResultHighlightMode.fromStorageValue(
                                    modeName,
                                ),
                            )
                        }
                        settingsRepository.setFirstResultBorderThickness(
                            appearanceJson.optDouble(
                                KEY_FIRST_RESULT_BORDER_THICKNESS,
                                settingsRepository.firstResultBorderThickness.value.toDouble(),
                            ).toFloat(),
                        )
                        settingsRepository.setFirstResultChangeAnimationEnabled(
                            appearanceJson.optBoolean(
                                KEY_FIRST_RESULT_CHANGE_ANIMATION_ENABLED,
                                true,
                            ),
                        )
                        settingsRepository.setFirstResultColorAnimationEnabled(
                            appearanceJson.optBoolean(
                                KEY_FIRST_RESULT_COLOR_ANIMATION_ENABLED,
                                false,
                            ),
                        )
                        settingsRepository.setAlwaysShowEnterBadge(
                            appearanceJson.optBoolean(KEY_ALWAYS_SHOW_ENTER_BADGE, false),
                        )
                        appearanceJson.optString(KEY_SEARCH_BAR_POSITION)?.let { positionName ->
                            try {
                                val position =
                                    com.mrndstvndv.search.provider.settings.SearchBarPosition.valueOf(
                                        positionName,
                                    )
                                settingsRepository.setSearchBarPosition(position)
                            } catch (e: IllegalArgumentException) {
                                warnings.add("Invalid search bar position in backup")
                            }
                        }
                        if (appearanceJson.has(KEY_THEME_MODE)) {
                            settingsRepository.setThemeMode(
                                ThemeMode.fromStorageValue(appearanceJson.optString(KEY_THEME_MODE)),
                            )
                        }
                        if (appearanceJson.has(KEY_COLOR_PALETTE)) {
                            settingsRepository.setColorPalette(
                                ColorPalette.fromStorageValue(appearanceJson.optString(KEY_COLOR_PALETTE)),
                            )
                        }
                        if (appearanceJson.has(KEY_PURE_BLACK)) {
                            settingsRepository.setPureBlack(appearanceJson.optBoolean(KEY_PURE_BLACK, false))
                        }
                        if (appearanceJson.has(KEY_DECEMBER_SNOW_ENABLED)) {
                            settingsRepository.setDecemberSnowEnabled(
                                appearanceJson.optBoolean(KEY_DECEMBER_SNOW_ENABLED, true),
                            )
                        }
                        settingsRestored++
                    } catch (e: Exception) {
                        warnings.add("Failed to restore appearance settings")
                    }
                }

                // Restore Behavior Settings (still using old repository for global settings)
                providerSettings?.optJSONObject(KEY_BEHAVIOR)?.let { behaviorJson ->
                    try {
                        settingsRepository.setAnimationsEnabled(
                            behaviorJson.optBoolean(KEY_ANIMATIONS_ENABLED, true),
                        )
                        settingsRepository.setActivityIndicatorDelayMs(
                            behaviorJson.optInt(KEY_ACTIVITY_INDICATOR_DELAY_MS, 250),
                        )
                        settingsRepository.setBackgroundAnimationDelayMs(
                            behaviorJson.optInt(KEY_BACKGROUND_ANIMATION_DELAY_MS, 200),
                        )
                        settingsRepository.setRevealAnimationEnabled(
                            behaviorJson.optBoolean(KEY_REVEAL_ANIMATION_ENABLED, true),
                        )
                        settingsRestored++
                    } catch (e: Exception) {
                        warnings.add("Failed to restore behavior settings")
                    }
                }

                // Restore Enabled Providers (still using old repository for global settings)
                providerSettings?.optJSONObject(KEY_ENABLED_PROVIDERS)?.let { enabledJson ->
                    try {
                        val keys = enabledJson.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            settingsRepository.setProviderEnabled(key, enabledJson.getBoolean(key))
                        }
                        settingsRestored++
                    } catch (e: Exception) {
                        warnings.add("Failed to restore provider toggle states")
                    }
                }

                // Restore Provider Rankings
                backupJson.optJSONObject(KEY_PROVIDER_RANKINGS)?.let { rankingsJson ->
                    try {
                        // Provider order
                        rankingsJson.optJSONArray(KEY_PROVIDER_ORDER)?.let { orderArray ->
                            val order =
                                (0 until orderArray.length()).map {
                                    orderArray.getString(
                                        it,
                                    )
                                }
                            rankingRepository.setProviderOrder(order)
                        }

                        // Use frequency ranking
                        if (rankingsJson.has(KEY_USE_FREQUENCY_RANKING)) {
                            rankingRepository.setUseFrequencyRanking(
                                rankingsJson.getBoolean(KEY_USE_FREQUENCY_RANKING),
                            )
                        }

                        // Note: Result frequency is intentionally not restored as it's usage-based data
                        settingsRestored++
                    } catch (e: Exception) {
                        warnings.add("Failed to restore provider rankings")
                    }
                }

                // Restore Aliases
                backupJson.optJSONArray(KEY_ALIASES)?.let { aliasesArray ->
                    var duplicateCount = 0
                    for (i in 0 until aliasesArray.length()) {
                        try {
                            val aliasJson = aliasesArray.optJSONObject(i)
                            val entry = AliasEntry.fromJson(aliasJson)
                            if (entry != null) {
                                val result = aliasRepository.addAlias(entry.alias, entry.target)
                                when (result) {
                                    AliasRepository.SaveResult.SUCCESS -> {
                                        aliasesRestored++
                                    }

                                    AliasRepository.SaveResult.DUPLICATE -> {
                                        duplicateCount++
                                    }

                                    AliasRepository.SaveResult.INVALID_ALIAS -> { /* skip */ }
                                }
                            }
                        } catch (e: Exception) {
                            // Skip invalid alias entry
                        }
                    }
                    if (duplicateCount > 0) {
                        warnings.add("$duplicateCount alias(es) skipped (already exist)")
                    }
                }

                RestoreResult.Success(
                    settingsRestored = settingsRestored,
                    aliasesRestored = aliasesRestored,
                    warnings = warnings,
                )
            } catch (e: Exception) {
                RestoreResult.Error("Failed to restore backup: ${e.message}")
            }
        }

    /**
     * Generates a suggested filename for the backup.
     */
    fun generateBackupFilename(): String {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "$BACKUP_FILE_PREFIX$timestamp$BACKUP_FILE_EXTENSION"
    }

    private fun getAppVersionCode(): Int =
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                packageInfo.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode
            }
        } catch (e: Exception) {
            0
        }

    private fun getAppVersionName(): String =
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: "unknown"
        } catch (e: Exception) {
            "unknown"
        }
}
