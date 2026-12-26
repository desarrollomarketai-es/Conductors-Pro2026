# Reparación: conservar el mini-HUB al aceptar viajes encadenados

## Hallazgo

`MultiAppTripManager.onTripAccepted()` actualizaba los indicadores globales y llamaba a `showActiveTripHud()` usando siempre el viaje recién aceptado. Cuando Uber ofrecía otro viaje mientras el conductor seguía realizando el anterior, el nuevo registro `ACTIVO` podía reemplazar visualmente al viaje `EN_CURSO`.

## Cambio

- La selección del viaje que alimenta el mini-HUB ahora consulta los viajes activos persistidos en Room.
- Si existe exactamente un viaje `EN_CURSO`, ese viaje conserva el mini-HUB, sus indicadores y destino, aunque se acepte otro viaje de la misma plataforma.
- La nueva asignación permanece `ACTIVO`/en espera y no reemplaza el viaje que se está realizando.
- Si existen varios viajes `EN_CURSO`, no se elige uno arbitrariamente ni se sustituye el HUD con el recién aceptado.
- La aceptación sigue retirando su oferta por identidad; no se agrega ningún cierre global del overlay.

## Pruebas agregadas

`ActiveTripHudSelectionTest` cubre:
1. Uber `EN_CURSO` + nuevo Uber `ACTIVO`: el mini-HUB conserva el primero.
2. Varios viajes `EN_CURSO`: la selección queda sin resolver en vez de adivinar.

## Alcance de validación

Se verificó estáticamente el flujo y se agregó la cobertura unitaria. No se ejecutó Gradle ni se compiló APK, conforme a la decisión de dejar la compilación para el cierre de todas las reparaciones.
