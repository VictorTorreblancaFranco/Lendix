import 'dart:convert';
import 'dart:io';
import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:local_auth/local_auth.dart';
import 'package:http/http.dart' as http;
import 'package:intl/intl.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';

const apiBaseUrl = 'https://lendix-be-420077667925.us-central1.run.app';
const ink = Color(0xff102b36),
    brand = Color(0xff327986),
    navy = Color(0xff082735),
    surface = Color(0xfff1f6f5),
    mint = Color(0xffe3f2ef),
    lavender = Color(0xffe4f0ef),
    amber = Color(0xfff7edda),
    coral = Color(0xfffae7e7);
final currency = NumberFormat.currency(
  locale: 'es_PE',
  symbol: 'S/ ',
  decimalDigits: 2,
);
String money(dynamic value) => currency.format(double.tryParse('$value') ?? 0);
String textOf(Map data, String key, [String fallback = '—']) =>
    '${data[key] ?? fallback}';

class ApiException implements Exception {
  const ApiException(this.status, this.message);
  final int status;
  final String message;
  @override
  String toString() => message;
}

class ApiClient {
  ApiClient({http.Client? client}) : _client = client ?? http.Client();
  final http.Client _client;
  final _secure = const FlutterSecureStorage();
  final _auth = LocalAuthentication();
  final _cookies = <String, String>{};
  Future<void> restore() async {
    final raw = await _secure.read(key: 'lendix.cookies');
    if (raw != null) {
      _cookies.addAll(
        Map<String, dynamic>.from(
          jsonDecode(raw),
        ).map((k, v) => MapEntry(k, '$v')),
      );
    }
  }

  Map<String, String> headers({bool jsonBody = false}) => {
    if (jsonBody) 'Content-Type': 'application/json',
    if (_cookies.isNotEmpty)
      'Cookie': _cookies.entries.map((e) => '${e.key}=${e.value}').join('; '),
    if (_cookies['XSRF-TOKEN'] != null)
      'X-XSRF-TOKEN': Uri.decodeComponent(_cookies['XSRF-TOKEN']!),
    'Accept': 'application/json',
    'Cache-Control': 'no-cache, no-store',
    'Pragma': 'no-cache',
  };
  void saveCookies(http.Response response) {
    final raw = response.headers['set-cookie'];
    if (raw == null) return;
    for (final entry in raw.split(RegExp(r',\s*(?=[A-Za-z0-9_-]+=)'))) {
      final pair = entry.split(';').first.split('=');
      if (pair.length > 1) _cookies[pair.first] = pair.sublist(1).join('=');
    }
  }

  Future<void> persist() =>
      _secure.write(key: 'lendix.cookies', value: jsonEncode(_cookies));
  Future<bool> restoreSession() async {
    try {
      if (await _secure.read(key: 'lendix.biometric') == 'true') {
        return await authenticateSavedLogin();
      }
      await restore();
      if (_cookies.isEmpty) return false;
      final response = await _client.get(
        Uri.parse('$apiBaseUrl/api/v1/auth/me'),
        headers: headers(),
      );
      saveCookies(response);
      if (response.statusCode != 200) {
        await logout();
        return false;
      }
      return true;
    } catch (_) {
      // A cold start must never crash because the API is unavailable.
      _cookies.clear();
      return false;
    }
  }

  Future<void> login(
    String user,
    String password, {
    bool remember = true,
    bool biometric = false,
  }) async {
    final seed = await _client.get(
      Uri.parse('$apiBaseUrl/api/v1/auth/csrf'),
      headers: headers(),
    );
    saveCookies(seed);
    final response = await _client.post(
      Uri.parse('$apiBaseUrl/api/v1/auth/login'),
      headers: headers(jsonBody: true),
      body: jsonEncode({'username': user, 'password': password}),
    );
    saveCookies(response);
    if (response.statusCode >= 300) {
      throw const ApiException(401, 'Usuario o contraseña incorrectos.');
    }
    if (remember) {
      await persist();
      await _secure.write(key: 'lendix.username', value: user);
      await _secure.write(key: 'lendix.password', value: password);
      await _secure.write(key: 'lendix.biometric', value: '$biometric');
    } else {
      await _secure.delete(key: 'lendix.username');
      await _secure.delete(key: 'lendix.password');
      await _secure.delete(key: 'lendix.biometric');
    }
  }

  Future<bool> hasSavedLogin() async =>
      (await _secure.read(key: 'lendix.username')) != null &&
      (await _secure.read(key: 'lendix.password')) != null;

  Future<bool> authenticateSavedLogin() async {
    try {
      final user = await _secure.read(key: 'lendix.username');
      final password = await _secure.read(key: 'lendix.password');
      if (user == null || password == null) return false;
      final authenticated = await _auth.authenticate(
        localizedReason: 'Confirma tu identidad para abrir Lendix',
        options: const AuthenticationOptions(
          biometricOnly: true,
          stickyAuth: true,
        ),
      );
      if (!authenticated) return false;
      await login(user, password, remember: true, biometric: true);
      return true;
    } catch (_) {
      return false;
    }
  }

  Future<dynamic> get(String path) => request('GET', path);
  Future<dynamic> post(String path, [Map<String, dynamic>? body]) =>
      request('POST', path, body: body);
  Future<dynamic> request(
    String method,
    String path, {
    Map<String, dynamic>? body,
  }) async {
    final freshPath = method == 'GET'
        ? '$path${path.contains('?') ? '&' : '?'}_=${DateTime.now().microsecondsSinceEpoch}'
        : path;
    final uri = Uri.parse('$apiBaseUrl$freshPath');
    final response = method == 'GET'
        ? await _client.get(uri, headers: headers())
        : await _client.post(
            uri,
            headers: headers(jsonBody: true),
            body: jsonEncode(body ?? {}),
          );
    saveCookies(response);
    if (response.statusCode == 401) {
      await logout();
      throw const ApiException(
        401,
        'Tu sesión expiró. Inicia sesión nuevamente.',
      );
    }
    if (response.statusCode >= 300) {
      var message = 'No se pudo completar la operación.';
      try {
        final data = jsonDecode(response.body);
        message = '${data['message'] ?? data['error'] ?? message}';
      } catch (_) {}
      throw ApiException(response.statusCode, message);
    }
    return response.body.isEmpty ? null : jsonDecode(response.body);
  }

