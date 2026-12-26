# Contrato MarketAI ↔ Conductores Pro

- **Estado:** contrato de integración (basado en el código real de `marketai-platform`).
- **Fecha:** 2026-12-07.
- **Diseño completo:** `docs/LICENCIAS-MARKETAI.md`.
- **Nota:** el backend de validación aún no está desplegado. El host es una **referencia** hasta
  que esté online y se verifique DNS/TLS.

## 1. Base y prefijo

- Prefijo real de la API: **`/api/v1`** (`marketai-platform/bootstrap/app.php`).
- Host de referencia aprobado: `https://marketai.com.ar/api/v1`.
- Toda comunicación por **HTTPS**.

## 2. Identidad

- `appKey` oficial: **`conductores-pro`**.
- `deviceId`: se usa el **`driverId`** de la app (`CP-1234-AB`) para continuidad con las licencias
  ya registradas en `app_licenses` (`device_id`).
- El `driverId` se genera localmente en el primer uso y **no debe restaurarse desde un backup**
  en otro dispositivo.

## 3. Endpoints

### 3.1 Consulta de licencia (unificada)

```
GET /api/v1/mobile/check-license?appKey=conductores-pro&deviceId=<driverId>
```

Respuesta `200`:

```json
{
  "active": true,
  "permanent": false,
  "expiryDate": 1767225600000,
  "expiresAtFormatted": "01/01/2026 23:59",
  "message": "Suscripción activa hasta el 01/01/2026"
}
```

- `expiryDate`: milisegundos epoch; `0` si `permanent`.
- `active=false` es una respuesta válida (no es error de red).
- **Propuesta a añadir en backend:** `serverTime` (ISO-8601) para corregir desfase de reloj.
  Mientras no exista, usar el header HTTP `Date`.

### 3.2 Consulta legacy (compatibilidad)

```
GET /api/v1/check-license?driverId=<driverId>&email=<email>
```

- Misma forma de respuesta (`active`, `permanent`, `expiryDate`, `message`).
- Revisa Mercado Pago, luego `app_licenses` (`conductores-pro`/`drivers_pro`), luego usuarios.
- Se mantiene durante la transición.

### 3.3 Comprobante de pago (unificado)

```
POST /api/v1/mobile/payment-proof
Content-Type: application/json

{
  "app_key": "conductores-pro",
  "device_id": "<driverId>",
  "name": "Nombre",
  "phone": "+54911...",
  "notes": "opcional"
}
```

Respuesta `200`:

```json
{ "status": "success", "message": "...", "expires_at": "dd/mm/aaaa" }
```

- **Decisión aprobada:** el comprobante **NO auto-activa**. Debe quedar en estado `pending`
  hasta que el pago se confirme por webhook o por el panel.
- El endpoint actual del backend **auto-activa 30 días**; esto debe corregirse antes de usarlo
  (Fase 3).

### 3.4 Comprobante legacy

```
POST /api/v1/conductores-pro/payment-proof
{ "driver_id": "<driverId>", "name": "...", "phone": "...", "notes": "..." }
```

- Crea contacto + oportunidad CRM y notifica al admin. **No activa** (comportamiento correcto).
- Se mantiene durante la transición.

### 3.5 Webhook de Mercado Pago

```
POST /api/v1/webhooks/mercadopago
```

- **Uso exclusivo del servidor.** La app no lo invoca.
- La aprobación del pago habilita la licencia en `app_licenses`.

## 4. Estados y reglas

- Estados: `active`, `expired`, `pending`.
- **Permanente:** `expires_at` con año `>= 2038` o `notes` que contenga `permanente`.
- La app **no** extiende `subscriptionExpiryDate` por sí misma.
- La licencia **no se restaura desde backups**; MarketAI es la fuente comercial.

## 5. Evaluación en la app

1. Con red: consultar `3.1` al iniciar y periódicamente (p. ej. cada 6–24 h y al abrir el escáner).
2. Guardar `active`, `permanent`, `expiryDate`, `lastServerCheckTimestamp` y `serverTime`/`Date`.
3. Sin red: usar el último estado confirmado dentro de una **gracia de 5 días** (aprobado).
4. Superada la gracia: tratar como vencido, sin borrar datos del usuario.
5. **Clock skew:** si el desfase con `serverTime`/`Date` supera 24 h, exigir revalidación online.
6. Trial local actual: **7 días** desde `trialStartDate` (se mantiene; ver decisiones pendientes).

## 6. Errores

| Situación | Tratamiento |
|---|---|
| `400` sin `deviceId` | Configuración inválida; no borrar datos. |
| `422` datos incompletos (comprobante) | Mostrar validación al usuario. |
| `500` / timeout | Caché + gracia de 5 días. |
| `active=false` | Mostrar estado y opciones de pago; no borrar datos. |

## 7. Seguridad

- **Sin secretos compartidos en el cliente.** El `SECRET_KEY` local es temporal (deuda aceptada)
  y se retira en la Fase 2.
- Si se requieren códigos offline, se firman en el servidor (Ed25519) y la app verifica con la
  clave pública.
- TLS obligatorio. Evaluar certificate pinning más adelante.
- PII mínima (`deviceId`, email opcional) sujeta a **G-4**.

## 8. Compatibilidad

- Se mantienen `driverId` y el `app_key` `conductores-pro` para no romper licencias existentes.
- El backend acepta además `drivers_pro` en el endpoint legacy (compatibilidad).
- La app mantiene los códigos locales **temporalmente** hasta que el backend esté desplegado.

## 9. Pendientes (no bloquean este contrato)

- Confirmar host/DNS/TLS cuando el backend esté online.
- Añadir `serverTime` a la respuesta.
- Corregir `/mobile/payment-proof` para que no auto-active.
- Versionar la tabla `app_licenses` en una migración.
- Definir vinculación/transferencia entre dispositivos (reinstalación).
- **PII / G-4** y firma de respuestas (Ed25519).
