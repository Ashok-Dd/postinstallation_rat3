import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:postinstallation_rat3/core/themes/app_theme.dart';
import 'package:postinstallation_rat3/data/services/platform_channel_service.dart';
import 'package:postinstallation_rat3/widgets/common_widgets.dart';

/// SensorScanScreen
///
/// Uses AppOpsManager (Android OS level) to detect which apps are
/// ACTIVELY using camera/mic/location RIGHT NOW.
///
/// Detection tiers (from Kotlin AppOpsManager):
///   🔴 ACTIVE NOW    = used in the last 5 seconds
///   🟠 RECENT        = used in the last 60 seconds
///   🟡 HAS PERMISSION = permission granted but not recently used
class SensorScanScreen extends StatefulWidget {
  const SensorScanScreen({super.key});

  @override
  State<SensorScanScreen> createState() => _SensorScanScreenState();
}

class _SensorScanScreenState extends State<SensorScanScreen> {
  final _platform = PlatformChannelService();

  bool _loading = true;
  String _status = 'Initializing…';
  double _progress = 0.0;
  String? _error;

  List<_SensorApp> _cameraApps   = [];
  List<_SensorApp> _micApps      = [];
  List<_SensorApp> _locationApps = [];

  static const _selfPkg = 'com.example.rat3';
  static const List<String> _skipPrefixes = [
    'com.android.', 'android.', 'com.google.android.gms',
    'com.google.android.gsf', 'com.google.android.webview',
    'com.google.android.networkstack',
    'com.google.android.permissioncontroller',
    'com.google.android.cellbroadcastreceiver',
  ];

  bool _skipPkg(String p) =>
      p == _selfPkg || _skipPrefixes.any((s) => p.startsWith(s));

  @override
  void initState() {
    super.initState();
    _scan();
  }

  Future<void> _scan() async {
    setState(() { _loading = true; _error = null; _progress = 0; });
    try {
      _set(0.15, 'Querying AppOps for active sensor usage…');
      final rawApps = await _platform.getUserInstalledSensorApps();

      debugPrint('SENSOR SCAN: ${rawApps.length} apps returned from Kotlin');

      _set(0.8, 'Building sensor access map…');

      final cam = <_SensorApp>[];
      final mic = <_SensorApp>[];
      final loc = <_SensorApp>[];

      for (final raw in rawApps) {
        final pkg  = raw['packageName'] as String? ?? '';
        final name = raw['appName']     as String? ?? pkg;
        if (_skipPkg(pkg)) continue;

        final granted = List<String>.from(raw['grantedSensors'] as List? ?? []);

        final camNow    = raw['isCameraActiveNow']   as bool? ?? false;
        final micNow    = raw['isMicActiveNow']      as bool? ?? false;
        final locNow    = raw['isLocationActiveNow'] as bool? ?? false;
        final camRecent = raw['isCameraRecent']      as bool? ?? false;
        final micRecent = raw['isMicRecent']         as bool? ?? false;
        final locRecent = raw['isLocationRecent']    as bool? ?? false;
        final bgHrs     = (raw['backgroundTimeHrs']  as num?)?.toDouble() ?? 0.0;

        if (granted.contains('android.permission.CAMERA')) {
          cam.add(_SensorApp(pkg: pkg, name: name, bgHrs: bgHrs,
              activeNow: camNow, recentlyActive: camRecent));
        }
        if (granted.contains('android.permission.RECORD_AUDIO')) {
          mic.add(_SensorApp(pkg: pkg, name: name, bgHrs: bgHrs,
              activeNow: micNow, recentlyActive: micRecent));
        }
        if (granted.contains('android.permission.ACCESS_FINE_LOCATION') ||
            granted.contains('android.permission.ACCESS_COARSE_LOCATION') ||
            granted.contains('android.permission.ACCESS_BACKGROUND_LOCATION')) {
          loc.add(_SensorApp(pkg: pkg, name: name, bgHrs: bgHrs,
              activeNow: locNow, recentlyActive: locRecent));
        }
      }

      // Sort: active-now first, recent second, rest last
      int rank(_SensorApp a) => a.activeNow ? 0 : a.recentlyActive ? 1 : 2;
      cam.sort((a, b) => rank(a).compareTo(rank(b)));
      mic.sort((a, b) => rank(a).compareTo(rank(b)));
      loc.sort((a, b) => rank(a).compareTo(rank(b)));

      _set(1.0, 'Done');
      setState(() {
        _cameraApps   = cam;
        _micApps      = mic;
        _locationApps = loc;
        _loading      = false;
      });
    } catch (e) {
      setState(() { _error = e.toString(); _loading = false; });
    }
  }