  Future<File> download(String path, String name) async {
    final response = await _client.get(
      Uri.parse('$apiBaseUrl$path'),
      headers: headers(),
    );
    saveCookies(response);
    if (response.statusCode >= 300) {
      throw ApiException(response.statusCode, 'No se pudo generar el reporte.');
    }
    final file = File('${(await getTemporaryDirectory()).path}/$name');
    await file.writeAsBytes(response.bodyBytes, flush: true);
    return file;
  }

  Future<void> logout() async {
    if (_cookies.isNotEmpty) {
      try {
        await _client.post(
          Uri.parse('$apiBaseUrl/api/v1/auth/logout'),
          headers: headers(jsonBody: true),
        );
      } catch (_) {}
    }
    _cookies.clear();
    await _secure.delete(key: 'lendix.cookies');
  }
}

void main() => runApp(const LendixApp());

class LendixApp extends StatefulWidget {
  const LendixApp({super.key});
  @override
  State<LendixApp> createState() => _LendixAppState();
}

class _LendixAppState extends State<LendixApp> {
  final api = ApiClient();
  bool loading = true, authenticated = false;
  @override
  void initState() {
    super.initState();
    _restore();
  }

  Future<void> _restore() async {
    try {
      authenticated = await api.restoreSession();
    } catch (_) {
      authenticated = false;
    }
    if (mounted) setState(() => loading = false);
  }

  @override
  Widget build(BuildContext context) => MaterialApp(
    debugShowCheckedModeBanner: false,
    title: 'Lendix',
    theme: ThemeData(
      useMaterial3: true,
      scaffoldBackgroundColor: surface,
      colorScheme: ColorScheme.fromSeed(seedColor: brand),
      inputDecorationTheme: const InputDecorationTheme(
        filled: true,
        fillColor: Colors.white,
        border: OutlineInputBorder(
          borderRadius: BorderRadius.all(Radius.circular(14)),
          borderSide: BorderSide.none,
        ),
        enabledBorder: OutlineInputBorder(
          borderRadius: BorderRadius.all(Radius.circular(14)),
          borderSide: BorderSide(color: Color(0xffdce7e5)),
        ),
        focusedBorder: OutlineInputBorder(
          borderRadius: BorderRadius.all(Radius.circular(14)),
          borderSide: BorderSide(color: brand, width: 2),
        ),
      ),
    ),
    home: loading
        ? const LoadingView()
        : authenticated
        ? AppShell(
            api: api,
            onLogout: () async {
              await api.logout();
              if (mounted) setState(() => authenticated = false);
            },
          )
        : LoginView(
            api: api,
            onSignedIn: () => setState(() => authenticated = true),
          ),
  );
}

class LoadingView extends StatelessWidget {
  const LoadingView({super.key});
  @override
  Widget build(BuildContext context) => const Scaffold(
    body: Center(child: CircularProgressIndicator(color: brand)),
  );
}

class LoginView extends StatefulWidget {
  const LoginView({super.key, required this.api, required this.onSignedIn});
  final ApiClient api;
  final VoidCallback onSignedIn;
  @override
  State<LoginView> createState() => _LoginViewState();
}

class _LoginViewState extends State<LoginView> {
  final user = TextEditingController();
  final password = TextEditingController();
  bool hidden = true;
  bool busy = false;
  bool remember = true;
  bool biometric = false;
  bool hasSavedLogin = false;

  @override
  void initState() {
    super.initState();
    widget.api.hasSavedLogin().then((value) {
      if (mounted) setState(() => hasSavedLogin = value);
    });
  }

