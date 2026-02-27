import 'package:flutter/material.dart';
import 'package:provider/provider.dart';
import 'package:postinstallation_rat3/core/constants/app_constants.dart';
import 'package:postinstallation_rat3/core/themes/app_theme.dart';
import 'package:postinstallation_rat3/core/utils/app_utils.dart';
import 'package:postinstallation_rat3/data/models/app_models.dart';
import 'package:postinstallation_rat3/data/services/app_controller.dart';
import 'package:postinstallation_rat3/widgets/common_widgets.dart';

class NetworkScreen extends StatelessWidget {
  const NetworkScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final ctrl = context.watch<AppController>();
    final connections = ctrl.connections;

    final malicious  = connections.where((c) => c.category == TrafficCategory.malicious).toList();
    final suspicious = connections.where((c) => c.category == TrafficCategory.suspicious).toList();
    final safe       = connections.where((c) => c.category == TrafficCategory.safe).toList();

    return Scaffold(
      backgroundColor: AppTheme.backgroundPrimary,
      floatingActionButton: _ScanFab(ctrl: ctrl),
      body: connections.isEmpty
          ? _buildEmpty(context, ctrl)
          : CustomScrollView(
              slivers: [
                const SliverToBoxAdapter(child: SizedBox(height: 16)),

                // Summary cards
                SliverToBoxAdapter(
                  child: Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 16),
                    child: _SummaryBar(connections: connections),
                  ),
                ),
                const SliverToBoxAdapter(child: SizedBox(height: 16)),

                // Last scan info
                SliverToBoxAdapter(
                  child: Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 16),
                    child: Row(children: [
                      const ScanPulse(),
                      const SizedBox(width: 8),
                      Text(
                        'Last updated: ${ctrl.lastScanTime != null ? AppFormatter.formatTimeAgo(ctrl.lastScanTime!) : "Not scanned yet"}',
                        style: AppTheme.bodyMedium.copyWith(color: AppTheme.textMuted),
                      ),
                      const Spacer(),
                      GestureDetector(
                        onTap: ctrl.isScanning ? null : ctrl.performScan,
                        child: Container(
                          padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                          decoration: BoxDecoration(
                            color: AppTheme.neonGreen.withOpacity(0.1),
                            borderRadius: BorderRadius.circular(4),
                            border: Border.all(color: AppTheme.neonGreen.withOpacity(0.4)),
                          ),
                          child: Text('REFRESH',
                              style: AppTheme.labelSmall.copyWith(
                                  color: AppTheme.neonGreen, letterSpacing: 1)),
                        ),
                      ),
                    ]),
                  ),
                ),
                const SliverToBoxAdapter(child: SizedBox(height: 16)),

                if (malicious.isNotEmpty) ...[
                  SliverToBoxAdapter(child: _sectionHeader('🔴 MALICIOUS', malicious.length, AppTheme.neonRed)),
                  SliverList(delegate: SliverChildBuilderDelegate(
                    (_, i) => _ConnectionTile(conn: malicious[i]),
                    childCount: malicious.length,
                  )),
                ],

                if (suspicious.isNotEmpty) ...[
                  SliverToBoxAdapter(child: _sectionHeader('🟠 SUSPICIOUS', suspicious.length, AppTheme.neonOrange)),
                  SliverList(delegate: SliverChildBuilderDelegate(
                    (_, i) => _ConnectionTile(conn: suspicious[i]),
                    childCount: suspicious.length,
                  )),
                ],

                if (safe.isNotEmpty) ...[
                  SliverToBoxAdapter(child: _sectionHeader('🟢 SAFE', safe.length, AppTheme.neonGreen)),
                  SliverList(delegate: SliverChildBuilderDelegate(
                    (_, i) => _ConnectionTile(conn: safe[i]),
                    childCount: safe.length,
                  )),
                ],

                const SliverToBoxAdapter(child: SizedBox(height: 100)),
              ],
            ),
    );
  }

  Widget _buildEmpty(BuildContext context, AppController ctrl) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(32),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              padding: const EdgeInsets.all(24),
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color: AppTheme.neonGreen.withOpacity(0.08),
                border: Border.all(color: AppTheme.neonGreen.withOpacity(0.3)),
              ),
              child: const Icon(Icons.wifi_rounded, size: 40, color: AppTheme.neonGreen),
            ),
            const SizedBox(height: 20),
            Text('No Network Data Yet',
                style: AppTheme.bodyLarge.copyWith(fontWeight: FontWeight.w600)),
            const SizedBox(height: 8),
            Text(
              'Tap "Run Scan" to see which apps\nare sending and receiving data',
              style: AppTheme.bodyMedium.copyWith(color: AppTheme.textMuted),
              textAlign: TextAlign.center,
            ),
            const SizedBox(height: 24),
            GestureDetector(
              onTap: ctrl.isScanning ? null : ctrl.performScan,
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 32, vertical: 12),
                decoration: BoxDecoration(
                  color: AppTheme.neonGreen.withOpacity(0.12),
                  borderRadius: BorderRadius.circular(8),
                  border: Border.all(color: AppTheme.neonGreen.withOpacity(0.6)),
                ),
                child: ctrl.isScanning
                    ? Row(mainAxisSize: MainAxisSize.min, children: [
                        const SizedBox(width: 16, height: 16,
                            child: CircularProgressIndicator(
                                strokeWidth: 2, color: AppTheme.neonGreen)),
                        const SizedBox(width: 8),
                        Text('SCANNING…',
                            style: AppTheme.labelSmall.copyWith(
                                color: AppTheme.neonGreen, letterSpacing: 2)),
                      ])
                    : Text('RUN SCAN',
                        style: AppTheme.labelSmall.copyWith(
                            color: AppTheme.neonGreen,
                            letterSpacing: 2,
                            fontWeight: FontWeight.w700)),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _sectionHeader(String label, int count, Color color) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 8),
      child: Row(children: [
        Text(label, style: AppTheme.labelSmall.copyWith(
            color: color, fontWeight: FontWeight.w700, letterSpacing: 1)),
        const SizedBox(width: 8),
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
          decoration: BoxDecoration(
              color: color.withOpacity(0.15),
              borderRadius: BorderRadius.circular(10)),
          child: Text('$count',
              style: AppTheme.labelSmall.copyWith(color: color)),
        ),
      ]),
    );
  }
}

