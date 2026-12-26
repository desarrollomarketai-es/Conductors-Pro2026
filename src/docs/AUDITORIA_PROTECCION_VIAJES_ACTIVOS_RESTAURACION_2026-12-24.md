# Auditoría — Protección de viajes activos durante restauración

Fecha: 2026-12-24

## Hallazgo

`TripRepository.restoreBackupData()` reemplazaba las filas de viajes, rutas GPS,
eventos y ofertas procesadas cuando `trips != null`. La operación era transaccional,
pero no distinguía un historial terminado de viajes todavía aceptados o en curso.
Por eso una restauración de reemplazo/borrado podía eliminar un viaje que el
conductor aún debía completar.

## Cambio aplicado

- Antes de modificar cualquier tabla, la transacción consulta los viajes activos.
- Si la operación intenta reemplazar o borrar viajes (`trips != null`) y existe al
  menos uno en estado activo, se aborta con `ActiveTripsRestoreBlockedException`.
- La opción de conservar los viajes actuales (`trips == null`) continúa permitida.
- El error se traduce a `ACTIVE_TRIPS_PRESENT` y la interfaz explica que se deben
  finalizar los viajes o elegir conservar los actuales.
- La restauración previa de configuración se revierte mediante el mecanismo que
  ya tenía `AppViewModel` cuando falla la fase Room.

## Prueba agregada

`BackupRestoreTransactionalTest`: crea un viaje Uber en curso con ruta GPS, eventos,
oferta procesada e incidente asociado; intenta borrar el historial y verifica que
la operación se bloquea y que todas esas filas permanecen idénticas.

## Validación pendiente

La prueba está incorporada pero no ejecutada. La compilación y suite Android/Room
se ejecutarán al final desde el equipo del usuario, tal como se acordó, porque el
entorno actual no puede descargar Gradle.
