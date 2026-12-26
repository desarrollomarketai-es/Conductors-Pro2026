# Reparación GPS: ambigüedad de viajes EN_CURSO

Fecha: 2026-12-24

## Problema

`TripLocationCoordinator.evaluate()` elegía el primer registro `EN_CURSO` devuelto por `TripLifecycle.activeTrips()`. Si Room contenía dos viajes `EN_CURSO` simultáneos (por datos transitorios, una señal duplicada o una inconsistencia de estado), el grabador podía asociar la ruta al viaje equivocado.

## Cambio

- Si existe exactamente un `EN_CURSO`, se utiliza ese viaje.
- Si existen varios `EN_CURSO` y uno coincide con `currentTripId`, se conserva ese viaje ya asociado al grabador; no se cambia de ruta por orden de lista.
- Si existen varios `EN_CURSO` y ninguno coincide con `currentTripId`, se devuelve `AMBIGUOUS_ACTIVE_TRIPS_KEEP_NOTIFICATION`. El servicio detiene la captura temporalmente, conserva la identidad previa y no finaliza ni reasigna ningún viaje.
- La ambigüedad se evalúa después de validar consentimiento y permisos.
- Se agregó el manejo de la nueva acción en `TripLocationTrackingService`.

## Pruebas agregadas

1. Dos viajes `EN_CURSO` sin ruta previamente seleccionada: el coordinador no elige arbitrariamente, no asigna `tripId` y no finaliza otro viaje.
2. Aparece un segundo registro `EN_CURSO` mientras ya se graba uno: se conserva el `tripId` que ya estaba grabándose.

## Verificación

Se realizaron comprobaciones estáticas de estructura y balance de llaves en los tres archivos modificados. No se ejecutó Gradle, compilación ni pruebas automatizadas; quedan pendientes para la etapa final acordada.