// ── Summary Bar ────────────────────────────────────────────────────────────

class _SummaryBar extends StatelessWidget {
  final List<NetworkConnection> connections;
  const _SummaryBar({required this.connections});

  @override
  Widget build(BuildContext context) {
    final totalSent = connections.fold<int>(0, (s, c) => s + c.bytesSent);
    final totalRecv = connections.fold<int>(0, (s, c) => s + c.bytesReceived);
    final malCount  = connections.where((c) => c.category == TrafficCategory.malicious).length;
    final suspCount = connections.where((c) => c.category == TrafficCategory.suspicious).length;

    return Row(children: [
      Expanded(child: _card('SENT', AppFormatter.formatBytes(totalSent),
          Icons.arrow_upward, AppTheme.neonOrange)),
      const SizedBox(width: 8),
      Expanded(child: _card('RECEIVED', AppFormatter.formatBytes(totalRecv),
          Icons.arrow_downward, AppTheme.neonGreen)),
      const SizedBox(width: 8),
      Expanded(child: _card('THREATS',
          '$malCount critical, $suspCount suspicious',
          Icons.warning_amber_rounded,
          malCount > 0 ? AppTheme.neonRed : AppTheme.neonOrange)),
    ]);
  }

  Widget _card(String label, String value, IconData icon, Color color) {
    return Container(
      padding: const EdgeInsets.all(10),
      decoration: BoxDecoration(
        color: AppTheme.backgroundCard,
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: color.withOpacity(0.3)),
      ),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(children: [
          Icon(icon, size: 11, color: color),
          const SizedBox(width: 4),
          Text(label, style: AppTheme.labelSmall.copyWith(
              color: color, fontSize: 9, letterSpacing: 0.8)),
        ]),
        const SizedBox(height: 4),
        Text(value, style: AppTheme.bodyMedium.copyWith(
            color: AppTheme.textPrimary, fontWeight: FontWeight.w700,
            fontSize: 11),
            overflow: TextOverflow.ellipsis),
      ]),
    );
  }
}

// ── Connection Tile ────────────────────────────────────────────────────────

class _ConnectionTile extends StatelessWidget {
  final NetworkConnection conn;
  const _ConnectionTile({required this.conn});

