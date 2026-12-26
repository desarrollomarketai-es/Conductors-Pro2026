# Corrección del mini-HUB de viaje — 23/12/2026

## Cambios aplicados

- El viaje aceptado (`ACTIVO`) y el viaje iniciado (`EN_CURSO`) se representan con la misma barrita horizontal compacta en el overlay real `UnifiedFloatingHubView`.
- La barrita muestra plataforma, cronómetro, importe y una única acción: **FINALIZAR VIAJE**.
- Se retiraron del mini-HUB las acciones `NO ASIGNADO`, `Cancelar`, `GPS`, `Viajes` y el control de minimizar. No existe una acción CERRAR para el mini-HUB.
- La barrita permanece visible aunque la preferencia histórica `minimized` esté activada.
- Cuando llega otra oferta durante un viaje activo, la barrita del viaje permanece arriba y la oferta se presenta debajo; no se sustituye el viaje activo.
- Al pulsar FINALIZAR VIAJE se conserva el diálogo de confirmación del importe realmente cobrado. `HubEngine.finalizeTripFromHub` sigue siendo el punto único de transición a `FINALIZADO` y persiste el importe en Room.
- Se actualizaron las expectativas del test de interfaz para el nuevo contrato visual y funcional.

## Archivos modificados

- `app/src/main/java/com/example/ui/components/UnifiedFloatingHubView.kt`
- `app/src/test/java/com/example/hub/MultiAgentArchitectureAndHubTest.kt`

## Verificación

Se intentó ejecutar `testDebugUnitTest` con el Gradle Wrapper. No fue posible porque esta copia del entorno no tiene conectividad DNS hacia `services.gradle.org` y no tiene descargada la distribución Gradle 9.3.1. Por lo tanto, **la compilación y los tests quedan pendientes de ejecutar en Android Studio/Codex con Gradle disponible**. No se declara compilación exitosa.

No se modificaron `applicationId`, `versionCode`, `versionName`, Room, esquemas/migraciones, firma, servicios de detección ni lógica de evaluación de ofertas.
