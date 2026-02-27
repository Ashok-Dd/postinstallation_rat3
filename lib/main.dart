import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:provider/provider.dart';
import 'package:postinstallation_rat3/core/themes/app_theme.dart';
import 'package:postinstallation_rat3/data/services/app_controller.dart';
import 'package:postinstallation_rat3/presentation/app_shell.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // Force portrait orientation
  await SystemChrome.setPreferredOrientations([
    DeviceOrientation.portraitUp,
    DeviceOrientation.portraitDown,
  ]);

  // Set system UI overlay style to match cyber theme
  SystemChrome.setSystemUIOverlayStyle(const SystemUiOverlayStyle(
    statusBarColor: Colors.transparent,
    statusBarIconBrightness: Brightness.light,
    systemNavigationBarColor: AppTheme.backgroundSecondary,
    systemNavigationBarIconBrightness: Brightness.light,
  ));

  // Initialize the app controller (boots all layers)
  final appController = AppController();
  await appController.init();

  runApp(
    ChangeNotifierProvider<AppController>.value(
      value: appController,
      child: const RatPreventionApp(),
    ),
  );
}

class RatPreventionApp extends StatelessWidget {
  const RatPreventionApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'RAT-Prevention',
      debugShowCheckedModeBanner: false,
      theme: AppTheme.darkTheme,
      home: const AppShell(),
    );
  }
}
