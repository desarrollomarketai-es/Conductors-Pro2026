# Conductores Pro — Plan de licencias (VPS) y criterios de cierre 1.8.0

## Estado decidido (1.8.0 / pre-VPS)

- **Se mantiene activo** el sistema manual actual: `PRO-VIP-2026`, `CONDUCTORES-TESTER`, `PRO-30D-OK`, `PRO-90D-OK`, `PRO-365D-OK` y códigos algorítmicos por `driverId` (`CP30/CP90/CP365/CPVIP-*`).
- **No se invalidan** activaciones existentes.
- **No se retira** `SECRET_KEY` ni se cambia el flujo de activación manual en esta etapa.
- **No hay dependencia obligatoria** de backend para activar/probar la app.
- La activación manual sigue siendo la vía operativa para desarrollo y QA.

## Evidencia de que la activación manual sigue operativa (1.8.0)

- UI: `SubscriptionDialog` (pestaña “🔑 Código”) recibe `onActivateCode` y llama al callback.
- Flujo: `OfferScannerScreen` -> `viewModel.activateLicenseCode()` -> `LicenseManager.validateAndApplyCode()`.
- Lógica: `LicenseManager` conserva códigos maestros, activación por días, VIP permanente y validación algorítmica por ID.
- Prueba real ejecutada (smoke, temporal, eliminada tras pasar): `LicenseManager.generateActivationCode` genera códigos determinísticos con prefijos esperados (`CP30-`, `CP365-`, `CPVIP-`). Resultado: **BUILD SUCCESSFUL**.
- Regresión JVM completa: **204 tests, 0 failures, 0 errors**.

## Seguridad de release ya conservada (no tocar)

- `STAGE0_DIAGNOSTICS=false` en release / `true` en debug (`app/build.gradle.kts`).
- `android:allowBackup="false"` (`AndroidManifest.xml`).
- Firma, `applicationId=com.marketai.conductorespro`, `versionCode/Name` y estructura Play sin cambios.

## Costura técnica ya existente para el VPS (sin hacerla obligatoria)

- `DriverConfig.serverLicenseUrl` (configurable; default actual presente).
- `DriverConfig.driverEmail`, `lastServerCheckTimestamp`, `lastServerSyncMessage`.
- `LicenseManager.checkServerLicense(context, config, emailOverride)` (GET `/check-license?driverId=&email=`).
- `AppViewModel.syncLicenseWithServer(...)`.
- `SubscriptionDialog` ya acepta `onSyncServer` (no hay botón de sync en UI actual; la activación manual sigue siendo la principal).

Esto permite integrar el backend después **sin rehacer** el sistema: primero añadir sync opcional en UI/config, luego validación comercial en servidor, manteniendo fallback manual hasta validar.

## Trabajo pendiente cuando el VPS esté disponible

1. **Backend**
   - Implementar endpoint de licencias (alta, consulta, activación, expiración, renovación, revocación).
   - Persistencia segura (DB) y auditoría de eventos.
   - Autenticación de administración y protección anti-abuso/rate limit.
2. **Infra**
   - VPS, dominio, HTTPS, backups, monitoreo, logs.
   - Secretos fuera del repo/APK; rotación definida.
3. **Integración app (sin romper manual)**
   - Añadir UI opcional de “Verificar licencia en servidor” usando la costura existente.
   - No bloquear activación manual hasta validar el backend en producción.
   - Definir precedencia: server/Play/manual y manejo offline.
4. **Transición**
   - Mantener licencias manuales vigentes durante ventana de migración.
   - No invalidar activaciones existentes.
   - Plan de revocación/soporte para casos especiales.
5. **Retiro de secretos del APK**
   - Solo después de validar backend + transición.
   - Retirar `SECRET_KEY`/códigos maestros del cliente cuando ya no sean necesarios.
   - Actualizar política de soporte y documentación.

## Validaciones obligatorias cuando el VPS esté listo

### Funcionales
- [ ] Activación manual por código maestro (`PRO-VIP-2026`, `CONDUCTORES-TESTER`, `PRO-30D-OK/90D/365D`) sigue funcionando.
- [ ] Activación por código algorítmico por `driverId` sigue funcionando.
- [ ] Activación por servidor (email+driverId) responde correctamente.
- [ ] Estado activo/permanente/expirado se refleja en UI y bloqueos.
- [ ] Renovación extiende fecha; vencimiento bloquea; revocación bloquea.
- [ ] Sin internet: la activación manual y el estado local ya activado siguen funcionando.
- [ ] Con internet inestable/timeout: mensaje claro, sin borrar licencia local válida.

### Datos/migración
- [ ] Usuarios ya activados conservan licencia tras actualizar.
- [ ] Backup/restore no filtra ni rompe estado de licencia (campos sensibles excluidos según diseño).
- [ ] Cambio de dispositivo / reinstalación: comportamiento definido y probado.

### Seguridad
- [ ] HTTPS válido; sin secretos en APK/repo/logs.
- [ ] Endpoint con rate limit y validación de entrada.
- [ ] No exponer PII innecesaria; minimizar datos enviados.
- [ ] Pruebas de abuso: códigos inválidos, replay, fuerza bruta, IDs manipulados.

### QA de release
- [ ] Pruebas instrumentadas en dispositivo (migraciones/backup/viaje activo).
- [ ] QA real 1.7.1 → 1.8.0 sin desinstalar.
- [ ] Verificar flujo de compra/activación/manual fallback en teléfono real.

## Criterio de cierre actual

- **1.8.0:** cerrar QA real en teléfono primero. No publicar/subir a Play ni hacer commit sin autorización.
- **Lanzamiento comercial:** después de montar VPS, validar backend/licencias y recién entonces retirar secretos del APK.
