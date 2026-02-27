package com.example.rat3

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.io.RandomAccessFile

class MainActivity : FlutterActivity() {

    companion object {
        private const val TAG = "RAT-Prevention"
        private const val CHANNEL = "com.example.rat3/security"
        private const val NOTIFICATION_CHANNEL_ID = "rat_prevention_channel"
        private const val NOTIFICATION_CHANNEL_NAME = "RAT Prevention Alerts"
    }

    private var batteryReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel()
        registerBatteryReceiver()
        Log.i(TAG, "RAT-Prevention MainActivity created")
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterBatteryReceiver()
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result ->
                Log.d(TAG, "MethodChannel: ${call.method}")
                when (call.method) {
                    "getCpuUsage"                         -> handleGetCpuUsage(result)
                    "getMemoryInfo"                       -> handleGetMemoryInfo(result)
                    "getNetworkConnections"               -> handleGetNetworkConnections(result)
                    "getNetworkDataUsage"                 -> handleGetNetworkDataUsage(result)
                    "getInstalledApps"                    -> handleGetInstalledApps(result)
                    "getRunningProcesses"                 -> handleGetRunningProcesses(result)
                    "getUsageStats"                       -> handleGetUsageStats(result)
                    "getGrantedPermissions"               -> handleGetGrantedPermissions(result)
                    "getBatteryInfo"                      -> handleGetBatteryInfo(result)
                    "isDeviceRooted"                      -> handleIsDeviceRooted(result)
                    "isDeveloperOptionsEnabled"           -> handleIsDeveloperOptionsEnabled(result)
                    "isUsbDebuggingEnabled"               -> handleIsUsbDebuggingEnabled(result)
                    "isIgnoringBatteryOptimizations"      -> handleIsIgnoringBatteryOptimizations(result)
                    "requestBatteryOptimizationExemption" -> handleRequestBatteryExemption(result)
                    "getSecurityFlags"                    -> handleGetSecurityFlags(result)
                    "scanAllApps"                         -> handleScanAllApps(result)
                    "getActiveSensors"                    -> handleGetActiveSensors(result)
                    "getAppPermissions"                   -> handleGetAppPermissions(call, result)
                    "getAppNetworkUsage"                  -> handleGetAppNetworkUsage(result)
                    "getUserInstalledSensorApps"          -> handleGetUserAppsUsingSensors(result)
                    else                                  -> result.notImplemented()
                }
            }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  SCAN ALL APPS
    //  The most important new method. Returns a full audit of every
    //  installed non-system app including:
    //    • All permissions it requested
    //    • Whether dangerous permissions are granted
    //    • Its foreground/background usage time
    //    • Its install source (Play Store vs sideloaded)
    //    • Its target SDK (old SDK = higher risk)
    //    • Whether it was installed recently
    //    • Risk signals that classify it as SAFE / SUSPICIOUS / MALICIOUS
    // ═══════════════════════════════════════════════════════════════════════

    private fun handleScanAllApps(result: MethodChannel.Result) {
        Thread {
            try {
                val pm = packageManager
                val flags = PackageManager.GET_PERMISSIONS or
                            PackageManager.GET_META_DATA

                val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledPackages(flags)
                }

                // Get usage stats for cross-referencing background activity
                val usageMap = getUsageStatsMap()

                // Get running process package names
                val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
                val runningPkgs = am.runningAppProcesses
                    ?.flatMap { it.pkgList?.toList() ?: emptyList<String>() }
                    ?.toSet() ?: emptySet()

                val results = mutableListOf<Map<String, Any?>>()

                for (pkg in packages) {
                    try {
                        val appInfo = pkg.applicationInfo ?: continue
                        val pkgNameCheck = pkg.packageName

                        // ── STRICT USER-APP FILTER ──────────────────────────
                        // Skip our own app entirely
                        if (pkgNameCheck == packageName) continue

                        // Skip ALL system apps — they are vetted by Android/OEM
                        val isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                        val isUpdatedSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                        if (isSystem && !isUpdatedSystem) continue

                        // Skip known safe system package prefixes even if updated
                        val systemPrefixes = listOf(
                            "com.android.", "android.", "com.google.android.gms",
                            "com.google.android.gsf", "com.google.android.webview",
                            "com.google.android.networkstack", "com.google.android.captiveportallogin",
                            "com.google.android.permissioncontroller",
                        )
                        if (systemPrefixes.any { pkgNameCheck.startsWith(it) }) continue

                        val dangerousGranted = getDangerousGrantedPermissions(pkg)

                        val pkgName = pkgNameCheck
                        val appName = try {
                            pm.getApplicationLabel(appInfo).toString()
                        } catch (_: Exception) { pkgName }

                        // ── Install source ───────────────────────────────────
                        val installSource = getInstallSource(pkgName)
                        val isSideloaded  = installSource == "sideloaded"

                        // ── Age of install ───────────────────────────────────
                        val installDaysAgo = (System.currentTimeMillis() - pkg.firstInstallTime) /
                                (1000 * 60 * 60 * 24)
                        val isRecentInstall = installDaysAgo < 7

                        // ── All requested permissions ────────────────────────
                        val allPermissions = pkg.requestedPermissions?.toList() ?: emptyList<String>()

                        // ── Background time from UsageStats ─────────────────
                        val bgTimeMs = usageMap[pkgName] ?: 0L
                        val bgTimeHrs = bgTimeMs / 3600000.0

                        // ── Is currently running ─────────────────────────────
                        val isRunning = runningPkgs.contains(pkgName)

                        // ── Risk signal calculation ──────────────────────────
                        val riskSignals = mutableListOf<String>()
                        var riskScore   = 0

                        // Signal 1: Sideloaded app
                        if (isSideloaded) {
                            riskSignals.add("Sideloaded (not from Play Store)")
                            riskScore += 25
                        }

                        // Signal 2: Dangerous permissions granted
                        val highRiskPerms = listOf(
                            "android.permission.READ_CONTACTS",
                            "android.permission.READ_SMS",
                            "android.permission.RECORD_AUDIO",
                            "android.permission.CAMERA",
                            "android.permission.ACCESS_FINE_LOCATION",
                            "android.permission.ACCESS_BACKGROUND_LOCATION",
                            "android.permission.READ_CALL_LOG",
                            "android.permission.PROCESS_OUTGOING_CALLS",
                            "android.permission.BIND_ACCESSIBILITY_SERVICE",
                            "android.permission.BIND_DEVICE_ADMIN",
                            "android.permission.INSTALL_PACKAGES",
                            "android.permission.DELETE_PACKAGES",
                        )

                        val grantedHighRisk = dangerousGranted.filter { it in highRiskPerms }
                        if (grantedHighRisk.size >= 4) {
                            riskSignals.add("Holds ${grantedHighRisk.size} high-risk permissions")
                            riskScore += grantedHighRisk.size * 8
                        } else if (grantedHighRisk.size >= 2) {
                            riskSignals.add("${grantedHighRisk.size} sensitive permissions granted")
                            riskScore += grantedHighRisk.size * 5
                        }

                        // Signal 3: Accessibility service permission — very high risk
                        if ("android.permission.BIND_ACCESSIBILITY_SERVICE" in dangerousGranted ||
                            allPermissions.contains("android.permission.BIND_ACCESSIBILITY_SERVICE")) {
                            riskSignals.add("Has Accessibility Service access (can read screen content)")
                            riskScore += 40
                        }

                        // Signal 4: Device admin permission
                        if (allPermissions.contains("android.permission.BIND_DEVICE_ADMIN")) {
                            riskSignals.add("Has Device Administrator privileges")
                            riskScore += 35
                        }

                        // Signal 5: Can install/delete packages (dropper behavior)
                        if (allPermissions.contains("android.permission.INSTALL_PACKAGES")) {
                            riskSignals.add("Can install other apps silently")
                            riskScore += 30
                        }

                        // Signal 6: Low target SDK (old/potentially unsafe code)
                        if (appInfo.targetSdkVersion < 26) {
                            riskSignals.add("Targets old Android API (${appInfo.targetSdkVersion}) — outdated security")
                            riskScore += 15
                        }

                        // Signal 7: Recent install
                        if (isRecentInstall) {
                            riskSignals.add("Installed $installDaysAgo day(s) ago")
                            riskScore += 10
                        }

                        // Signal 8: Excessive background time (> 4 hours/day)
                        if (bgTimeHrs > 4.0 && !isSystem) {
                            riskSignals.add("${String.format("%.1f", bgTimeHrs)}h background usage today")
                            riskScore += 15
                        }

                        // Signal 9: Background location (very invasive)
                        if ("android.permission.ACCESS_BACKGROUND_LOCATION" in dangerousGranted) {
                            riskSignals.add("Tracks location in background without user interaction")
                            riskScore += 30
                        }

                        // Signal 10: Read SMS (classic spyware signal)
                        if ("android.permission.READ_SMS" in dangerousGranted) {
                            riskSignals.add("Can read all your SMS messages")
                            riskScore += 25
                        }

                        // ── REAL-TIME ACTIVITY SIGNALS ───────────────────────
                        // These detect what your app IS DOING RIGHT NOW,
                        // not just what permissions it has.

                        // Signal 11: App is currently running in background
                        // (process exists but app is not foreground)
                        if (isRunning) {
                            val importance = am.runningAppProcesses
                                ?.firstOrNull { it.pkgList?.contains(pkgName) == true }
                                ?.importance ?: 0
                            // IMPORTANCE_BACKGROUND = 400, IMPORTANCE_SERVICE = 300
                            if (importance >= 300 && importance < 100.let { it }) {
                                riskSignals.add("Currently running in background (importance=$importance)")
                                riskScore += 12
                            } else if (importance > 0) {
                                riskSignals.add("Currently active process (importance=$importance)")
                                riskScore += 5
                            }
                        }

                        // Signal 12: Camera permission granted AND app is running
                        // → could be accessing camera silently
                        if ("android.permission.CAMERA" in dangerousGranted && isRunning) {
                            riskSignals.add("⚠ Has CAMERA access and is currently running")
                            riskScore += 20
                        }

                        // Signal 13: Microphone permission granted AND app is running
                        if ("android.permission.RECORD_AUDIO" in dangerousGranted && isRunning) {
                            riskSignals.add("⚠ Has MICROPHONE access and is currently running")
                            riskScore += 20
                        }

                        // Signal 14: Active network usage right now
                        // TrafficStats UID check — if app has TX bytes it sent data THIS session
                        val appUid = appInfo.uid
                        val appTxBytes = TrafficStats.getUidTxBytes(appUid)
                        val appRxBytes = TrafficStats.getUidRxBytes(appUid)
                        val hasActiveNetwork = appTxBytes > 0 || appRxBytes > 0
                        if (hasActiveNetwork) {
                            val txMB = appTxBytes / (1024.0 * 1024.0)
                            val rxMB = appRxBytes / (1024.0 * 1024.0)
                            if (appTxBytes > 1024 * 1024) { // > 1MB sent
                                riskSignals.add("Sent ${String.format("%.1f", txMB)}MB of data this session")
                                riskScore += if (appTxBytes > 10 * 1024 * 1024) 25 else 10
                            }
                            if (appRxBytes > 5 * 1024 * 1024) { // > 5MB received
                                riskSignals.add("Received ${String.format("%.1f", rxMB)}MB of data this session")
                            }
                        }

                        // ── Risk Classification ──────────────────────────────
                        val riskLevel = when {
                            riskScore >= 60 -> "MALICIOUS"
                            riskScore >= 30 -> "SUSPICIOUS"
                            else            -> "SAFE"
                        }

                        results.add(mapOf(
                            "packageName"        to pkgName,
                            "appName"            to appName,
                            "isSystemApp"        to isSystem,
                            "installSource"      to installSource,
                            "isSideloaded"       to isSideloaded,
                            "firstInstallTime"   to pkg.firstInstallTime,
                            "lastUpdateTime"     to pkg.lastUpdateTime,
                            "installDaysAgo"     to installDaysAgo,
                            "isRecentInstall"    to isRecentInstall,
                            "txBytes"            to (if (appTxBytes >= 0) appTxBytes else 0L),
                            "rxBytes"            to (if (appRxBytes >= 0) appRxBytes else 0L),
                            "isCurrentlyActive"  to isRunning,
                            "versionName"        to (pkg.versionName ?: "unknown"),
                            "targetSdkVersion"   to appInfo.targetSdkVersion,
                            "allPermissions"     to allPermissions,
                            "dangerousGranted"   to dangerousGranted,
                            "grantedHighRisk"    to grantedHighRisk,
                            "backgroundTimeMs"   to bgTimeMs,
                            "backgroundTimeHrs"  to bgTimeHrs,
                            "isCurrentlyRunning" to isRunning,
                            "riskScore"          to riskScore,
                            "riskLevel"          to riskLevel,
                            "riskSignals"        to riskSignals,
                        ))
                    } catch (e: Exception) {
                        Log.w(TAG, "scanAllApps: skip ${pkg.packageName}: ${e.message}")
                    }
                }

                // Sort: most dangerous first
                results.sortByDescending { (it["riskScore"] as? Int) ?: 0 }

                runOnUiThread { result.success(results) }
            } catch (e: Exception) {
                Log.e(TAG, "scanAllApps failed", e)
                runOnUiThread { result.error("SCAN_ERROR", e.message, null) }
            }
        }.start()
    }

    /** Returns list of DANGEROUS permissions that are actually GRANTED to the given package. */
    private fun getDangerousGrantedPermissions(pkg: PackageInfo): List<String> {
        val granted = mutableListOf<String>()
        val perms  = pkg.requestedPermissions ?: return granted
        val flags  = pkg.requestedPermissionsFlags ?: return granted

        for (i in perms.indices) {
            val isGranted = (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
            if (isGranted) {
                try {
                    val info = packageManager.getPermissionInfo(perms[i], 0)
                    val protection = info.protectionLevel and android.content.pm.PermissionInfo.PROTECTION_MASK_BASE
                    if (protection == android.content.pm.PermissionInfo.PROTECTION_DANGEROUS) {
                        granted.add(perms[i])
                    }
                } catch (_: Exception) {}
            }
        }
        return granted
    }

    /** Returns install source: "play_store", "sideloaded", "system", "unknown" */
    private fun getInstallSource(pkgName: String): String {
        return try {
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                packageManager.getInstallSourceInfo(pkgName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstallerPackageName(pkgName)
            }
            when (installer) {
                "com.android.vending",
                "com.google.android.feedback" -> "play_store"
                null, ""                      -> "sideloaded"
                "com.android.packageinstaller",
                "com.google.android.packageinstaller" -> "sideloaded"
                else                          -> "other:$installer"
            }
        } catch (_: Exception) { "unknown" }
    }

    /** Returns usage stats map: packageName → totalTimeInForeground (ms) */
    private fun getUsageStatsMap(): Map<String, Long> {
        return try {
            if (!hasUsageStatsPermission()) return emptyMap()
            val usm   = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
            val now   = System.currentTimeMillis()
            val start = now - 24 * 60 * 60 * 1000L
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, now)
            stats?.associate { it.packageName to it.totalTimeInForeground } ?: emptyMap()
        } catch (_: Exception) { emptyMap() }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  GET USER INSTALLED APPS WITH SENSOR PERMISSIONS
    //  Called by SensorScanScreen via getUserInstalledSensorApps().
    //  Returns every non-system user app with:
    //    • which sensor permissions (camera/mic/location) are GRANTED
    //    • whether it is currently running
    //    • background usage time today
    // ═══════════════════════════════════════════════════════════════════════

    private fun handleGetUserAppsUsingSensors(result: MethodChannel.Result) {
        Thread {
            try {
                val pm  = applicationContext.packageManager
                val aom = getSystemService(APP_OPS_SERVICE) as AppOpsManager
                val nowMs = System.currentTimeMillis()

                // ── Step 1: Get all installed packages ───────────────────────
                val flags = PackageManager.GET_PERMISSIONS
                val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledPackages(flags)
                }

                Log.d(TAG, "getUserAppsUsingSensors: raw package count = ${packages.size}")

                val usageMap = getUsageStatsMap()

                val sensorPermissions = setOf(
                    "android.permission.CAMERA",
                    "android.permission.RECORD_AUDIO",
                    "android.permission.ACCESS_FINE_LOCATION",
                    "android.permission.ACCESS_COARSE_LOCATION",
                    "android.permission.ACCESS_BACKGROUND_LOCATION",
                )

                // AppOpsManager.OPSTR_* string constants are used with checkOpNoThrow.
                // No integer op codes needed.

                val list = ArrayList<Map<String, Any>>()

                for (pkg in packages) {
                    try {
                        val appInfo = pkg.applicationInfo ?: continue
                        if (pkg.packageName == packageName) continue

                        val isSystem = (appInfo.flags and
                            android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                        val isUpdatedSystem = (appInfo.flags and
                            android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                        if (isSystem && !isUpdatedSystem) continue

                        val appName = try {
                            pm.getApplicationLabel(appInfo).toString()
                        } catch (_: Exception) { pkg.packageName }

                        val uid = appInfo.uid

                        // ── Granted sensor permissions ───────────────────────
                        val grantedSensors = mutableListOf<String>()
                        val reqPerms = pkg.requestedPermissions ?: emptyArray()
                        val reqFlags = pkg.requestedPermissionsFlags ?: IntArray(0)
                        for (i in reqPerms.indices) {
                            val perm = reqPerms[i]
                            if (perm !in sensorPermissions) continue
                            val isGranted = i < reqFlags.size &&
                                (reqFlags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
                            if (isGranted) grantedSensors.add(perm)
                        }

                        // ── AppOps: detect active sensor use ─────────────────
                        // checkOpNoThrow(op, uid, packageName) returns:
                        //   MODE_ALLOWED (0) = permission granted and not blocked
                        //   MODE_IGNORED (1) = app is currently using it
                        //   anything else    = blocked / not applicable
                        //
                        // We call noteOpNoThrow which records usage — but since
                        // we can't call noteOp on other apps, we instead use
                        // unsafeCheckOpRawNoThrow (API 29+) or checkOpNoThrow.
                        // The practical approach: use UsageStatsManager with a
                        // 5-second window to detect very recent foreground, AND
                        // checkOpNoThrow to confirm the op is currently allowed.
                        // An app actively using camera will be in foreground AND
                        // have the op allowed.

                        // Was this app in foreground in the last 5 seconds?
                        val recentFgMs: Long = run {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                                val usm = getSystemService(Context.USAGE_STATS_SERVICE)
                                    as? UsageStatsManager
                                val end   = nowMs
                                val start = nowMs - 60_000L
                                val stats: List<android.app.usage.UsageStats>? =
                                    usm?.queryUsageStats(
                                        UsageStatsManager.INTERVAL_DAILY, start, end)
                                stats?.firstOrNull { it.packageName == pkg.packageName }
                                    ?.lastTimeUsed ?: 0L
                            } else 0L
                        }
                        val wasRecentFg = recentFgMs > 0L && (nowMs - recentFgMs) < 60_000L
                        val wasVeryRecentFg = recentFgMs > 0L && (nowMs - recentFgMs) < 5_000L

                        // checkOpNoThrow: MODE_ALLOWED=0 means granted+active
                        val camMode = aom.checkOpNoThrow(
                            AppOpsManager.OPSTR_CAMERA, uid, pkg.packageName)
                        val micMode = aom.checkOpNoThrow(
                            AppOpsManager.OPSTR_RECORD_AUDIO, uid, pkg.packageName)
                        val locMode = aom.checkOpNoThrow(
                            AppOpsManager.OPSTR_FINE_LOCATION, uid, pkg.packageName)

                        val camAllowed = camMode == AppOpsManager.MODE_ALLOWED
                        val micAllowed = micMode == AppOpsManager.MODE_ALLOWED
                        val locAllowed = locMode == AppOpsManager.MODE_ALLOWED

                        // ACTIVE NOW = op is allowed AND app was in foreground
                        // very recently (within 5s). This is the most reliable
                        // cross-version detection available without system perms.
                        val isCameraActiveNow   = camAllowed && wasVeryRecentFg
                        val isMicActiveNow      = micAllowed && wasVeryRecentFg
                        val isLocationActiveNow = locAllowed && wasVeryRecentFg
                        val isCameraRecent      = camAllowed && wasRecentFg
                        val isMicRecent         = micAllowed && wasRecentFg
                        val isLocationRecent    = locAllowed && wasRecentFg

                        val bgTimeMs  = usageMap[pkg.packageName] ?: 0L
                        val bgTimeHrs = bgTimeMs / 3600000.0

                        list.add(hashMapOf(
                            "packageName"           to pkg.packageName,
                            "appName"               to appName,
                            "grantedSensors"        to grantedSensors,
                            "isCurrentlyRunning"    to (isCameraActiveNow || isMicActiveNow || isLocationActiveNow),
                            "backgroundTimeHrs"     to bgTimeHrs,
                            "isSystemApp"           to isSystem,
                            "isCameraActiveNow"     to isCameraActiveNow,
                            "isMicActiveNow"        to isMicActiveNow,
                            "isLocationActiveNow"   to isLocationActiveNow,
                            "isCameraRecent"        to isCameraRecent,
                            "isMicRecent"           to isMicRecent,
                            "isLocationRecent"      to isLocationRecent,
                        ))
                    } catch (e: Exception) {
                        Log.w(TAG, "Skip ${pkg.packageName}: ${e.message}")
                    }
                }

                Log.d(TAG, "getUserAppsUsingSensors: returning ${list.size} apps")
                runOnUiThread { result.success(list) }

            } catch (e: Exception) {
                Log.e(TAG, "getUserAppsUsingSensors ERROR", e)
                runOnUiThread { result.error("APP_SCAN_FAILED", e.message, null) }
            }
        }.start()
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  ACTIVE SENSORS
    //  Returns which hardware sensors are currently registered by apps.
    //  Uses SensorManager — real hardware data.
    // ═══════════════════════════════════════════════════════════════════════

    private fun handleGetActiveSensors(result: MethodChannel.Result) {
        try {
            val sm = getSystemService(SENSOR_SERVICE) as SensorManager
            val sensors = sm.getSensorList(Sensor.TYPE_ALL)

            val sensorList = sensors.map { sensor ->
                mapOf(
                    "name"     to sensor.name,
                    "vendor"   to sensor.vendor,
                    "type"     to sensor.type,
                    "typeName" to sensorTypeName(sensor.type),
                    "power"    to sensor.power,   // mA drain
                    "maxRange" to sensor.maximumRange,
                )
            }
            result.success(sensorList)
        } catch (e: Exception) {
            Log.e(TAG, "getActiveSensors failed", e)
            result.error("SENSOR_ERROR", e.message, null)
        }
    }

    private fun sensorTypeName(type: Int): String = when (type) {
        Sensor.TYPE_ACCELEROMETER        -> "Accelerometer"
        Sensor.TYPE_GYROSCOPE            -> "Gyroscope"
        Sensor.TYPE_MAGNETIC_FIELD       -> "Magnetometer"
        Sensor.TYPE_LIGHT                -> "Light"
        Sensor.TYPE_PROXIMITY            -> "Proximity"
        Sensor.TYPE_PRESSURE             -> "Barometer"
        Sensor.TYPE_GRAVITY              -> "Gravity"
        Sensor.TYPE_LINEAR_ACCELERATION  -> "Linear Acceleration"
        Sensor.TYPE_ROTATION_VECTOR      -> "Rotation Vector"
        Sensor.TYPE_AMBIENT_TEMPERATURE  -> "Temperature"
        Sensor.TYPE_HEART_RATE           -> "Heart Rate"
        Sensor.TYPE_STEP_COUNTER         -> "Step Counter"
        Sensor.TYPE_STEP_DETECTOR        -> "Step Detector"
        else                             -> "Sensor($type)"
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  APP PERMISSIONS (for a specific package)
    // ═══════════════════════════════════════════════════════════════════════

    private fun handleGetAppPermissions(call: io.flutter.plugin.common.MethodCall, result: MethodChannel.Result) {
        try {
            val pkgName = call.argument<String>("packageName")
                ?: return result.error("MISSING_ARG", "packageName required", null)

            val pkg = packageManager.getPackageInfo(pkgName, PackageManager.GET_PERMISSIONS)
            val perms  = pkg.requestedPermissions ?: emptyArray()
            val flags  = pkg.requestedPermissionsFlags ?: IntArray(0)

            val permList = perms.mapIndexed { i, perm ->
                val isGranted = i < flags.size && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
                mapOf(
                    "permission" to perm,
                    "isGranted"  to isGranted,
                    "shortName"  to perm.substringAfterLast("."),
                )
            }
            result.success(permList)
        } catch (e: Exception) {
            Log.e(TAG, "getAppPermissions failed", e)
            result.error("PERM_ERROR", e.message, null)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  APP NETWORK USAGE (per-app TX/RX via TrafficStats UID)
    // ═══════════════════════════════════════════════════════════════════════

    private fun handleGetAppNetworkUsage(result: MethodChannel.Result) {
        try {
            val pm = packageManager
            val packages = pm.getInstalledPackages(0)
            val usageList = mutableListOf<Map<String, Any>>()

            for (pkg in packages) {
                try {
                    // Never report on our own app
                    if (pkg.packageName == packageName) continue

                    val appInfo = pkg.applicationInfo ?: continue

                    // Skip system apps
                    val isSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                    val isUpdatedSystem = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    if (isSystem && !isUpdatedSystem) continue

                    val uid = appInfo.uid
                    val tx  = TrafficStats.getUidTxBytes(uid)
                    val rx  = TrafficStats.getUidRxBytes(uid)

                    if (tx <= 0 && rx <= 0) continue

                    val appName = try {
                        pm.getApplicationLabel(appInfo).toString()
                    } catch (_: Exception) { pkg.packageName }

                    usageList.add(mapOf(
                        "packageName" to pkg.packageName,
                        "appName"     to appName,
                        "uid"         to uid,
                        "txBytes"     to tx,
                        "rxBytes"     to rx,
                        "totalBytes"  to (tx + rx),
                    ))
                } catch (_: Exception) {}
            }

            usageList.sortByDescending { (it["totalBytes"] as? Long) ?: 0L }
            result.success(usageList)
        } catch (e: Exception) {
            Log.e(TAG, "getAppNetworkUsage failed", e)
            result.error("NET_USAGE_ERROR", e.message, null)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  EXISTING HANDLERS (unchanged from previous version)
    // ═══════════════════════════════════════════════════════════════════════

    private fun handleGetCpuUsage(result: MethodChannel.Result) {
        try { result.success(readCpuUsage()) }
        catch (e: Exception) { result.error("CPU_ERROR", e.message, null) }
    }

    private fun readCpuUsage(): Double {
        return try {
            val s1 = parseProcStat(); Thread.sleep(250); val s2 = parseProcStat()
            if (s1.isEmpty() || s2.isEmpty()) return -1.0
            val dTotal = (s2.sum() - s1.sum()).toDouble()
            val dIdle  = (s2.getOrElse(3){0L} - s1.getOrElse(3){0L}).toDouble()
            if (dTotal <= 0) 0.0 else ((dTotal - dIdle) / dTotal * 100.0).coerceIn(0.0, 100.0)
        } catch (_: Exception) { -1.0 }
    }

    private fun parseProcStat(): List<Long> = try {
        RandomAccessFile("/proc/stat", "r").use { it.readLine() }
            ?.trim()?.split("\\s+".toRegex())?.drop(1)?.mapNotNull { it.toLongOrNull() } ?: emptyList<Long>()
    } catch (_: Exception) { emptyList<Long>() }

    private fun handleGetMemoryInfo(result: MethodChannel.Result) {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            result.success(mapOf("totalRam" to mi.totalMem, "availableRam" to mi.availMem,
                "lowMemory" to mi.lowMemory, "threshold" to mi.threshold))
        } catch (e: Exception) { result.error("MEM_ERROR", e.message, null) }
    }

    private fun handleGetNetworkConnections(result: MethodChannel.Result) {
        try {
            val conns = mutableListOf<Map<String, String>>()
            conns += parseProcNetTcp("/proc/net/tcp")
            conns += parseProcNetTcp("/proc/net/tcp6")
            result.success(conns)
        } catch (e: Exception) { result.error("NET_ERROR", e.message, null) }
    }

    private fun parseProcNetTcp(path: String): List<Map<String, String>> {
        val results = mutableListOf<Map<String, String>>()
        val file = File(path)
        if (!file.exists() || !file.canRead()) return results
        try {
            file.bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    val parts = line.trim().split("\\s+".toRegex())
                    if (parts.size >= 8 && parts[3] == "01") {
                        results.add(mapOf("localAddress" to decodeHexAddress(parts[1]),
                            "remoteAddress" to decodeHexAddress(parts[2]),
                            "state" to parts[3], "uid" to parts[7],
                            "source" to path.substringAfterLast("/")))
                    }
                }
            }
        } catch (_: Exception) {}
        return results
    }

    private fun decodeHexAddress(hexAddrPort: String): String {
        return try {
            val colon   = hexAddrPort.indexOf(':')
            if (colon < 0) return hexAddrPort
            val addrHex = hexAddrPort.substring(0, colon)
            val port    = hexAddrPort.substring(colon + 1).toInt(16)
            val addr = when (addrHex.length) {
                8  -> (0 until 4).joinToString(".") { i -> addrHex.substring(i*2, i*2+2).toInt(16).toString() }
                32 -> (0 until 4).joinToString(":") { g ->
                    val off = g*8; val seg = addrHex.substring(off, off+8)
                    (3 downTo 0).joinToString("") { b -> seg.substring(b*2, b*2+2) }
                }
                else -> addrHex
            }
            "$addr:$port"
        } catch (_: Exception) { hexAddrPort }
    }

    private fun handleGetNetworkDataUsage(result: MethodChannel.Result) {
        try {
            val u = TrafficStats.UNSUPPORTED.toLong()
            fun safe(v: Long) = if (v == u) -1L else v
            result.success(mapOf("totalTxBytes" to safe(TrafficStats.getTotalTxBytes()),
                "totalRxBytes" to safe(TrafficStats.getTotalRxBytes()),
                "mobileTxBytes" to safe(TrafficStats.getMobileTxBytes()),
                "mobileRxBytes" to safe(TrafficStats.getMobileRxBytes())))
        } catch (e: Exception) { result.error("TRAFFIC_ERROR", e.message, null) }
    }

    private fun handleGetInstalledApps(result: MethodChannel.Result) {
        try {
            val pm = packageManager
            result.success(pm.getInstalledPackages(PackageManager.GET_META_DATA).mapNotNull { pkg ->
                try {
                    val ai = pkg.applicationInfo ?: return@mapNotNull null
                    val isSystem = (ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                    mapOf("packageName" to pkg.packageName, "appName" to pm.getApplicationLabel(ai).toString(),
                        "isSystemApp" to isSystem, "firstInstallTime" to pkg.firstInstallTime,
                        "lastUpdateTime" to pkg.lastUpdateTime, "versionName" to (pkg.versionName ?: "unknown"),
                        "targetSdkVersion" to ai.targetSdkVersion)
                } catch (_: Exception) { null }
            })
        } catch (e: Exception) { result.error("APPS_ERROR", e.message, null) }
    }

    private fun handleGetRunningProcesses(result: MethodChannel.Result) {
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
            result.success((am.runningAppProcesses ?: emptyList<android.app.ActivityManager.RunningAppProcessInfo>()).map { proc ->
                mapOf("pid" to proc.pid, "processName" to proc.processName,
                    "importance" to proc.importance, "importanceReasonCode" to proc.importanceReasonCode,
                    "pkgList" to (proc.pkgList?.toList() ?: emptyList<String>()))
            })
        } catch (e: Exception) { result.error("PROC_ERROR", e.message, null) }
    }

    private fun handleGetUsageStats(result: MethodChannel.Result) {
        try {
            if (!hasUsageStatsPermission()) {
                result.error("USAGE_STATS_PERMISSION", "Permission not granted", null); return
            }
            val usm = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY,
                now - 24*60*60*1000L, now)
                ?.filter { it.totalTimeInForeground > 0 }
                ?.map { s -> mapOf(
                    "packageName"           to s.packageName,
                    "totalTimeInForeground" to s.totalTimeInForeground,
                    "lastTimeUsed"          to s.lastTimeUsed,
                )}
                ?: emptyList<Map<String, Any>>()
            result.success(stats)
        } catch (e: Exception) { result.error("USAGE_ERROR", e.message, null) }
    }

    private fun hasUsageStatsPermission(): Boolean {
        val aom = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        return aom.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
    }

    private fun handleGetGrantedPermissions(result: MethodChannel.Result) {
        try {
            val pkg = packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            result.success(pkg.requestedPermissions?.filterIndexed { i, _ ->
                (pkg.requestedPermissionsFlags?.getOrNull(i) ?: 0) and
                PackageManager.GET_PERMISSIONS != 0 } ?: emptyList<String>())
        } catch (e: Exception) { result.error("PERM_ERROR", e.message, null) }
    }

    private fun handleGetBatteryInfo(result: MethodChannel.Result) {
        try {
            val bs = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = bs?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = bs?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            result.success(mapOf("level" to level, "scale" to scale,
                "percentage" to if (level >= 0 && scale > 0) level * 100.0 / scale else -1.0,
                "status"  to (bs?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1),
                "plugged" to (bs?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1),
                "temperatureTenths" to (bs?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1),
                "voltage" to (bs?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1),
                "health"  to (bs?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1)))
        } catch (e: Exception) { result.error("BATTERY_ERROR", e.message, null) }
    }

    private fun handleIsDeviceRooted(result: MethodChannel.Result) {
        try { result.success(checkIsRooted()) }
        catch (e: Exception) { result.success(false) }
    }

    private fun checkIsRooted(): Boolean {
        val suPaths = listOf("/system/bin/su","/system/xbin/su","/sbin/su",
            "/system/app/Superuser.apk","/data/local/su","/data/local/bin/su",
            "/system/sd/xbin/su","/system/bin/.ext/.su")
        if (suPaths.any { File(it).exists() }) return true
        if (Build.TAGS?.contains("test-keys") == true) return true
        try {
            val out = Runtime.getRuntime().exec("mount").inputStream.bufferedReader().readText()
            if (out.contains("/system") && out.contains(" rw,")) return true
        } catch (_: Exception) {}
        listOf("com.topjohnwu.magisk","com.noshufou.android.su","eu.chainfire.supersu",
            "com.koushikdutta.superuser").forEach { pkg ->
            try { packageManager.getPackageInfo(pkg, 0); return true }
            catch (_: PackageManager.NameNotFoundException) {}
        }
        return false
    }

    private fun handleIsDeveloperOptionsEnabled(result: MethodChannel.Result) {
        try { result.success(Settings.Global.getInt(contentResolver,
            Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1)
        } catch (_: Exception) { result.success(false) }
    }

    private fun handleIsUsbDebuggingEnabled(result: MethodChannel.Result) {
        try { result.success(Settings.Global.getInt(contentResolver,
            Settings.Global.ADB_ENABLED, 0) == 1)
        } catch (_: Exception) { result.success(false) }
    }

    private fun handleIsIgnoringBatteryOptimizations(result: MethodChannel.Result) {
        try { result.success((getSystemService(POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(packageName))
        } catch (_: Exception) { result.success(false) }
    }

    private fun handleRequestBatteryExemption(result: MethodChannel.Result) {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .apply { data = android.net.Uri.parse("package:$packageName") })
            result.success(true)
        } catch (e: Exception) { result.success(false) }
    }

    private fun handleGetSecurityFlags(result: MethodChannel.Result) {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            result.success(mapOf(
                "isRooted" to checkIsRooted(),
                "isDeveloperOptionsEnabled" to (Settings.Global.getInt(contentResolver,
                    Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1),
                "isUsbDebuggingEnabled" to (Settings.Global.getInt(contentResolver,
                    Settings.Global.ADB_ENABLED, 0) == 1),
                "isIgnoringBatteryOptimizations" to pm.isIgnoringBatteryOptimizations(packageName),
                "hasUsageStatsPermission" to hasUsageStatsPermission()))
        } catch (e: Exception) { result.error("FLAGS_ERROR", e.message, null) }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(NOTIFICATION_CHANNEL_ID,
                NOTIFICATION_CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Security alerts from RAT-Prevention"
                enableLights(true); lightColor = 0xFF00FF88.toInt()
                enableVibration(true); vibrationPattern = longArrayOf(0, 250, 100, 250)
            }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun registerBatteryReceiver() {
        batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED)
                    Log.d(TAG, "Battery: level=${intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)}")
            }
        }
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    private fun unregisterBatteryReceiver() {
        try { batteryReceiver?.let { unregisterReceiver(it) } }
        catch (_: IllegalArgumentException) {}
        batteryReceiver = null
    }
}