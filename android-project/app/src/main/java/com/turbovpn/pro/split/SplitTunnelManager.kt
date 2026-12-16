package com.turbovpn.pro.split

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.turbovpn.pro.data.model.AppSplitInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SplitTunnelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: SharedPreferences
) {
    companion object {
        private const val KEY_SPLIT_ENABLED = "split_tunnel_enabled"
        private const val KEY_EXCLUDED_PACKAGES = "split_tunnel_excluded_packages"
    }

    fun isSplitTunnelEnabled(): Boolean = prefs.getBoolean(KEY_SPLIT_ENABLED, false)

    fun setSplitTunnelEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPLIT_ENABLED, enabled).apply()
    }

    fun getExcludedPackages(): Set<String> {
        return prefs.getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())?.toSet() ?: emptySet()
    }

    fun toggleAppExclusion(packageName: String): Set<String> {
        val updated = getExcludedPackages().toMutableSet()
        if (updated.contains(packageName)) {
            updated.remove(packageName)
        } else {
            updated.add(packageName)
        }
        prefs.edit().putStringSet(KEY_EXCLUDED_PACKAGES, updated).apply()
        return updated
    }

    suspend fun loadInstalledUserApps(): List<AppSplitInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val excluded = getExcludedPackages()
        val selfPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val resolveInfos = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        resolveInfos
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { appInfo ->
                appInfo.packageName != selfPkg &&
                    (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0
            }
            .map { appInfo ->
                AppSplitInfo(
                    packageName = appInfo.packageName,
                    appName = pm.getApplicationLabel(appInfo).toString(),
                    isExcluded = excluded.contains(appInfo.packageName)
                )
            }
            .sortedWith(compareByDescending<AppSplitInfo> { it.isExcluded }.thenBy { it.appName.lowercase() })
    }
}