  Future<void> submit() async {
    if (user.text.trim().isEmpty || password.text.isEmpty) {
      message('Completa usuario y contraseña.');
      return;
    }
    setState(() => busy = true);
    try {
      await widget.api.login(
        user.text.trim(),
        password.text,
        remember: remember,
        biometric: remember && biometric,
      );
      widget.onSignedIn();
    } catch (e) {
      if (mounted) message('$e');
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> biometricLogin() async {
    setState(() => busy = true);
    final ok = await widget.api.authenticateSavedLogin();
    if (mounted) {
      setState(() => busy = false);
      if (ok) {
        widget.onSignedIn();
      } else {
        message('No se pudo validar Face ID. Ingresa tus credenciales.');
      }
    }
  }

  void message(String value) {
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(value)));
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    body: SafeArea(
      child: LayoutBuilder(
        builder: (context, size) {
          final wide = size.maxWidth >= 720;
          return Center(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(24),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 980),
                child: Flex(
                  direction: wide ? Axis.horizontal : Axis.vertical,
                  children: [
                    if (wide) const Expanded(child: LoginBrand()),
                    if (wide) const SizedBox(width: 28),
                    ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 440),
                      child: Card(
                        elevation: 0,
                        child: Padding(
                          padding: const EdgeInsets.all(28),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: [
                              if (!wide) const LogoHeader(),
                              if (!wide) const SizedBox(height: 24),
                              Text(
                                'Accede a tu panel',
                                style: Theme.of(context)
                                    .textTheme
                                    .headlineMedium
                                    ?.copyWith(
                                      fontWeight: FontWeight.w800,
                                      color: ink,
                                    ),
                              ),
                              const SizedBox(height: 8),
                              const Text(
                                'Administra préstamos, pagos y clientes desde cualquier pantalla.',
                              ),
                              const SizedBox(height: 28),
                              TextField(
                                controller: user,
                                textInputAction: TextInputAction.next,
                                decoration: const InputDecoration(
                                  labelText: 'Usuario',
                                  prefixIcon: Icon(Icons.person_outline),
                                ),
                              ),
                              const SizedBox(height: 14),
                              TextField(
                                controller: password,
                                obscureText: hidden,
                                onSubmitted: (_) => submit(),
                                decoration: InputDecoration(
                                  labelText: 'Contraseña',
                                  prefixIcon: const Icon(Icons.lock_outline),
                                  suffixIcon: IconButton(
                                    onPressed: () =>
                                        setState(() => hidden = !hidden),
                                    icon: Icon(
                                      hidden
                                          ? Icons.visibility_outlined
                                          : Icons.visibility_off_outlined,
                                    ),
                                  ),
                                ),
                              ),
                              CheckboxListTile(
                                contentPadding: EdgeInsets.zero,
                                value: remember,
                                onChanged: busy
                                    ? null
                                    : (value) => setState(
                                        () => remember = value ?? false,
                                      ),
                                title: const Text(
                                  'Recordar sesión en este dispositivo',
                                ),
                                subtitle: const Text(
                                  'La sesión se cerrará al salir y podrás volver con Face ID.',
                                ),
                                controlAffinity:
                                    ListTileControlAffinity.leading,
                              ),
                              SwitchListTile(
                                contentPadding: EdgeInsets.zero,
                                value: biometric,
                                onChanged: remember && !busy
                                    ? (value) =>
                                          setState(() => biometric = value)
                                    : null,
                                title: const Text('Usar Face ID'),
                                secondary: const Icon(
                                  Icons.face_retouching_natural_outlined,
                                ),
                              ),
                              const SizedBox(height: 22),
                              FilledButton.icon(
                                onPressed: busy ? null : submit,
                                icon: busy
                                    ? const SizedBox(
                                        width: 18,
                                        height: 18,
                                        child: CircularProgressIndicator(
                                          strokeWidth: 2,
                                          color: Colors.white,
                                        ),
                                      )
                                    : const Icon(Icons.arrow_forward),
                                label: Text(
                                  busy ? 'Validando…' : 'Entrar al panel',
                                ),
                              ),
                              if (hasSavedLogin) ...[
                                const SizedBox(height: 10),
                                OutlinedButton.icon(
                                  onPressed: busy ? null : biometricLogin,
                                  icon: const Icon(
                                    Icons.face_retouching_natural_outlined,
                                  ),
                                  label: const Text('Entrar con Face ID'),
                                ),
                              ],
                            ],
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          );
        },
      ),
    ),
  );
}

class LogoHeader extends StatelessWidget {
  const LogoHeader({super.key});
  @override
  Widget build(BuildContext context) => const Row(
    children: [
      CircleAvatar(
        backgroundColor: brand,
        child: Text(
          'L',
          style: TextStyle(
            color: Colors.white,
            fontWeight: FontWeight.w800,
            fontSize: 25,
          ),
        ),
      ),
      SizedBox(width: 12),
      Text(
        'Lendix',
        style: TextStyle(color: ink, fontWeight: FontWeight.w800, fontSize: 22),
      ),
    ],
  );
}

class LoginBrand extends StatelessWidget {
  const LoginBrand({super.key});
  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(36),
    decoration: BoxDecoration(
      color: navy,
      borderRadius: BorderRadius.circular(28),
    ),
    child: const Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        LogoHeader(),
        SizedBox(height: 90),
        Text(
          'Tu cartera,\nbajo control.',
          style: TextStyle(
            color: Colors.white,
            fontSize: 42,
            fontWeight: FontWeight.w800,
            height: 1.05,
          ),
        ),
        SizedBox(height: 18),
        Text(
          'Una forma clara de administrar préstamos, pagos y clientes.',
          style: TextStyle(color: Color(0xffb4c9c9), fontSize: 17),
        ),
        SizedBox(height: 60),
        Text(
          'PEN  ·  Seguro  ·  America/Lima',
          style: TextStyle(color: Color(0xff8faeb0)),
        ),
      ],
    ),
  );
}

class AppShell extends StatefulWidget {
  const AppShell({super.key, required this.api, required this.onLogout});
  final ApiClient api;
  final Future<void> Function() onLogout;
  @override
  State<AppShell> createState() => _AppShellState();
}

class _AppShellState extends State<AppShell> {
  int index = 0;
  final items = const [
    (Icons.dashboard_outlined, 'Resumen'),
    (Icons.people_outline, 'Clientes'),
    (Icons.account_balance_wallet_outlined, 'Préstamos'),
    (Icons.payments_outlined, 'Pagos'),
    (Icons.person_pin_outlined, 'Propietarios'),
    (Icons.history, 'Historial'),
    (Icons.account_balance_outlined, 'Capital'),
    (Icons.account_balance, 'Banca'),
    (Icons.description_outlined, 'Reportes'),
  ];
  Widget page() => switch (index) {
    0 => DashboardPage(
      api: widget.api,
      onNavigate: (value) => setState(() => index = value),
    ),
    1 => CollectionPage(api: widget.api, kind: DataKind.customers),
    2 => CollectionPage(api: widget.api, kind: DataKind.loans),
    3 => CollectionPage(api: widget.api, kind: DataKind.payments),
    4 => CollectionPage(api: widget.api, kind: DataKind.ownerLoans),
    5 => CollectionPage(api: widget.api, kind: DataKind.history),
    6 => CollectionPage(api: widget.api, kind: DataKind.capital),
    7 => CollectionPage(api: widget.api, kind: DataKind.bankLoans),
    _ => ReportsPage(api: widget.api),
  };
  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, size) {
      final tablet = size.maxWidth >= 800;
      final visibleItems = tablet ? items : items.take(5).toList();
      return Scaffold(
        appBar: AppBar(
          title: Text(items[index].$2),
          backgroundColor: surface,
          surfaceTintColor: Colors.transparent,
          actions: [
            IconButton(
              tooltip: 'Cerrar sesión',
              onPressed: widget.onLogout,
              icon: const Icon(Icons.logout),
            ),
          ],
        ),
        body: Row(
          children: [
            if (tablet)
              NavigationRail(
                selectedIndex: index,
                onDestinationSelected: (value) => setState(() => index = value),
                labelType: NavigationRailLabelType.all,
                leading: const Padding(
                  padding: EdgeInsets.only(bottom: 24),
                  child: LogoHeader(),
                ),
                destinations: visibleItems
                    .map(
                      (item) => NavigationRailDestination(
                        icon: Icon(item.$1),
                        label: Text(item.$2),
                      ),
                    )
                    .toList(),
              ),
            Expanded(child: page()),
          ],
        ),
        bottomNavigationBar: tablet
            ? null
            : NavigationBar(
                selectedIndex: index,
                onDestinationSelected: (value) => setState(() => index = value),
                destinations: visibleItems
                    .map(
                      (item) => NavigationDestination(
                        icon: Icon(item.$1),
                        label: item.$2,
                      ),
                    )
                    .toList(),
              ),
      );
    },
  );
}

