# Inventario de datos v10 → v12 — Conductores Pro

> Etapa 1, tarea 1.1. Documento basado en el **esquema real exportado por Room**
> (`app/schemas/com.example.data.local.AppDatabase/10.json`), no en suposiciones.
> Fecha: 2026-12-07.
> Estado: inventario de código completo; los **conteos reales de filas** quedan
> pendientes de un dispositivo con datos (no se inventan).

---

## 1. Método de verificación

- `exportSchema = true` + `ksp { arg("room.schemaLocation", ...) }` generan el
  esquema real en `app/schemas/com.example.data.local.AppDatabase/`.
- `10.json` es el esquema de la versión **v10** que tienen los testers.
- `11.json` es el esquema de la Etapa 1 (columnas e índices aditivos).
- `12.json` agrega la tabla interna `processed_offers` (idempotencia/dedup).
- La migración `MIGRATION_10_11` se validó localmente con SQLite:
  1. se creó la DB v10 usando los `createSql` de `10.json`;
  2. se insertó una fila de fixture en cada tabla;
  3. se ejecutaron las sentencias de `MIGRATION_10_11`;
  4. se comparó columna a columna, default, nulabilidad, PK e índices contra `11.json`;
  5. se ejecutó `PRAGMA integrity_check`.
- Resultado: **esquema idéntico al esperado, `integrity_check = ok`, 100 % de las
  filas conservadas** (4/4 fixtures). Ver §6.

---

## 2. Base de datos Room

Archivo: `calculadora_conductor.db` (almacenamiento privado de la app).

### 2.1 `trips` — viajes

| Columna | Tipo | Nulo | Default |
|---|---|---|---|
| id | INTEGER | NO | PK autoincremental |
| timestamp | INTEGER | NO | — |
| platform | TEXT | NO | — |
| grossFare | REAL | NO | — |
| distanceKm | REAL | NO | — |
| durationMinutes | REAL | NO | — |
| dynamicBonus | REAL | NO | — |
| origin | TEXT | NO | — |
| destination | TEXT | NO | — |
| fuelCost | REAL | NO | — |
| maintenanceCost | REAL | NO | — |
| platformCommission | REAL | NO | — |
| taxCost | REAL | NO | — |
| totalCost | REAL | NO | — |
| netProfit | REAL | NO | — |
| profitPerHour | REAL | NO | — |
| profitPerKm | REAL | NO | — |
| profitMarginPercent | REAL | NO | — |
| decision | TEXT | NO | — |
| wasAccepted | INTEGER (bool) | NO | — |
| rawTextSnippet | TEXT | NO | — |
| isUnsafeZone | INTEGER (bool) | NO | — |
| unsafeZoneName | TEXT | NO | — |
| passengerRating | REAL | NO | — |
| passengerTrips | INTEGER | NO | — |
| passengerVerified | INTEGER (bool) | NO | — |
| passengerFilterAlert | TEXT | NO | — |
| isWayHome | INTEGER (bool) | NO | — |
| stopsCount | INTEGER | NO | — |
| pickupDistKm | REAL | NO | — |
| pickupMins | REAL | NO | — |
| tripDistKm | REAL | NO | — |
| tripMins | REAL | NO | — |

Observaciones:
- `rawTextSnippet` puede contener texto de pantalla (posible PII). **Excluido del
  backup v2 por defecto**, sujeto a la puerta G-4.
- No existe tabla de adjuntos ni de gastos/combustible/vehículo: esos datos viven
  en preferencias (ver §3). No se inventan tablas.

### 2.2 `daily_shifts` — cierres de turno

Columnas: `id` (PK), `dateEpochMillis`, `dateFormatted`, `uberEarnings`, `uberKm`,
`uberTrips`, `didiEarnings`, `didiKm`, `didiTrips`, `cabifyEarnings`, `cabifyKm`,
`cabifyTrips`, `indriveEarnings`, `indriveKm`, `indriveTrips`, `otherEarnings`,
`otherKm`, `otherTrips`, `totalEarnings`, `totalKm`, `totalTrips`, `fuelExpense`,
`hoursWorked`, `vehicleTotalKm`, `deadKm`, `bonusEarnings`, `notes`.

