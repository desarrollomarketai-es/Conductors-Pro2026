# Auditoría de integridad de rutas GPS en copias de seguridad — 24/12/2026

## Hallazgo
En `BackupV2.build()` se eliminan viajes duplicados exactos para evitar exportar filas repetidas. Los puntos GPS, eventos de estado, ofertas procesadas e incidentes se remapean usando el ID del viaje original hacia el índice del viaje exportado.

El remapeo anterior asignaba `tripObjects.lastIndex` también a los duplicados. Si un viaje duplicado aparecía después de otro viaje diferente, el último índice podía pertenecer al viaje intermedio. Al restaurar la copia, los puntos GPS del duplicado podían quedar asociados al viaje equivocado.

## Corrección
- Se agregó `canonicalIndexByKey`, que conserva el índice real del primer viaje exportado para cada clave canónica.
- Cada fila original, incluida una duplicada no consecutiva, ahora apunta al índice canónico correcto.
- El mismo mapa de IDs alimenta el remapeo de rutas GPS, eventos, ofertas procesadas e incidentes.
- No se modificó el formato del backup ni se requiere migración de Room.

## Prueba de regresión
Se agregó una prueba con el orden Uber A → DiDi B → Uber A duplicado. Verifica que ambos grupos de puntos Uber se asignen al índice 0 y los puntos DiDi al índice 1.

## Validación
- Revisión estática del algoritmo de deduplicación y de todos los consumidores de `routeIndexByTripId`.
- La prueba de regresión quedó incorporada en `BackupV2Test`.
- No se ejecutó Gradle en este entorno por el error DNS previamente informado; queda pendiente ejecutar la suite en el PC junto con la compilación final.