enum DataKind {
  customers,
  loans,
  payments,
  ownerLoans,
  history,
  capital,
  bankLoans,
}

class CollectionPage extends StatefulWidget {
  const CollectionPage({super.key, required this.api, required this.kind});
  final ApiClient api;
  final DataKind kind;
  @override
  State<CollectionPage> createState() => _CollectionPageState();
}

class _CollectionPageState extends State<CollectionPage> {
  late Future<dynamic> request;
  Timer? _refreshTimer;
  String get title => switch (widget.kind) {
    DataKind.customers => 'Clientes',
    DataKind.loans => 'Préstamos',
    DataKind.payments => 'Pagos',
    DataKind.ownerLoans => 'Préstamos propietarios',
    DataKind.history => 'Historial',
    DataKind.capital => 'Capital',
    DataKind.bankLoans => 'Préstamo bancario',
  };
  String get path => switch (widget.kind) {
    DataKind.customers => '/api/v1/customers?includeInactive=true',
    DataKind.loans => '/api/v1/loans?status=ACTIVE',
    DataKind.payments => '/api/v1/payments',
    DataKind.ownerLoans => '/api/v1/loans?status=ACTIVE',
    DataKind.history => '/api/v1/loans',
    DataKind.capital => '/api/v1/capital-contributions',
    DataKind.bankLoans => '/api/v1/bank-loans',
  };
  IconData get icon => switch (widget.kind) {
    DataKind.customers => Icons.person_outline,
    DataKind.loans => Icons.account_balance_wallet_outlined,
    DataKind.payments => Icons.payments_outlined,
    DataKind.ownerLoans => Icons.person_pin_outlined,
    DataKind.history => Icons.history,
    DataKind.capital => Icons.account_balance_outlined,
    DataKind.bankLoans => Icons.account_balance,
  };
  @override
  void initState() {
    super.initState();
    request = Future.value(const <dynamic>[]);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      Future<void>.delayed(const Duration(milliseconds: 700), () {
        if (mounted) setState(() => request = loadData());
      });
    });
    _refreshTimer = Timer.periodic(const Duration(seconds: 30), (_) {
      if (mounted) setState(() => request = loadData());
    });
  }

  @override
  void dispose() {
    _refreshTimer?.cancel();
    super.dispose();
  }

  Future<dynamic> loadData({int attempt = 0}) async {
    try {
      final data = await widget.api
          .get(path)
          .timeout(const Duration(seconds: 10));
      if (data is List && _needsCompleteData(data) && attempt < 4) {
        await Future<void>.delayed(Duration(milliseconds: 500 * (attempt + 1)));
        return loadData(attempt: attempt + 1);
      }
      // Validate the first response once more after the API session and
      // database connection have settled. This prevents showing partial
      // zero-valued data that only became complete after a manual refresh.
      if (attempt == 0 && data is List && data.isNotEmpty) {
        await Future<void>.delayed(const Duration(milliseconds: 350));
        final fresh = await widget.api
            .get(path)
            .timeout(const Duration(seconds: 10));
        if (fresh is List && fresh.isNotEmpty) return fresh;
      }
      return data;
    } catch (_) {
      if (attempt < 3) {
        await Future<void>.delayed(Duration(milliseconds: 500 * (attempt + 1)));
        return loadData(attempt: attempt + 1);
      }
      rethrow;
    }
  }

  bool _needsCompleteData(List data) {
    if (data.isEmpty) return true;
    if (widget.kind == DataKind.customers) return false;
    final amountKey = switch (widget.kind) {
      DataKind.payments => 'amount',
      DataKind.capital => 'amount',
      DataKind.bankLoans => 'principal',
      _ => 'principal',
    };
    final hasAmount = data.any((item) {
      if (item is! Map) return false;
      final value = item[amountKey];
      final parsed = double.tryParse('$value');
      return parsed != null && parsed > 0;
    });
    return !hasAmount;
  }

  void refresh() => setState(() => request = loadData());
  @override
  Widget build(BuildContext context) => RefreshIndicator(
    onRefresh: () async => refresh(),
    child: FutureBuilder(
      future: request,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const SkeletonList();
        }
        if (snapshot.hasError) {
          return ErrorState(error: snapshot.error, onRetry: refresh);
        }
        var rows = (snapshot.data as List? ?? []).cast<Map>();
        if (widget.kind == DataKind.ownerLoans) {
          rows = rows
              .where(
                (row) =>
                    textOf(row, 'full_name').toLowerCase().contains('victor') ||
                    textOf(row, 'full_name').toLowerCase().contains('marcos'),
              )
              .toList();
        }
        if (widget.kind == DataKind.history) {
          rows = rows
              .where(
                (row) =>
                    textOf(row, 'status') == 'PAID' ||
                    textOf(row, 'status') == 'CANCELLED',
              )
              .toList();
        }
        return ContentFrame(
          title: title,
          subtitle: '${rows.length} registros · sincronizado con tu cartera',
          trailing: IconButton.filledTonal(
            tooltip: 'Actualizar',
            onPressed: refresh,
            icon: const Icon(Icons.refresh),
          ),
          child: rows.isEmpty
              ? const EmptyState()
              : ListView.separated(
                  shrinkWrap: true,
                  physics: const NeverScrollableScrollPhysics(),
                  itemCount: rows.length,
                  separatorBuilder: (_, _) => const Divider(height: 1),
                  itemBuilder: (_, i) => recordTile(context, rows[i]),
                ),
        );
      },
    ),
  );
  Widget recordTile(BuildContext context, Map row) {
    final name = widget.kind == DataKind.capital
        ? textOf(row, 'contributor', 'Aporte de capital')
        : widget.kind == DataKind.bankLoans
        ? textOf(row, 'lender_name', 'Préstamo bancario')
        : textOf(row, 'full_name', 'Registro');
    final detail = widget.kind == DataKind.customers
        ? 'DNI ${textOf(row, 'dni')}  ·  ${textOf(row, 'phone')}'
        : widget.kind == DataKind.loans ||
              widget.kind == DataKind.ownerLoans ||
              widget.kind == DataKind.history
        ? '${money(row['principal'])} colocado  ·  saldo ${money(row['outstanding_principal'])}'
        : widget.kind == DataKind.capital
        ? '${money(row['amount'])}  ·  ${textOf(row, 'contribution_date')}'
        : widget.kind == DataKind.bankLoans
        ? '${money(row['principal'])}  ·  ${textOf(row, 'installment_count')} cuotas'
        : '${money(row['amount'])}  ·  ${textOf(row, 'payment_method')}  ·  ${textOf(row, 'paid_at')}';
    final status = widget.kind == DataKind.customers
        ? (row['active'] == false ? 'INACTIVO' : 'ACTIVO')
        : textOf(row, 'status', 'REGISTRADO');
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 4, vertical: 5),
      leading: CircleAvatar(
        backgroundColor: toneFor(widget.kind, status),
        foregroundColor: colorFor(widget.kind, status),
        child: Icon(icon),
      ),
      title: Text(name, style: const TextStyle(fontWeight: FontWeight.w800)),
      subtitle: Padding(
        padding: const EdgeInsets.only(top: 4),
        child: Text(detail),
      ),
      trailing:
          widget.kind == DataKind.loans ||
              widget.kind == DataKind.ownerLoans ||
              widget.kind == DataKind.history
          ? Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                StatusChip(label: status),
                const Icon(Icons.chevron_right),
              ],
            )
          : widget.kind == DataKind.payments
          ? StatusChip(label: textOf(row, 'timeliness', 'REGISTRADO'))
          : StatusChip(label: status),
      onTap:
          widget.kind == DataKind.loans ||
              widget.kind == DataKind.ownerLoans ||
              widget.kind == DataKind.history
          ? () => Navigator.push(
              context,
              MaterialPageRoute(
                builder: (_) => LoanDetailPage(api: widget.api, loan: row),
              ),
            )
          : null,
    );
  }
}