  void _set(double p, String msg) {
    if (mounted) setState(() { _progress = p; _status = msg; });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.backgroundPrimary,
      appBar: AppBar(
        backgroundColor: AppTheme.backgroundPrimary,
        leading: IconButton(
          icon: const Icon(Icons.arrow_back_ios,
              color: AppTheme.neonGreen, size: 18),
          onPressed: () => Navigator.pop(context),
        ),
        title: Container(
          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
          decoration: BoxDecoration(
            color: AppTheme.neonCyan.withOpacity(0.12),
            borderRadius: BorderRadius.circular(4),
            border: Border.all(color: AppTheme.neonCyan.withOpacity(0.4)),
          ),
          child: Text('SENSOR SCAN', style: AppTheme.labelSmall.copyWith(
              color: AppTheme.neonCyan, letterSpacing: 2)),
        ),
        actions: [
          if (!_loading)
            IconButton(
              icon: const Icon(Icons.refresh, color: AppTheme.neonGreen),
              tooltip: 'Re-scan',
              onPressed: _scan,
            ),
        ],
      ),
      body: _loading ? _buildLoading()
          : _error != null ? _buildError()
          : _buildResults(),
    );
  }

  Widget _buildLoading() => Padding(
    padding: const EdgeInsets.all(32),
    child: Column(mainAxisAlignment: MainAxisAlignment.center, children: [
      Container(
        width: 80, height: 80,
        decoration: BoxDecoration(
          shape: BoxShape.circle,
          color: AppTheme.neonCyan.withOpacity(0.1),
          border: Border.all(color: AppTheme.neonCyan.withOpacity(0.4)),
        ),
        child: const Icon(Icons.sensors, color: AppTheme.neonCyan, size: 40),
      ),
      const SizedBox(height: 32),
      ClipRRect(
        borderRadius: BorderRadius.circular(4),
        child: LinearProgressIndicator(
          value: _progress, minHeight: 6,
          backgroundColor: AppTheme.borderColor,
          valueColor: const AlwaysStoppedAnimation(AppTheme.neonCyan),
        ),
      ),
      const SizedBox(height: 10),
      Row(mainAxisAlignment: MainAxisAlignment.spaceBetween, children: [
        Text('Scanning…', style: AppTheme.bodyMedium),
        Text('${(_progress * 100).toInt()}%',
            style: AppTheme.bodyLarge.copyWith(color: AppTheme.neonCyan)),
      ]),
      const SizedBox(height: 16),
      AnimatedSwitcher(
        duration: const Duration(milliseconds: 250),
        child: Text(_status, key: ValueKey(_status),
            style: AppTheme.bodyMedium.copyWith(color: AppTheme.neonCyan),
            textAlign: TextAlign.center),
      ),
    ]),
  );

  Widget _buildError() => Center(child: Column(
    mainAxisAlignment: MainAxisAlignment.center,
    children: [
      const Icon(Icons.error_outline, color: AppTheme.alertRed, size: 48),
      const SizedBox(height: 12),
      Text(_error ?? '', style: AppTheme.bodyMedium, textAlign: TextAlign.center),
      const SizedBox(height: 20),
      ElevatedButton(
        onPressed: _scan,
        style: ElevatedButton.styleFrom(backgroundColor: AppTheme.neonGreen),
        child: Text('RETRY', style: AppTheme.labelSmall
            .copyWith(color: AppTheme.backgroundPrimary)),
      ),
    ],
  ));

  Widget _buildResults() {
    final activeNowTotal = [_cameraApps, _micApps, _locationApps]
        .expand((l) => l).where((a) => a.activeNow).length;
    final recentTotal = [_cameraApps, _micApps, _locationApps]
        .expand((l) => l).where((a) => !a.activeNow && a.recentlyActive).length;

    final Color bannerColor;
    final String bannerTitle;
    final IconData bannerIcon;
    if (activeNowTotal > 0) {
      bannerColor = AppTheme.alertRed;
      bannerTitle = '⚠ $activeNowTotal APP(S) USING SENSORS RIGHT NOW';
      bannerIcon  = Icons.warning_amber_rounded;
    } else if (recentTotal > 0) {
      bannerColor = AppTheme.alertOrange;
      bannerTitle = '$recentTotal APP(S) USED SENSORS IN LAST 60 SECONDS';
      bannerIcon  = Icons.history_toggle_off_rounded;
    } else {
      bannerColor = AppTheme.neonGreen;
      bannerTitle = 'NO ACTIVE SENSOR USAGE DETECTED';
      bannerIcon  = Icons.check_circle_outline;
    }

    return SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 100),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [

        // Banner
        Container(
          padding: const EdgeInsets.all(12),
          margin: const EdgeInsets.only(bottom: 12),
          decoration: BoxDecoration(
            color: bannerColor.withOpacity(0.07),
            borderRadius: BorderRadius.circular(8),
            border: Border.all(color: bannerColor.withOpacity(0.4)),
          ),
          child: Row(children: [
            Icon(bannerIcon, color: bannerColor, size: 22),
            const SizedBox(width: 10),
            Expanded(child: Text(bannerTitle,
                style: AppTheme.labelSmall.copyWith(
                    color: bannerColor, fontWeight: FontWeight.w800,
                    letterSpacing: 0.8))),
          ]),
        ),

        // Legend
        _legendRow('🔴 ACTIVE NOW',       'Using sensor in the last 5 seconds'),
        _legendRow('🟠 RECENT',           'Used sensor in the last 60 seconds'),
        _legendRow('🟡 HAS PERMISSION',   'Permission granted, not recently used'),
        const SizedBox(height: 20),

        _sensorSection(
          icon: Icons.videocam_rounded, title: 'CAMERA',
          color: AppTheme.alertRed, apps: _cameraApps,
          activeWarning: 'is accessing your CAMERA right now — may be recording video/photo silently.',
          recentWarning: 'used the camera within the last 60 seconds.',
        ),
        if (_cameraApps.isNotEmpty) const SizedBox(height: 16),

        _sensorSection(
          icon: Icons.mic_rounded, title: 'MICROPHONE',
          color: AppTheme.alertOrange, apps: _micApps,
          activeWarning: 'is recording audio RIGHT NOW — microphone is open.',
          recentWarning: 'used the microphone within the last 60 seconds.',
        ),
        if (_micApps.isNotEmpty) const SizedBox(height: 16),

        _sensorSection(
          icon: Icons.location_on_rounded, title: 'LOCATION',
          color: AppTheme.neonYellow, apps: _locationApps,
          activeWarning: 'is accessing your GPS location right now.',
          recentWarning: 'accessed your location within the last 60 seconds.',
        ),
      ]),
    );
  }

  Widget _legendRow(String label, String desc) => Padding(
    padding: const EdgeInsets.only(bottom: 3),
    child: Row(children: [
      Text(label, style: AppTheme.labelSmall.copyWith(fontSize: 10)),
      const SizedBox(width: 8),
      Text('—  $desc', style: AppTheme.bodyMedium.copyWith(
          color: AppTheme.textMuted, fontSize: 10)),
    ]),
  );

  Widget _sensorSection({
    required IconData icon,
    required String title,
    required Color color,
    required List<_SensorApp> apps,
    required String activeWarning,
    required String recentWarning,
  }) {
    if (apps.isEmpty) return const SizedBox.shrink();
    final activeNow = apps.where((a) => a.activeNow).length;
    final recent    = apps.where((a) => !a.activeNow && a.recentlyActive).length;

    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Row(children: [
        Icon(icon, size: 13, color: color),
        const SizedBox(width: 6),
        Text(title, style: AppTheme.labelSmall.copyWith(
            color: color, letterSpacing: 1.2, fontWeight: FontWeight.w700)),
        const SizedBox(width: 8),
        if (activeNow > 0) _badge('$activeNow active', AppTheme.alertRed),
        if (recent > 0) ...[
          const SizedBox(width: 4),
          _badge('$recent recent', AppTheme.alertOrange),
        ],
        if (activeNow == 0 && recent == 0) _badge('${apps.length}', color),
      ]),
      const SizedBox(height: 8),
      ...apps.map((a) => _AppTile(app: a, color: color,
          activeWarning: activeWarning, recentWarning: recentWarning)),
    ]);
  }

  Widget _badge(String text, Color color) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 1),
    decoration: BoxDecoration(
      color: color.withOpacity(0.15), borderRadius: BorderRadius.circular(10)),
    child: Text(text, style: AppTheme.labelSmall.copyWith(
        color: color, fontSize: 9)),
  );
}

