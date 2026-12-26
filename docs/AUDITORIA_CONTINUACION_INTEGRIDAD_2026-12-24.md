# Conductores Pro — Continuación de auditoría de integridad

Fecha: 24/12/2026  
Base: `ConductoresPro_reparaciones_auditoria_ampliada_2026-12-24.zip`

## Alcance de esta pasada

Se siguieron las rutas de borrado/retención de viajes y las tablas dependientes (`trip_state_events`, `trip_route_points`, `processed_offers`, `trip_incidents`). El foco fue detectar referencias huérfanas y efectos colaterales sobre la cola/deduplicación.

## Hallazgos y correcciones

### AUD-CP-17 — Incidentes vinculados a viajes eliminados por retención

La retención eliminaba viajes, eventos y puntos GPS, pero no desvinculaba los reclamos/incidentes. Ahora `deleteTripsOlderThan()` establece `tripId = 0` para cada incidente asociado a los IDs que efectivamente entran en la retención, dentro de la misma transacción. El incidente se conserva.

### AUD-CP-18 — Huellas de deduplicación eliminadas mientras el viaje seguía activo

La limpieza antigua de `processed_offers` dependía únicamente de `detectedAt`. Podía eliminar una huella asociada a un viaje activo más antiguo que el período de retención. La consulta ahora conserva huellas antiguas cuyo `tripId` pertenece a un viaje activo en Room. Las huellas sin viaje activo asociado siguen la retención configurada.

### AUD-CP-19 — Eliminación individual dejaba huellas procesadas huérfanas

`deleteTrip()` eliminaba la fila de viaje, eventos y puntos GPS, pero no su fila de `processed_offers`. Ahora elimina también esas huellas y desvincula incidentes, conservando el incidente como registro independiente.

La misma limpieza dependiente se incorporó al descarte de un registro manual duplicado.

## Verificaciones realizadas

- Se ejecutó la consulta SQL nueva de retención sobre SQLite temporal con tres casos: oferta vinculada a viaje activo, oferta vinculada a viaje finalizado y huella sin viaje. Solo se conservó la del viaje activo.
- Se verificó que un incidente vinculado al viaje borrado queda desvinculado (`tripId = 0`) y que el incidente de otro viaje no cambia.
- Se inspeccionó que las operaciones se ejecutan dentro de `db.withTransaction`.
- Se verificó que Room continúa en versión 19 y que `MIGRATION_18_19` sigue registrada.
- La suite Gradle no pudo iniciarse: el wrapper requiere descargar Gradle 9.3.1 y `services.gradle.org` no resuelve desde este entorno.

## Pendientes de auditoría

Esta pasada no demuestra que todo el proyecto esté libre de defectos. Siguen pendientes las pruebas instrumentadas Room/Android, compilación completa y pruebas reales en el Redmi 12C. La próxima pasada debe cubrir restauración de backup, geolocalización y reconciliación de sesiones, además de la sincronización de licencia con MarketAI/Mercado Pago.