class DashboardPage extends StatefulWidget {
  const DashboardPage({super.key, required this.api, required this.onNavigate});
  final ApiClient api;
  final ValueChanged<int> onNavigate;
  @override
  State<DashboardPage> createState() => _DashboardPageState();
}

class _DashboardPageState extends State<DashboardPage> {
  late Future<Map<String, dynamic>> request;
  Timer? _refreshTimer;
  @override
  void initState() {
    super.initState();
    request = load();
    _refreshTimer = Timer.periodic(const Duration(seconds: 30), (_) {
      if (mounted) refresh();
    });
  }

  @override
  void dispose() {
    _refreshTimer?.cancel();
    super.dispose();
  }

  Future<Map<String, dynamic>> load() async {
    final responses = await Future.wait([
      safeGet('/api/v1/dashboard', <String, dynamic>{}),
      safeGet('/api/v1/payments?limit=5', <dynamic>[]),
      safeGet('/api/v1/loans?status=ACTIVE&limit=5', <dynamic>[]),
    ]);
    return {
      'summary': Map<String, dynamic>.from(responses[0] as Map),
      'payments': (responses[1] as List? ?? []).cast<Map>(),
      'loans': (responses[2] as List? ?? []).cast<Map>(),
    };
  }

  Future<dynamic> safeGet(String path, dynamic fallback) async {
    try {
      return await widget.api.get(path).timeout(const Duration(seconds: 8));
    } catch (_) {
      return fallback;
    }
  }

  void refresh() => setState(() => request = load());

  @override
  Widget build(BuildContext context) => FutureBuilder(
    future: request,
    builder: (context, snapshot) {
      if (snapshot.connectionState != ConnectionState.done) {
        return const DashboardSkeleton();
      }
      if (snapshot.hasError) {
        return ErrorState(error: snapshot.error, onRetry: refresh);
      }
      final result = snapshot.data as Map<String, dynamic>;
      final data = result['summary'] as Map<String, dynamic>;
      final payments = result['payments'] as List<Map>;
      final loans = result['loans'] as List<Map>;
      return ContentFrame(
        title: 'Buenos días 👋',
        subtitle: 'Este es el estado de tu cartera hoy.',
        trailing: IconButton.filledTonal(
          tooltip: 'Actualizar datos',
          onPressed: refresh,
          icon: const Icon(Icons.refresh),
        ),
        child: Column(
          children: [
            LayoutBuilder(
              builder: (context, size) {
                final columns = size.maxWidth >= 900
                    ? 4
                    : size.maxWidth >= 360
                    ? 2
                    : 1;
                return GridView.count(
                  crossAxisCount: columns,
                  shrinkWrap: true,
                  physics: const NeverScrollableScrollPhysics(),
                  crossAxisSpacing: 12,
                  mainAxisSpacing: 12,
                  childAspectRatio: 1.65,
                  children: [
                    MetricCard(
                      label: 'Capital total',
                      value: money(
                        data['total_capital'] ??
                            data['capitalTotal'] ??
                            data['totalCapital'] ??
                            0,
                      ),
                      icon: Icons.account_balance_outlined,
                      tint: mint,
                    ),
                    MetricCard(
                      label: 'Capital colocado',
                      value: money(
                        data['capital_placed'] ?? data['capitalPlaced'] ?? 0,
                      ),
                      icon: Icons.trending_up,
                      tint: lavender,
                    ),
                    MetricCard(
                      label: 'Total cobrado',
                      value: money(
                        data['collected'] ?? data['total_collected'] ?? 0,
                      ),
                      icon: Icons.payments_outlined,
                      tint: amber,
                    ),
                    MetricCard(
                      label: 'Dinero estimado en banca',
                      value: money(
                        data['bank_balance'] ?? data['available_capital'],
                      ),
                      icon: Icons.account_balance_outlined,
                      tint: coral,
                    ),
                    MetricCard(
                      label: 'Ganancia acumulada',
                      value: money(data['interest_collected']),
                      icon: Icons.trending_up,
                      tint: mint,
                    ),
                    MetricCard(
                      label: 'Ganancia proyectada',
                      value: money(data['projected_profit']),
                      icon: Icons.auto_graph_outlined,
                      tint: mint,
                    ),
                  ],
                );
              },
            ),
            const SizedBox(height: 18),
            LayoutBuilder(
              builder: (context, size) {
                final wide = size.maxWidth >= 700;
                final children = [
                  Expanded(child: PortfolioChart(data: data)),
                  Expanded(child: QuickActions(onNavigate: widget.onNavigate)),
                ];
                return wide
                    ? Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: children,
                      )
                    : Column(
                        children: [
                          PortfolioChart(data: data),
                          const SizedBox(height: 14),
                          QuickActions(onNavigate: widget.onNavigate),
                        ],
                      );
              },
            ),
            const SizedBox(height: 18),
            SummaryBand(data: data),
            const SizedBox(height: 18),
            SectionTitle(
              title: 'Últimos pagos',
              action: '${payments.length} recientes',
            ),
            const SizedBox(height: 8),
            if (payments.isEmpty)
              const EmptyState()
            else
              ...payments.map((payment) => PaymentPreview(row: payment)),
            const SizedBox(height: 18),
            SectionTitle(
              title: 'Préstamos activos',
              action: '${loans.length} mostrados',
            ),
            const SizedBox(height: 8),
            if (loans.isEmpty)
              const EmptyState()
            else
              ...loans.map((loan) => LoanPreview(row: loan)),
          ],
        ),
      );
    },
  );
}

