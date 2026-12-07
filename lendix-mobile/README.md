# Lendix Mobile

Aplicación Flutter para Android conectada al backend de Lendix en Cloud Run.

La aplicación solicita las credenciales al iniciar sesión y no las incluye en el código ni las persiste localmente.

## Ejecutar localmente

```bash
flutter pub get
flutter run
```

## Generar APK

```bash
flutter build apk --release
```

El APK se genera en `build/app/outputs/flutter-apk/app-release.apk`.
