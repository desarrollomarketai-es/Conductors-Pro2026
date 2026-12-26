# Migración de licencias de Conductores Pro a MarketAI — Diseño

> **Estado:** propuesta de diseño. **No implementado.** No modifica código, configuración ni datos.
> Este documento existe porque el `SECRET_KEY` de generación de códigos está hardcodeado y
> versionado (`LicenseManager.kt`, `admin.js`), lo que impide cumplir el criterio E0 #4 sin
> cambiar el modelo de licencias. Se diseña primero y se implementa solo con aprobación.

---

## 0. Decisiones aprobadas (2026-12-07)

| # | Decisión | Estado |
|---|---|---|
| 1 | Host/base URL de referencia: `https://marketai.com.ar/api/v1` | **Aprobado como referencia**; el backend de validación aún no está desplegado, se verifica cuando esté online. |
| 2 | Activación: **mantener códigos locales temporalmente** mientras se migra a MarketAI | **Aprobado (temporal)**. El `SECRET_KEY` permanece en el cliente por ahora; se retira en la Fase 2. |
| 3 | Gracia offline `G` = **5 días** | **Aprobado**. |
| 4 | Comprobante de pago: **NO auto-activa**; queda `pending` y activa por webhook/panel | **Aprobado**. |

> Las decisiones 2 y 4 describen el **estado transitorio**; el objetivo final sigue siendo
> MarketAI como fuente de verdad y sin secretos de licencia en el cliente.

---

## 1. Estado actual (hechos verificados en el código)

### 1.1 Modelo local en la app
- Trial de **7 días** desde `trialStartDate`.
- Campos en `DriverConfig` (`app/src/main/java/com/example/data/model/DriverModels.kt`):
  - `driverId` (formato `CP-1234-AB`, se genera localmente en el primer uso).
  - `driverEmail`, `serverLicenseUrl`, `mercadopagoCheckoutUrl`.
  - `trialStartDate`, `subscriptionExpiryDate`, `isPermanentlyUnlocked`.
  - `lastServerCheckTimestamp`, `lastServerSyncMessage`.
- `isSubscriptionValid()` = permanente **o** `subscriptionExpiryDate > now` **o** trial vigente.
- El gating real del escáner ocurre en:
  - `domain/LiveOfferAssistant.kt:170`
  - `domain/TripOfferAccessibilityService.kt:82`
  - y en la UI (`OfferScannerScreen.kt`, `SubscriptionDialog.kt`).

### 1.2 Verificación con servidor (hoy)
- `LicenseManager.checkServerLicense()` llama:
  `GET {serverLicenseUrl}/check-license?driverId=<id>&email=<email>`
- Default: `serverLicenseUrl = "https://conductorespro.marketai.app/api"`.
- **Dos problemas reales:**
  1. El prefijo real de la API es **`/api/v1`** (`bootstrap/app.php: apiPrefix: 'api/v1'`), por lo que
     la URL efectiva `.../api/check-license` **falta `/v1`**.
  2. `conductorespro.marketai.app` **no resuelve** (verificado en auditoría).
- La sincronización **no es automática**: solo se invoca desde `OfferScannerScreen.kt:1255`
  (`viewModel.syncLicenseWithServer(...)`). El resto del tiempo la app vive de trial + códigos locales.

### 1.3 Códigos de activación locales
- `LicenseManager.generateActivationCode()` = SHA-256(`cleanId-prefix-SECRET_KEY`).take(6).
- `SECRET_KEY` está hardcodeado en `LicenseManager.kt` y replicado en `app/web-admin/admin.js`.
- El generador de códigos en la UI está detrás de `isDebugBuild` (no aparece en release),
  **pero el algoritmo y la clave igual viajan en el APK release** (decompilable).
- Existen códigos maestros fijos: `PRO-VIP-2026`, `CONDUCTORES-TESTER`, `PRO-30D-OK`,
  `PRO-90D-OK`, `PRO-365D-OK`.

### 1.4 Contrato real de MarketAI (`marketai-platform`)
Prefijo: **`/api/v1`**.

