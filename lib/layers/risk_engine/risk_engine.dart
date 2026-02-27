import 'dart:async';
import 'package:postinstallation_rat3/core/constants/app_constants.dart';
import 'package:postinstallation_rat3/core/utils/app_utils.dart';
import 'package:postinstallation_rat3/data/models/app_models.dart';
import 'package:postinstallation_rat3/data/services/storage_service.dart';
import 'package:postinstallation_rat3/layers/runtime_monitor/runtime_monitor.dart';
import 'package:postinstallation_rat3/layers/network_monitor/network_monitor.dart';
import 'package:postinstallation_rat3/layers/permission_tracker/permission_tracker.dart';

/// Layer 5 – Risk Scoring & Decision Engine
///
/// Responsibilities:
///  • Aggregate inputs from all monitoring layers
///  • Compute a composite 0–100 risk score
///  • Decide the threat level: Safe / Suspicious / Dangerous
///  • Emit real-time score updates to the Dashboard
///
/// Weighting:
///  • Runtime  → 35%
///  • Network  → 45%
///  • Permissions → 20%
class RiskEngine {
  static const String _tag = 'RiskEngine';

  static const double _weightRuntime = 0.35;
  static const double _weightNetwork = 0.45;
  static const double _weightPermissions = 0.20;

  final RuntimeMonitor _runtimeMonitor;
  final NetworkMonitor _networkMonitor;
  final PermissionTracker _permissionTracker;
  final StorageService _storageService;

  final _scoreController = StreamController<RiskScore>.broadcast();
  Stream<RiskScore> get scoreStream => _scoreController.stream;

  Timer? _recalcTimer;
  RiskScore _currentScore = RiskScore.initial;
  RiskScore get currentScore => _currentScore;

  RiskEngine({
    required RuntimeMonitor runtimeMonitor,
    required NetworkMonitor networkMonitor,
    required PermissionTracker permissionTracker,
    required StorageService storageService,
  })  : _runtimeMonitor = runtimeMonitor,
        _networkMonitor = networkMonitor,
        _permissionTracker = permissionTracker,
        _storageService = storageService;

  /// Start automatic recalculation every 30 seconds.
  void start() {
    // Load persisted score as starting point
    final savedScore = _storageService.loadRiskScore();
    _currentScore = _buildScore(savedScore.toDouble(), 0, 0, 0);

    _recalcTimer = Timer.periodic(const Duration(seconds: 30), (_) {
      recalculate();
    });
    AppLogger.info(_tag, 'Risk engine started');
  }

  void stop() {
    _recalcTimer?.cancel();
    _recalcTimer = null;
    AppLogger.info(_tag, 'Risk engine stopped');
  }

  /// Force an immediate recalculation. Called after a manual scan.
  void recalculate() {
    try {
      final runtime = _runtimeMonitor.calculateRiskContribution();
      final network = _networkMonitor.calculateRiskContribution();
      final permission = _permissionTracker.calculateRiskContribution();

      final composite = (runtime * _weightRuntime) +
          (network * _weightNetwork) +
          (permission * _weightPermissions);

      final score = composite.clamp(0.0, 100.0);
      _currentScore = _buildScore(score, runtime, network, permission);

      // Persist
      _storageService.saveRiskScore(_currentScore.score);

      // Emit
      if (!_scoreController.isClosed) {
        _scoreController.add(_currentScore);
      }

      AppLogger.info(
          _tag,
          'Risk score: ${_currentScore.score} [${_currentScore.level.label}] '
          '(R:${runtime.toStringAsFixed(1)} N:${network.toStringAsFixed(1)} P:${permission.toStringAsFixed(1)})');
    } catch (e, st) {
      AppLogger.error(_tag, 'recalculate error', e, st);
    }
  }

  RiskScore _buildScore(
    double composite,
    double runtime,
    double network,
    double permission,
  ) {
    final scoreInt = composite.round();
    final level = _levelForScore(scoreInt);

    return RiskScore(
      score: scoreInt,
      level: level,
      runtimeContribution: runtime,
      networkContribution: network,
      permissionContribution: permission,
      calculatedAt: DateTime.now(),
    );
  }

  RiskLevel _levelForScore(int score) {
    if (score <= AppConstants.safeThreshold) return RiskLevel.safe;
    if (score <= AppConstants.suspiciousThreshold) return RiskLevel.suspicious;
    return RiskLevel.dangerous;
  }

  void dispose() {
    stop();
    _scoreController.close();
  }
}