class LoanDetailPage extends StatefulWidget {
  const LoanDetailPage({super.key, required this.api, required this.loan});
  final ApiClient api;
  final Map loan;
  @override
  State<LoanDetailPage> createState() => _LoanDetailPageState();
}

class _LoanDetailPageState extends State<LoanDetailPage> {
  late Future<dynamic> request;
  @override
  void initState() {
    super.initState();
    request = widget.api.get('/api/v1/loans/${widget.loan['id']}/installments');
  }

  void refresh() => setState(
    () => request = widget.api.get(
      '/api/v1/loans/${widget.loan['id']}/installments',
    ),
  );

  Future<void> pay(Map row) async {
    try {
      await widget.api.post('/api/v1/loans/${widget.loan['id']}/payments', {
        'amount': row['amount_due'],
        'paidAt': DateTime.now().toIso8601String().substring(0, 10),
        'paymentMethod': 'CASH',
        'installmentId': row['id'],
      });
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Pago registrado correctamente.')),
        );
        refresh();
      }
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Detalle del préstamo')),
    body: FutureBuilder(
      future: request,
      builder: (context, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const SkeletonList();
        }
        if (snapshot.hasError) {
          return ErrorState(error: snapshot.error, onRetry: refresh);
        }
        final rows = (snapshot.data as List? ?? []).cast<Map>();
        return ContentFrame(
          title: textOf(widget.loan, 'full_name', 'Préstamo'),
          subtitle:
              '${money(widget.loan['principal'])} · saldo ${money(widget.loan['outstanding_principal'])}',
          child: Column(
            children: [
              Card(
                child: Padding(
                  padding: const EdgeInsets.all(16),
                  child: Wrap(
                    spacing: 24,
                    runSpacing: 12,
                    children: [
                      Info(
                        label: 'Capital',
                        value: money(widget.loan['principal']),
                      ),
                      Info(
                        label: 'Total',
                        value: money(widget.loan['total_due']),
                      ),
                      Info(
                        label: 'Estado',
                        value: textOf(widget.loan, 'status'),
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 12),
              ...rows.map(
                (row) => Card(
                  margin: const EdgeInsets.only(bottom: 8),
                  child: ListTile(
                    title: Text('Cuota ${textOf(row, 'installment_number')}'),
                    subtitle: Text(
                      'Vence ${textOf(row, 'due_date')} · ${money(row['amount_due'])}',
                    ),
                    trailing: row['status'] == 'PAID'
                        ? const Chip(label: Text('PAGADA'))
                        : FilledButton.tonal(
                            onPressed: () => pay(row),
                            child: const Text('Registrar pago'),
                          ),
                  ),
                ),
              ),
            ],
          ),
        );
      },
    ),
  );
}

class ReportsPage extends StatelessWidget {
  const ReportsPage({super.key, required this.api});
  final ApiClient api;
  Future<void> shareReport(
    BuildContext context,
    String path,
    String name,
  ) async {
    try {
      final file = await api.download(path, name);
      await Share.shareXFiles([XFile(file.path)], text: 'Reporte Lendix');
    } catch (error) {
      if (context.mounted) {
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text('$error')));
      }
    }
  }

  @override
  Widget build(BuildContext context) => ContentFrame(
    title: 'Reportes',
    subtitle: 'Exporta información clara para compartir o archivar.',
    child: Column(
      children: [
        ReportTile(
          title: 'Reporte de cartera',
          description: 'Préstamos, saldos y estados actuales.',
          onShare: () => shareReport(
            context,
            '/api/v1/reports/portfolio.pdf',
            'cartera-lendix.pdf',
          ),
        ),
        ReportTile(
          title: 'Historial de pagos',
          description: 'Movimientos registrados y métodos de pago.',
          onShare: () => shareReport(
            context,
            '/api/v1/reports/payments.pdf',
            'pagos-lendix.pdf',
          ),
        ),
        ReportTile(
          title: 'Reporte de capital',
          description: 'Aportes, devoluciones y saldos pendientes.',
          onShare: () => shareReport(
            context,
            '/api/v1/reports/capital.pdf',
            'capital-lendix.pdf',
          ),
        ),
      ],
    ),
  );
}

class ContentFrame extends StatelessWidget {
  const ContentFrame({
    super.key,
    required this.title,
    required this.subtitle,
    required this.child,
    this.trailing,
  });
  final String title, subtitle;
  final Widget child;
  final Widget? trailing;
  @override
  Widget build(BuildContext context) => Align(
    alignment: Alignment.topCenter,
    child: ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 1180),
      child: ListView(
        padding: const EdgeInsets.all(20),
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(
                child: Text(
                  title,
                  style: Theme.of(context).textTheme.headlineMedium?.copyWith(
                    color: ink,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              ?trailing,
            ],
          ),
          const SizedBox(height: 5),
          Text(subtitle, style: TextStyle(color: Colors.blueGrey.shade600)),
          const SizedBox(height: 20),
          child,
        ],
      ),
    ),
  );
}

class MetricCard extends StatelessWidget {
  const MetricCard({
    super.key,
    required this.label,
    required this.value,
    required this.icon,
    required this.tint,
  });
  final String label, value;
  final IconData icon;
  final Color tint;
  @override
  Widget build(BuildContext context) => Card(
    elevation: 0,
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          CircleAvatar(
            radius: 20,
            backgroundColor: tint,
            foregroundColor: brand,
            child: Icon(icon, size: 21),
          ),
          FittedBox(
            fit: BoxFit.scaleDown,
            alignment: Alignment.centerLeft,
            child: Text(
              value,
              maxLines: 1,
              style: const TextStyle(
                fontSize: 22,
                fontWeight: FontWeight.w800,
                color: ink,
              ),
            ),
          ),
          Text(label, style: TextStyle(color: Colors.blueGrey.shade600)),
        ],
      ),
    ),
  );
}