| Método | Ruta | Uso | Respuesta / efecto |
|---|---|---|---|
| GET | `/check-license?driverId=&email=` | App Conductores Pro | `{active, permanent, expiryDate, message}`. Consulta Mercado Pago, luego `app_licenses` (`conductores-pro`/`drivers_pro`), luego usuarios. |
| GET | `/mobile/check-license?appKey=&deviceId=` | Apps móviles unificadas | `{active, permanent, expiryDate, expiresAtFormatted, message}`. Consulta `app_licenses`. |
| POST | `/conductores-pro/payment-proof` | Comprobante legacy | Crea contacto + oportunidad CRM y notifica al admin. **No activa.** |
| POST | `/mobile/payment-proof` | Comprobante unificado | Crea CRM y **activa 30 días automáticamente** (`status=active`, `expires_at=+30d`). |
| POST | `/webhooks/mercadopago` | Pago aprobado | Webhook de Mercado Pago. |

- Tabla `app_licenses`: columnas usadas `id, app_key, device_id, status, expires_at, granted_at,
  customer_name, customer_phone, payment_method, notes, created_at, updated_at`.
- Permanente se detecta con `expires_at.year >= 2038` o `notes` que contenga `permanente`.
- **`app_licenses` no tiene migración versionada en el repositorio** (no aparece en
  `database/migrations`); se accede por query directa y por `routes/web.php` con PDO.

---

## 2. Problemas a resolver

1. **Secreto en el cliente:** el `SECRET_KEY` permite forjar códigos; está en el APK y en git.
2. **Doble fuente de verdad:** trial local + `subscriptionExpiryDate` local + `app_licenses` remoto.
3. **URL de licencia rota:** falta `/v1` y el host no resuelve → validación remota inoperante.
4. **Sin validación automática:** el servidor solo se consulta manualmente.
5. **Auto-activación por comprobante:** `/mobile/payment-proof` da 30 días sin verificar el pago.
6. **Esquema no versionado:** `app_licenses` no tiene migración reproducible.
7. **Reinstalación/transferencia:** no hay política para mover la licencia de dispositivo.
8. **Reloj del dispositivo:** la expiración depende del reloj local (manipulable).
9. **Códigos maestros fijos:** `PRO-VIP-2026` y similares otorgan acceso sin control remoto.

---

## 3. Principios del diseño

- **MarketAI es la fuente de verdad comercial** (ya definido en `PLAN-E0-E1.md`).
- **La app es cliente:** no otorga derechos por sí misma; solo cachea el último estado confirmado.
- **Sin secretos compartidos en el cliente.** Si se necesitan códigos offline, se firman en el
  servidor y se verifican con una **clave pública** embebida (segura de distribuir).
- **No romper a los 12 testers:** compatibilidad con `driverId` y `app_licenses` existentes.
- **Offline con gracia acotada**, no acceso indefinido.
- **Nada de licencias se restaura desde backups** (coherente con E0/E1).

---

## 4. Identidad del dispositivo

- `appKey` oficial: **`conductores-pro`**.
- Para continuidad con las licencias ya existentes en `app_licenses` (`device_id = driverId`),
  se propone usar **`deviceId = driverId`** (`CP-1234-AB`) en la primera migración. Así los
  registros actuales siguen siendo válidos sin reasignar.
- `driverId` es identificable y legible para soporte; no se usan identificadores de hardware
  (privacidad, G-4).
- **Reinstalación:** el `driverId` vive en preferencias; una reinstalación limpia genera uno nuevo.
  Se necesita un flujo de **vinculación/transferencia** (decisión abierta, §10).
- El `driverId` **no debe restaurarse desde un backup** en otro dispositivo (rompería la identidad).

---

## 5. Contrato propuesto (sobre endpoints reales, sin inventar)