// ── App Tile ───────────────────────────────────────────────────────────────

class _AppTile extends StatelessWidget {
  final _SensorApp app;
  final Color color;
  final String activeWarning;
  final String recentWarning;
  const _AppTile({required this.app, required this.color,
      required this.activeWarning, required this.recentWarning});

  @override
  Widget build(BuildContext context) {
    final Color tierColor;
    final String tierLabel;
    final String? warningText;

    if (app.activeNow) {
      tierColor   = AppTheme.alertRed;
      tierLabel   = '🔴 ACTIVE NOW';
      warningText = '"${app.name}" $activeWarning';
    } else if (app.recentlyActive) {
      tierColor   = AppTheme.alertOrange;
      tierLabel   = '🟠 RECENT';
      warningText = '"${app.name}" $recentWarning';
    } else {
      tierColor   = AppTheme.neonYellow.withOpacity(0.7);
      tierLabel   = '🟡 HAS PERMISSION';
      warningText = null;
    }

    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      padding: const EdgeInsets.all(12),
      decoration: BoxDecoration(
        color: AppTheme.backgroundCard,
        borderRadius: BorderRadius.circular(8),
        border: Border.all(
          color: app.activeNow ? tierColor.withOpacity(0.7)
              : app.recentlyActive ? tierColor.withOpacity(0.45)
              : AppTheme.borderColor,
          width: app.activeNow ? 1.5 : 1,
        ),
      ),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(children: [
          Container(
            width: 8, height: 8,
            margin: const EdgeInsets.only(right: 10),
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: tierColor,
              boxShadow: app.activeNow ? [BoxShadow(
                color: tierColor.withOpacity(0.6),
                blurRadius: 8, spreadRadius: 2,
              )] : null,
            ),
          ),
          Expanded(child: Text(app.name,
              style: AppTheme.bodyLarge.copyWith(
                  fontWeight: FontWeight.w600,
                  color: (app.activeNow || app.recentlyActive)
                      ? AppTheme.textPrimary : AppTheme.textSecondary),
              overflow: TextOverflow.ellipsis)),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
            decoration: BoxDecoration(
              color: tierColor.withOpacity(0.15),
              borderRadius: BorderRadius.circular(4),
              border: Border.all(color: tierColor.withOpacity(0.5)),
            ),
            child: Text(tierLabel, style: AppTheme.labelSmall.copyWith(
                color: tierColor, fontSize: 8, letterSpacing: 0.8)),
          ),
        ]),
        const SizedBox(height: 3),
        Text(app.pkg, style: AppTheme.bodyMedium.copyWith(
            color: AppTheme.textMuted, fontSize: 10),
            overflow: TextOverflow.ellipsis),
        if (app.bgHrs > 0) ...[
          const SizedBox(height: 2),
          Text('Background today: ${app.bgHrs.toStringAsFixed(1)}h',
              style: AppTheme.bodyMedium.copyWith(
                  color: AppTheme.textMuted, fontSize: 10)),
        ],
        if (warningText != null) ...[
          const SizedBox(height: 8),
          Container(
            padding: const EdgeInsets.all(8),
            decoration: BoxDecoration(
              color: tierColor.withOpacity(0.07),
              borderRadius: BorderRadius.circular(4),
              border: Border.all(color: tierColor.withOpacity(0.3)),
            ),
            child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Icon(Icons.warning_amber_rounded, size: 13, color: tierColor),
              const SizedBox(width: 6),
              Expanded(child: Text(warningText,
                  style: AppTheme.bodyMedium.copyWith(
                      color: tierColor.withOpacity(0.9), fontSize: 11))),
            ]),
          ),
        ],
      ]),
    );
  }
}

// ── Model ──────────────────────────────────────────────────────────────────

class _SensorApp {
  final String pkg;
  final String name;
  final bool activeNow;
  final bool recentlyActive;
  final double bgHrs;

  const _SensorApp({
    required this.pkg, required this.name,
    required this.activeNow, required this.recentlyActive,
    required this.bgHrs,
  });
}