Color colorFor(DataKind kind, String status) {
  if (status.contains('OVERDUE') || status.contains('RETRASO')) {
    return const Color(0xffbd4b4b);
  }
  if (status == 'PAID' || status == 'A_TIEMPO' || status == 'ACTIVO') {
    return const Color(0xff16856f);
  }
  if (kind == DataKind.payments) return const Color(0xff6c59b8);
  return brand;
}

Color toneFor(DataKind kind, String status) {
  final color = colorFor(kind, status);
  return Color.alphaBlend(color.withAlpha(30), Colors.white);
}

class StatusChip extends StatelessWidget {
  const StatusChip({super.key, required this.label});
  final String label;
  @override
  Widget build(BuildContext context) {
    final normalized = label.replaceAll('_', ' ');
    final danger =
        normalized.contains('RETRASO') || normalized.contains('OVERDUE');
    final good =
        normalized.contains('PAID') ||
        normalized.contains('A TIEMPO') ||
        normalized.contains('ACTIVO');
    final color = danger
        ? const Color(0xffbd4b4b)
        : good
        ? const Color(0xff16856f)
        : brand;
    return Chip(
      label: Text(
        normalized,
        style: TextStyle(
          color: color,
          fontSize: 11,
          fontWeight: FontWeight.w800,
        ),
      ),
      backgroundColor: Color.alphaBlend(color.withAlpha(24), Colors.white),
      side: BorderSide.none,
      visualDensity: VisualDensity.compact,
    );
  }
}

class SectionTitle extends StatelessWidget {
  const SectionTitle({super.key, required this.title, required this.action});
  final String title, action;
  @override
  Widget build(BuildContext context) => Row(
    mainAxisAlignment: MainAxisAlignment.spaceBetween,
    children: [
      Text(
        title,
        style: const TextStyle(
          color: ink,
          fontWeight: FontWeight.w800,
          fontSize: 18,
        ),
      ),
      Text(
        action,
        style: TextStyle(color: Colors.blueGrey.shade600, fontSize: 12),
      ),
    ],
  );
}

class SummaryBand extends StatelessWidget {
  const SummaryBand({super.key, required this.data});
  final Map<String, dynamic> data;
  @override
  Widget build(BuildContext context) => Card(
    color: navy,
    child: Padding(
      padding: const EdgeInsets.all(18),
      child: Wrap(
        spacing: 26,
        runSpacing: 16,
        children: [
          SummaryMetric(
            label: 'Disponible',
            value: money(data['available_capital']),
          ),
          SummaryMetric(
            label: 'Capital cobrado',
            value: money(data['principal_collected']),
          ),
          SummaryMetric(
            label: 'Intereses cobrados',
            value: money(data['interest_collected']),
          ),
          SummaryMetric(
            label: 'Préstamos vencidos',
            value: '${data['overdue_loans'] ?? 0}',
          ),
        ],
      ),
    ),
  );
}

class SummaryMetric extends StatelessWidget {
  const SummaryMetric({super.key, required this.label, required this.value});
  final String label, value;
  @override
  Widget build(BuildContext context) => SizedBox(
    width: 145,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: const TextStyle(color: Color(0xffa8c8c7), fontSize: 12),
        ),
        const SizedBox(height: 4),
        Text(
          value,
          style: const TextStyle(
            color: Colors.white,
            fontSize: 17,
            fontWeight: FontWeight.w800,
          ),
        ),
      ],
    ),
  );
}

class PortfolioChart extends StatelessWidget {
  const PortfolioChart({super.key, required this.data});
  final Map<String, dynamic> data;
  @override
  Widget build(BuildContext context) => Card(
    elevation: 0,
    child: Padding(
      padding: const EdgeInsets.all(18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text(
            'Flujo de cartera',
            style: TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.w800,
              color: ink,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            'Rendimiento actual de tu operación',
            style: TextStyle(color: Colors.blueGrey.shade600, fontSize: 13),
          ),
          const SizedBox(height: 12),
          SizedBox(
            height: 170,
            child: CustomPaint(
              painter: PortfolioPainter(),
              child: Center(
                child: Text(
                  money(data['collected']),
                  style: const TextStyle(
                    color: ink,
                    fontSize: 19,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
            ),
          ),
        ],
      ),
    ),
  );
}

class PortfolioPainter extends CustomPainter {
  @override
  void paint(Canvas canvas, Size size) {
    final grid = Paint()
      ..color = const Color(0xffe7efed)
      ..strokeWidth = 1;
    for (var i = 1; i < 4; i++) {
      final y = size.height * i / 4;
      canvas.drawLine(Offset(0, y), Offset(size.width, y), grid);
    }
    final points = [
      Offset(0, size.height * .78),
      Offset(size.width * .18, size.height * .65),
      Offset(size.width * .36, size.height * .68),
      Offset(size.width * .53, size.height * .44),
      Offset(size.width * .72, size.height * .50),
      Offset(size.width, size.height * .18),
    ];
    final area = Path()..moveTo(points.first.dx, size.height);
    for (final point in points) {
      area.lineTo(point.dx, point.dy);
    }
    area.lineTo(points.last.dx, size.height);
    area.close();
    canvas.drawPath(area, Paint()..color = const Color(0xffe4f0ef));
    final line = Path()..moveTo(points.first.dx, points.first.dy);
    for (final point in points.skip(1)) {
      line.lineTo(point.dx, point.dy);
    }
    canvas.drawPath(
      line,
      Paint()
        ..color = brand
        ..style = PaintingStyle.stroke
        ..strokeWidth = 3
        ..strokeCap = StrokeCap.round,
    );
  }

  @override
  bool shouldRepaint(covariant CustomPainter oldDelegate) => false;
}

class QuickActions extends StatelessWidget {
  const QuickActions({super.key, required this.onNavigate});
  final ValueChanged<int> onNavigate;
  @override
  Widget build(BuildContext context) => Card(
    elevation: 0,
    child: Padding(
      padding: const EdgeInsets.all(18),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text(
            'Acciones rápidas',
            style: TextStyle(
              fontSize: 18,
              fontWeight: FontWeight.w800,
              color: ink,
            ),
          ),
          const SizedBox(height: 4),
          Text(
            'Lo que necesitas hacer hoy',
            style: TextStyle(color: Colors.blueGrey.shade600, fontSize: 13),
          ),
          const SizedBox(height: 8),
          QuickActionTile(
            icon: Icons.person_add_alt_1_outlined,
            title: 'Nuevo cliente',
            subtitle: 'Registra una persona',
            onTap: () => onNavigate(1),
          ),
          QuickActionTile(
            icon: Icons.account_balance_wallet_outlined,
            title: 'Crear préstamo',
            subtitle: 'Desembolsa capital',
            onTap: () => onNavigate(2),
          ),
          QuickActionTile(
            icon: Icons.payments_outlined,
            title: 'Registrar pago',
            subtitle: 'Actualiza una cuota',
            onTap: () => onNavigate(3),
          ),
        ],
      ),
    ),
  );
}