### 5.1 Consulta de licencia
```
GET /api/v1/mobile/check-license?appKey=conductores-pro&deviceId=<driverId>
```
> **Host de referencia aprobado:** `https://marketai.com.ar/api/v1`. El backend aún no está
> desplegado; cuando esté online se verifica DNS/TLS y respuesta real.
Respuesta (la real actual):
```json
{
  "active": true,
  "permanent": false,
  "expiryDate": 1767225600000,
  "message": "Suscripción activa hasta el 01/01/2026"
}
```
- `expiryDate` en **milisegundos** (0 si permanente).
- `active=false` es una respuesta válida (200), no un error de red.
- **Propuesta a añadir al backend:** `serverTime` (ISO-8601) para corregir desfase de reloj.
  Mientras no exista, usar el header HTTP `Date`.

### 5.2 Comprobante de pago
```
POST /api/v1/mobile/payment-proof
{ "app_key": "conductores-pro", "device_id": "<driverId>",
  "name": "...", "phone": "...", "notes": "..." }
```
- **Cambio aprobado:** dejar la licencia en **`pending`**, **sin** activar 30 días.
  La activación ocurre por **webhook de Mercado Pago** o por el **panel** tras verificar el pago.
- Mantener el endpoint legacy `/conductores-pro/payment-proof` (ya no auto-activa) durante la
  transición.

### 5.3 Activación
- **Transición aprobada:** se **mantienen los códigos locales** por ahora (con `SECRET_KEY` en el
  cliente) para no romper a los testers mientras el backend de licencias no está desplegado.
  Esto se documenta como deuda técnica temporal.
- **Objetivo (Fase 2):**
  - **Opción A:** sin códigos. La licencia se otorga por pago (webhook/panel) y la app solo consulta
    `/mobile/check-license`.
  - **Opción B:** si se necesita activación offline, MarketAI emite un **token firmado**
    (p. ej. Ed25519) con `deviceId`, vigencia y plan; la app lo verifica con la clave pública.
    La clave privada nunca sale del servidor.
  - En ambos casos, **se retira el `SECRET_KEY` del cliente** y de `admin.js`.

### 5.4 Errores y códigos
- `400` sin `deviceId` → tratar como configuración inválida (no borrar datos).
- `500`/timeout → aplicar caché + gracia offline (§6).
- `active=false` → mostrar estado y opciones de pago; no bloquear datos existentes.

---

## 6. Evaluación en la app (orden y offline)

Orden propuesto al iniciar y periódicamente (p. ej. cada 6–24 h y al abrir el escáner):

1. Si hay red: consultar `/mobile/check-license`.
   - Guardar `active`, `permanent`, `expiryDate`, `lastServerCheckTimestamp` y `serverTime`.
2. Si la consulta falla:
   - Usar el **último estado confirmado** solo dentro de una **gracia offline** `G` = **5 días**
     (aprobado).
   - Superada `G`, tratar como vencido (pero sin borrar datos del usuario).
3. **Anti clock-skew:**
   - Comparar reloj local con `serverTime`/`Date`; si el desfase es grande (p. ej. > 24 h),
     exigir revalidación online antes de conceder acceso.
   - No confiar únicamente en `subscriptionExpiryDate` local.
4. **Trial:** 7 días desde `trialStartDate`; una vez migrado, el trial también debe reflejarse en
   MarketAI (o mantenerse local con límite claro) — decisión abierta.

Reglas duras:
- La app **no** puede extender `subscriptionExpiryDate` por sí misma.
- Los códigos maestros fijos se retiran o se validan contra el servidor.

---

## 7. Migración por fases (sin romper testers)

**Fase 0 — Conectividad**
- Confirmar host/base URL de producción y que `https://<host>/api/v1/...` responda con TLS válido.
- Corregir `serverLicenseUrl` (incluir `/api/v1`).
- Feature flag para habilitar la consulta remota.
- Aceptación: `GET /api/v1/mobile/check-license` responde 200 desde un dispositivo real.

**Fase 1 — Validación remota con compatibilidad**
- Adoptar `/mobile/check-license` con `appKey=conductores-pro&deviceId=<driverId>`.
- Mantener trial + códigos locales como **fallback temporal deprecado**.
- Añadir caché, gracia offline y manejo de `serverTime`/`Date`.
- Aceptación: testers actuales conservan acceso; sin cambios visibles.

