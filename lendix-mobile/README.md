# Lendix Mobile

Aplicación Flutter para Android conectada al backend de Lendix en Cloud Run.

La aplicación se conecta a `https://lendix-be-420077667925.us-central1.run.app` mediante HTTPS, conserva únicamente las cookies de sesión en almacenamiento seguro del dispositivo y nunca guarda la contraseña. El cierre de sesión elimina la sesión local y solicita autenticación al volver a abrir o recargar la aplicación.

Incluye:

- Inicio de sesión con CSRF y sesión persistente segura.
- Layout adaptativo para teléfonos pequeños, teléfonos grandes y tablets.
- NavigationBar móvil y NavigationRail para tablets.
- Skeletons de carga para no mostrar datos obsoletos mientras responde el backend.
- Resumen, clientes, préstamos, pagos, detalle de cuotas y registro de pagos.
- Reportes PDF descargables y compartibles desde Android.
- Comunicación HTTPS con el backend existente en Cloud Run.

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

Para validar el proyecto antes de compilar:

```bash
flutter analyze
```