### 2.3 `maintenance_logs` — mantenimiento

Columnas: `id` (PK), `timestamp`, `title`, `category`, `cost`, `odometerKm`,
`nextDueKm`, `intervalKm`, `notes`.

### 2.4 `documents` — documentación del conductor/vehículo

Columnas: `id` (PK), `title`, `expiryDateEpoch`, `alertDaysBefore`, `policyNumber`,
`cost`, `notes`.

> Solo metadatos: **no hay rutas, blobs ni archivos adjuntos** de documentos en la
> DB. Por lo tanto el backup v2 no debe inventar un manifiesto de adjuntos para
> esta versión; si en el futuro se agregan, se documentará y versionará.

### 2.5 `processed_offers` — deduplicación interna (v12)

Columnas: `id` (PK), `offerId` (nullable, índice único), `platform`, `fingerprint`
(huella normalizada de apoyo), `detectedAt`, `acceptedAt`, `tripId`, `state`.

- No es una tabla de negocio visible para el conductor.
- `offerId` identifica la oferta real cuando la plataforma la expone y da
  idempotencia ante reintentos; `fingerprint` no es única.
- En esta etapa **solo se escribe**; todavía no se usa para rechazar ofertas.
- Es interna: no forma parte del backup manual del usuario.

---

## 3. Preferencias (SharedPreferences)

### 3.1 `driver_prefs.xml` (`PreferencesManager`)

| Clave | Contenido |
|---|---|
| `key_driver_config` | JSON completo de `DriverConfig` (configuración, metas, filtros, preferencias, estado de viaje activo y **licencia/suscripción**) |
| `key_scanner_enabled` | Booleano del escáner |
| `key_pin` | PIN de seguridad local |
| `key_gnc_default_migrated_v1` | Marca de migración de precios GNC |

Dentro de `DriverConfig` (JSON) se incluyen, entre otros:
- configuración de cálculo (combustible, GNC, electricidad, comisión, impuestos, metas);
- filtros de pasajero/zonas, modo bono, rumbo a casa, HUD, SOS, recordatorio de combustible;
- estado transitorio del viaje activo (`isTripInProgress`, `activeTrip*`);
- **licencia y suscripción** (`trialStartDate`, `subscriptionExpiryDate`,
  `isPermanentlyUnlocked`, `driverId`, `driverEmail`, URLs y datos de pago).

Reglas para el backup v2:
- **No se restaura licencia/suscripción/derechos de acceso**: MarketAI es la fuente
  de verdad comercial y se revalida contra el servidor.
- **PIN excluido** del backup.
- `rawTextSnippet` excluido por defecto (G-4).
- El estado transitorio del viaje activo debe tratarse por separado de la
  configuración (tarea 1.8), sin moverlo todavía.

### 3.2 `conductores_hub_db.xml` (`HubDatabase`)

| Clave | Contenido |
|---|---|
| `hub_offers_v1` | Últimas 200 ofertas detectadas (JSON) |
| `hub_active_trip_v1` | Viaje activo del HUB (JSON) |
| `hub_completed_trips_v1` | Últimos 500 viajes completados del HUB (JSON) |

El HUB todavía **no es el motor principal**; esta persistencia existe pero no se
activa en esta etapa. Su migración a Room es parte de la tarea 1.7.

### 3.3 `conductores_pro_onboarding.xml`

| Clave | Contenido |
|---|---|
| `onboarding_completed_v1` | Booleano de onboarding completado |

---

## 4. Archivos y almacenamiento externo