**Fase 2 — Activación en servidor**
- Retirar `SECRET_KEY` del cliente y `admin.js`.
- Activar por webhook/panel (Opción A) o códigos firmados (Opción B).
- Aceptación: no existe ningún secreto de licencia en el APK ni en el repo.

**Fase 3 — Pagos**
- `/mobile/payment-proof` deja de auto-activar; estado `pending` + verificación.
- Aceptación: un comprobante sin pago aprobado **no** otorga días.

**Fase 4 — Limpieza**
- Eliminar fallback local, códigos maestros y código muerto.
- Aceptación: una sola fuente de verdad (`app_licenses` + MarketAI).

Cada fase: **criterios de aceptación**, **rollback** (flag/caché) y **pruebas puntuales**.

---

## 8. Datos y esquema

- Crear una **migración versionada** de `app_licenses` que replique el esquema de producción
  (verificar columnas reales antes de aplicar).
- Índice único en `(app_key, device_id)`.
- Estados: `active`, `expired`, `pending`.
- Permanente: `expires_at >= 2038` o `notes` con `permanente` (mantener compatibilidad).
- No otorgar derechos desde comprobantes; sí registrar CRM/oportunidad.

---

## 9. Pruebas

- **Unitarias (JVM):** construcción de URL (`/api/v1`), parseo de `expiryDate` (ms), permanente,
  `active=false`, timeout/500, gracia offline, desfase de reloj, `pending`.
- **Integración:** mock/staging de `/mobile/check-license` y `/mobile/payment-proof`.
- **Dispositivo real:** reinstalación, modo avión, cambio de hora, licencia vencida/permanente,
  comprobante sin pago.
- **Regresión:** los 12 testers mantienen acceso; escáner no se bloquea por un fallo de red.

---

## 10. Decisiones: aprobadas y pendientes

**Aprobadas (2026-12-07):**
1. **Host/base URL de referencia:** `https://marketai.com.ar/api/v1` (backend aún no desplegado).
2. **Activación:** mantener códigos locales **temporalmente**; retirarlos en la Fase 2.
3. **Gracia offline `G`:** **5 días**.
4. **Comprobante:** **no** auto-activa; queda `pending`.

**Pendientes (para fases posteriores):**
5. **Reinstalación/transferencia:** flujo de vinculación entre dispositivos.
6. **Firma de respuestas** (Ed25519) ahora o más adelante.
7. **PII / G-4:** qué se envía (`deviceId`, email opcional) y qué se registra.
8. **Migración `app_licenses`:** autorizar creación (y aplicación en producción cuando corresponda).
9. **Trial:** ¿se mantiene local 7 días o se registra en MarketAI?
10. **Compatibilidad `drivers_pro`:** ¿se sigue aceptando ese `app_key`?
11. **Retiro definitivo del `SECRET_KEY`:** fecha/condición (cuando el backend esté desplegado y validado).

---

## 11. Fuera de alcance de este documento

- No implementa código, migraciones, endpoints ni cambios de configuración.
- No modifica `app_licenses` ni datos de producción.
- No crea commits ni toca el checkpoint de E0.
- No decide por el usuario las cuestiones de §10.

---

## 12. Referencias de código (para la implementación futura)

- `app/src/main/java/com/example/domain/LicenseManager.kt`
- `app/src/main/java/com/example/data/model/DriverModels.kt`
- `app/src/main/java/com/example/ui/viewmodel/AppViewModel.kt`
- `app/src/main/java/com/example/ui/components/SubscriptionDialog.kt`
- `app/src/main/java/com/example/domain/LiveOfferAssistant.kt`
- `app/src/main/java/com/example/domain/TripOfferAccessibilityService.kt`
- `marketai-platform/routes/api.php`
- `marketai-platform/app/Http/Controllers/Catalog/AppLicenseController.php`
- `marketai-platform/app/Http/Controllers/Catalog/LicenseController.php`
- `marketai-platform/app/Http/Controllers/Catalog/DriverPaymentController.php`
- `marketai-platform/bootstrap/app.php` (`apiPrefix: 'api/v1'`)