  @override
  Widget build(BuildContext context) {
    final color = _colorFor(conn.category);
    // ipAddress field stores packageName (set in network_monitor)
    final pkgName = conn.ipAddress;
    // domain field stores "AppName ⬆ ACTIVE UPLOAD" or just "AppName"
    final isActiveUpload = conn.domain.contains('⬆ ACTIVE UPLOAD');
    final appName = conn.domain.replaceAll(' ⬆ ACTIVE UPLOAD', '');

    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 0, 16, 8),
      child: CyberCard(
        borderColor: color.withOpacity(isActiveUpload ? 0.6 : 0.25),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          // App name + status badge row
          Row(children: [
            Container(width: 3, height: 40, color: color,
                margin: const EdgeInsets.only(right: 12)),
            Expanded(child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(children: [
                  Expanded(child: Text(appName,
                      style: AppTheme.bodyLarge.copyWith(
                          color: color, fontWeight: FontWeight.w600),
                      overflow: TextOverflow.ellipsis)),
                  // Category badge
                  TrafficBadge(category: conn.category),
                  if (isActiveUpload) ...[
                    const SizedBox(width: 6),
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                      decoration: BoxDecoration(
                        color: AppTheme.neonRed.withOpacity(0.2),
                        borderRadius: BorderRadius.circular(3),
                        border: Border.all(color: AppTheme.neonRed.withOpacity(0.6)),
                      ),
                      child: Text('LIVE',
                          style: AppTheme.labelSmall.copyWith(
                              color: AppTheme.neonRed, fontSize: 9)),
                    ),
                  ],
                ]),
                const SizedBox(height: 2),
                Text(pkgName,
                    style: AppTheme.bodyMedium.copyWith(
                        color: AppTheme.textMuted, fontSize: 10),
                    overflow: TextOverflow.ellipsis),
              ],
            )),
          ]),

          const SizedBox(height: 10),

          // TX / RX data row
          Row(children: [
            _dataChip(Icons.arrow_upward, 'SENT',
                AppFormatter.formatBytes(conn.bytesSent), AppTheme.neonOrange),
            const SizedBox(width: 8),
            _dataChip(Icons.arrow_downward, 'RECV',
                AppFormatter.formatBytes(conn.bytesReceived), AppTheme.neonGreen),
            const Spacer(),
            _dataChip(Icons.data_usage, 'TOTAL',
                AppFormatter.formatBytes(conn.totalBytes), AppTheme.neonCyan),
          ]),

          // Warning message for active upload
          if (isActiveUpload) ...[
            const SizedBox(height: 8),
            Container(
              padding: const EdgeInsets.all(8),
              decoration: BoxDecoration(
                color: AppTheme.neonRed.withOpacity(0.08),
                borderRadius: BorderRadius.circular(4),
                border: Border.all(color: AppTheme.neonRed.withOpacity(0.3)),
              ),
              child: Row(children: [
                const Icon(Icons.warning_amber_rounded,
                    size: 14, color: AppTheme.neonRed),
                const SizedBox(width: 6),
                Expanded(child: Text(
                  'This app is actively transmitting data right now.',
                  style: AppTheme.bodyMedium.copyWith(
                      color: AppTheme.neonRed, fontSize: 11),
                )),
              ]),
            ),
          ],

          // High volume warning
          if (!isActiveUpload && conn.bytesSent > 5 * 1024 * 1024) ...[
            const SizedBox(height: 8),
            Row(children: [
              const Icon(Icons.info_outline, size: 12, color: AppTheme.neonOrange),
              const SizedBox(width: 6),
              Expanded(child: Text(
                'High outbound data — review if expected',
                style: AppTheme.bodyMedium.copyWith(
                    color: AppTheme.neonOrange, fontSize: 11),
              )),
            ]),
          ],
        ]),
      ),
    );
  }

  Widget _dataChip(IconData icon, String label, String value, Color color) {
    return Row(mainAxisSize: MainAxisSize.min, children: [
      Icon(icon, size: 10, color: color),
      const SizedBox(width: 3),
      Text('$label: ', style: AppTheme.labelSmall.copyWith(
          color: AppTheme.textMuted, fontSize: 9)),
      Text(value, style: AppTheme.labelSmall.copyWith(
          color: color, fontWeight: FontWeight.w700, fontSize: 10)),
    ]);
  }

  Color _colorFor(TrafficCategory cat) => switch (cat) {
    TrafficCategory.malicious  => AppTheme.neonRed,
    TrafficCategory.suspicious => AppTheme.neonOrange,
    TrafficCategory.safe       => AppTheme.neonGreen,
  };
}

// ── Scan FAB ──────────────────────────────────────────────────────────────

class _ScanFab extends StatelessWidget {
  final AppController ctrl;
  const _ScanFab({required this.ctrl});

  @override
  Widget build(BuildContext context) {
    return FloatingActionButton.extended(
      onPressed: ctrl.isScanning ? null : ctrl.performScan,
      backgroundColor: AppTheme.neonGreen.withOpacity(0.12),
      elevation: 0,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(10),
        side: BorderSide(color: AppTheme.neonGreen.withOpacity(0.5)),
      ),
      icon: ctrl.isScanning
          ? const SizedBox(
              width: 16, height: 16,
              child: CircularProgressIndicator(
                  strokeWidth: 2, color: AppTheme.neonGreen))
          : const Icon(Icons.radar, color: AppTheme.neonGreen, size: 18),
      label: Text(
        ctrl.isScanning ? 'SCANNING…' : 'SCAN NOW',
        style: AppTheme.labelSmall.copyWith(
            color: AppTheme.neonGreen, letterSpacing: 1.5),
      ),
    );
  }
}