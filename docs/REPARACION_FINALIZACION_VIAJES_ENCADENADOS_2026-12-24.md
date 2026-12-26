# Reparación: finalización segura de viajes encadenados

## Problema
Una señal genérica de fin de viaje podía seleccionar un registro `ACTIVO` cuando no encontraba un `EN_CURSO` inequívoco. En un flujo encadenado, `ACTIVO` representa una asignación aceptada que espera su turno; no demuestra que el conductor haya iniciado ni terminado ese viaje.

## Cambios
- `TripRepository.finalizeLatestActiveTrip`: ahora solo finaliza un único registro `EN_CURSO`, opcionalmente filtrado por plataforma. Nunca usa `ACTIVO` como alternativa.
- `HubEngine.finishTripFromObservation`: incluso si la observación trae `tripId` u `offerRef`, exige que el registro identificado esté en `EN_CURSO`. Sin identidad, exige un único `EN_CURSO`.
- `TripManager.finishActiveTrip`: la acción de finalizar desde el mini-HUB solo puede cerrar un único `EN_CURSO`; no cierra una asignación `ACTIVO` en espera.
- Se agregaron pruebas para comprobar que una señal genérica no finaliza un `ACTIVO` aislado y que, con un `EN_CURSO` más otro `ACTIVO` de la misma plataforma, solo finaliza el primero.

## Verificación
No se ejecutó Gradle ni se compiló APK, de acuerdo con la decisión de posponer la compilación hasta terminar las reparaciones. El ZIP se valida estructuralmente con `unzip -t`.