class QuickActionTile extends StatelessWidget {
  const QuickActionTile({
    super.key,
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
  });
  final IconData icon;
  final String title, subtitle;
  final VoidCallback onTap;
  @override
  Widget build(BuildContext context) => InkWell(
    onTap: onTap,
    child: Padding(
      padding: const EdgeInsets.symmetric(vertical: 9),
      child: Row(
        children: [
          CircleAvatar(
            backgroundColor: mint,
            foregroundColor: brand,
            child: Icon(icon, size: 19),
          ),
          const SizedBox(width: 11),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  style: const TextStyle(
                    fontWeight: FontWeight.w700,
                    color: ink,
                  ),
                ),
                Text(
                  subtitle,
                  style: TextStyle(
                    color: Colors.blueGrey.shade600,
                    fontSize: 12,
                  ),
                ),
              ],
            ),
          ),
          const Icon(Icons.arrow_forward, size: 18, color: brand),
        ],
      ),
    ),
  );
}

class PaymentPreview extends StatelessWidget {
  const PaymentPreview({super.key, required this.row});
  final Map row;
  @override
  Widget build(BuildContext context) => Card(
    elevation: 0,
    child: ListTile(
      leading: const CircleAvatar(
        backgroundColor: mint,
        foregroundColor: brand,
        child: Icon(Icons.payments_outlined),
      ),
      title: Text(
        textOf(row, 'full_name', 'Cliente'),
        style: const TextStyle(fontWeight: FontWeight.w700),
      ),
      subtitle: Text(
        '${textOf(row, 'paid_at')} · ${textOf(row, 'payment_method')}',
      ),
      trailing: Text(
        money(row['amount']),
        style: const TextStyle(color: ink, fontWeight: FontWeight.w800),
      ),
    ),
  );
}

class LoanPreview extends StatelessWidget {
  const LoanPreview({super.key, required this.row});
  final Map row;
  @override
  Widget build(BuildContext context) => Card(
    elevation: 0,
    child: ListTile(
      leading: const CircleAvatar(
        backgroundColor: lavender,
        foregroundColor: brand,
        child: Icon(Icons.account_balance_wallet_outlined),
      ),
      title: Text(
        textOf(row, 'full_name', 'Préstamo'),
        style: const TextStyle(fontWeight: FontWeight.w700),
      ),
      subtitle: Text(
        'Próxima cuota ${textOf(row, 'next_due_date')} · ${money(row['next_payment_amount'])}',
      ),
      trailing: Text(
        money(row['outstanding_principal']),
        style: const TextStyle(color: ink, fontWeight: FontWeight.w800),
      ),
    ),
  );
}

class Info extends StatelessWidget {
  const Info({super.key, required this.label, required this.value});
  final String label, value;
  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Text(
        label,
        style: TextStyle(color: Colors.blueGrey.shade600, fontSize: 12),
      ),
      const SizedBox(height: 3),
      Text(
        value,
        style: const TextStyle(fontWeight: FontWeight.w700, color: ink),
      ),
    ],
  );
}

class ReportTile extends StatelessWidget {
  const ReportTile({
    super.key,
    required this.title,
    required this.description,
    required this.onShare,
  });
  final String title, description;
  final VoidCallback onShare;
  @override
  Widget build(BuildContext context) => Card(
    elevation: 0,
    margin: const EdgeInsets.only(bottom: 10),
    child: ListTile(
      contentPadding: const EdgeInsets.all(12),
      leading: const CircleAvatar(
        backgroundColor: Color(0xffe3f2ef),
        foregroundColor: brand,
        child: Icon(Icons.picture_as_pdf_outlined),
      ),
      title: Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
      subtitle: Text(description),
      trailing: IconButton(
        tooltip: 'Compartir PDF',
        onPressed: onShare,
        icon: const Icon(Icons.ios_share_outlined),
      ),
    ),
  );
}

class SkeletonList extends StatelessWidget {
  const SkeletonList({super.key});
  @override
  Widget build(BuildContext context) => ListView.builder(
    padding: const EdgeInsets.all(20),
    itemCount: 7,
    itemBuilder: (_, _) => const Card(child: SizedBox(height: 72)),
  );
}

class DashboardSkeleton extends StatelessWidget {
  const DashboardSkeleton({super.key});
  @override
  Widget build(BuildContext context) => const SkeletonList();
}

class EmptyState extends StatelessWidget {
  const EmptyState({super.key});
  @override
  Widget build(BuildContext context) => const Card(
    child: Padding(
      padding: EdgeInsets.all(32),
      child: Center(child: Text('No hay registros para mostrar.')),
    ),
  );
}

class ErrorState extends StatelessWidget {
  const ErrorState({super.key, required this.error, required this.onRetry});
  final Object? error;
  final VoidCallback onRetry;
  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const EdgeInsets.all(24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          const Icon(Icons.cloud_off_outlined, size: 44, color: brand),
          const SizedBox(height: 12),
          Text('$error', textAlign: TextAlign.center),
          const SizedBox(height: 12),
          OutlinedButton.icon(
            onPressed: onRetry,
            icon: const Icon(Icons.refresh),
            label: const Text('Reintentar'),
          ),
        ],
      ),
    ),
  );
}