| Ruta | Origen | Contenido | Persistencia |
|---|---|---|---|
| `cache/backups/copia_conductores_pro_*.json` | `DataBackupManager` | Backup v1 (JSON sin cifrar, sin checksum): viajes, turnos y `DriverConfig` | Temporal en caché; se comparte con el selector del sistema |
| `cache/reports/reporte_viajes_*.csv` | `TripReportExporter` | Exportación CSV de viajes | Temporal en caché; se comparte |

- El backup v1 **no incluye** mantenimiento, documentos ni estado del HUB, y
  restaura licencia/pagos: será reemplazado por el formato v2 (tarea 1.6).
- `allowBackup="true"` con reglas que excluyen `driver_prefs.xml` de la copia en
  nube/transferencia del sistema operativo. Esto es un backup **del sistema**, no
  un backup generado por la app; no se modifica en esta etapa.
- La app **no** guarda archivos de usuario fuera de `cache/` ni crea carpetas de
  respaldo propias.

---

## 5. Cambios de esquema v10 → v12 (aditivos)

En `trips`:
- `offerId` TEXT NOT NULL DEFAULT `''`
- `hubOfferId` TEXT NOT NULL DEFAULT `''`
- `offerState` TEXT NOT NULL DEFAULT `''`
- `captureMethod` TEXT NOT NULL DEFAULT `''`
- `acceptedFare` REAL NOT NULL DEFAULT `0.0`
- `actualCollectedFare` REAL NULL (NULL = importe aún no confirmado)
- `fareDifference` REAL NULL (NULL mientras no haya importe confirmado)
- `isManual` INTEGER NOT NULL DEFAULT `0`
- `manualSource` TEXT NOT NULL DEFAULT `''`
- `syncedAt` INTEGER NOT NULL DEFAULT `0`
- `updatedAt` INTEGER NOT NULL DEFAULT `0`

Índices nuevos:
- `index_trips_timestamp` en `trips(timestamp)`
- `index_trips_platform_timestamp` en `trips(platform, timestamp)`
- `index_daily_shifts_dateEpochMillis` en `daily_shifts(dateEpochMillis)`

No se renombra ni se elimina ninguna columna existente. `grossFare`,
`wasAccepted` y `decision` se conservan por compatibilidad.

En v12 se agrega solo la tabla nueva `processed_offers` con sus dos índices
(`index_processed_offers_offerId` único y `index_processed_offers_lookup`).
No se modifican tablas existentes.

---

## 6. Evidencia de la verificación local

Procedimiento ejecutado sobre `10.json` → migraciones `10→11→12` → `12.json`:

```text
PRAGMA integrity_check: ok
filas: {'trips': 1, 'daily_shifts': 1, 'maintenance_logs': 1, 'documents': 1, 'processed_offers': 0}
offerId por defecto en fila migrada: ('', None, None, 0)
indice unico offerId: OK
RESULTADO: OK
```

La comparación cubre: nombres de columnas, afinidad, `NOT NULL`, valor por
defecto, PK e índices (nombre, unicidad y columnas). `actualCollectedFare` y
`fareDifference` quedan `NULL` en filas existentes, como exige la definición de
`fareDifference` (no se asume 0). El índice único de `offerId` acepta múltiples
`NULL` y rechaza duplicados no nulos.

La suite JVM queda en **79/79** pruebas, incluidas las reglas de
`TripIntegrityTest` (bruto conservado, cobro separado, manuales marcados,
idempotencia del espejo y huella normalizada).

---

## 7. Pendiente (requiere dispositivo / datos reales)

- Conteo real de filas por tabla y `PRAGMA integrity_check` sobre una DB de tester.
- Prueba instrumentada de migración v9→v10 y v10→v11 con fixtures
  (`MigrationTestHelper`), bloqueada por la puerta G-8 (sin dispositivo/emulador).
- Verificar el tamaño real de `driver_prefs` y del estado del HUB en producción.
- Confirmar política G-4 sobre `rawTextSnippet`, direcciones y datos de pasajero.
