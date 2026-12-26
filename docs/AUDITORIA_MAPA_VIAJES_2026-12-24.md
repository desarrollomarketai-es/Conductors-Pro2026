# Auditoría de Viajes y transferencia al Mapa — 24/12/2026

## Alcance revisado

Se recorrió la ruta de datos desde la detección del HUB hasta la representación en MapLibre:

1. `HubEngine`: al detectar una oferta obtiene un `RealDriverFix` cuando hay permiso y disponibilidad GPS.
2. `HubDatabase.persistDetectedOffer`: persiste el `driverLat/driverLng` en la misma fila `TripRecord` que representa la oferta.
3. `TripRepository.saveDetectedOffer` / Room: mantiene el ID de viaje y emite cambios en `getAllTrips()`.
4. `AppViewModel.trips` y `allRoutePoints`: exponen viajes y puntos GPS persistidos mediante `StateFlow`.
5. `DemandMapScreen`: aplica filtros de fecha/plataforma y separa rutas activas e históricas.
6. `SmartMapStyleProvider`: genera marcadores de origen/destino, punto de detección y puntos de ruta GPS sin inventar coordenadas.
7. `SmartMapView`: dibuja marcadores y polilíneas y vincula cada marcador al viaje correcto para abrir su detalle.

## Hallazgo y corrección

### Clasificación incompleta de rutas de viajes activos encadenados

`DemandMapScreen` construía `activeTripIds` usando solamente `TripLifecycle.activeTrips(trips).firstOrNull()`. Si había más de un viaje activo/asignado con puntos GPS persistidos, solo el primero se clasificaba como ruta activa; los demás se enviaban a la capa histórica. Sus puntos seguían disponibles, pero perdían la clasificación visual correcta.

**Corrección:** ahora se construye el conjunto con todos los IDs positivos devueltos por `TripLifecycle.activeTrips(trips)`. Los puntos de cada viaje activo se pasan a `activeRoutePoints`; los demás se mantienen en `historicalRoutePoints`.

También se eliminó una suscripción a `viewModel.activeRoutePoints` que ya no era necesaria para clasificar el mapa, porque la pantalla usa la colección completa `allRoutePoints` y calcula los IDs activos desde la lista completa de viajes.

## Pruebas añadidas

- `filterTripsAndRoutes_keepsEveryActiveTripRouteInActiveLayer`: comprueba que una ruta `EN_CURSO` y otra `ACTIVO`/encadenada quedan en la capa activa, y que un viaje finalizado queda en la histórica.
- `detectedOfferWithOnlyDetectionFix_isIncludedAsMapMarker`: comprueba que una oferta `DETECTADA` con ubicación real del conductor, aunque no tenga coordenadas de origen/destino ni ruta GPS, llega al mapa como marcador `TRIP_DETECTION_FIX` y conserva su `tripId`.

## Reglas de integridad confirmadas

- Las ofertas detectadas se conservan en `trips`; no se filtran por estado en el mapa por defecto (`ALL_TIME`, todas las plataformas).
- Los puntos GPS se leen de `trip_route_points` y se agrupan por `tripId`.
- Las polilíneas requieren al menos dos puntos GPS válidos del mismo viaje, ordenados por `recordedAt` e `id`.
- Coordenadas `(0,0)`, NaN, infinitos y valores fuera de rango no se dibujan.
- Si no hay ubicación de detección, origen/destino geocodificables ni puntos GPS, no existe una posición real que se pueda dibujar. El mapa lo contabiliza como `Sin coords`; no se inventan coordenadas. Las direcciones válidas pueden ubicarse con la acción `Ubicar dir.`.
- El botón `Ver` del marcador vuelve a la solapa Viajes y abre el detalle del mismo ID.

## Limitación de validación

Se intentó ejecutar `bash gradlew testDebugUnitTest --offline`, pero el wrapper necesita descargar Gradle 9.3.1 y el entorno no resuelve `services.gradle.org` (`UnknownHostException`). Por lo tanto, las pruebas añadidas quedan incorporadas pero **no ejecutadas** en esta sesión. Se verificaron estáticamente los cambios y la integridad del ZIP.

## Resultado

Se corrigió la clasificación de todas las rutas activas encadenadas y se añadieron pruebas de regresión para la transferencia de ofertas detectadas al mapa. La validación visual final requiere compilar/instalar y probar en el Redmi 12C con permisos GPS habilitados y deshabilitados.
