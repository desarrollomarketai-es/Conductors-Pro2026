# Reparación: viajes encadenados en la misma plataforma

## Escenario protegido

El conductor mantiene un viaje Uber en estado `EN_CURSO`. Al acercarse al destino, Uber presenta una nueva oferta. El conductor acepta esa nueva oferta para dejarla asignada/en espera, sin haber finalizado el viaje anterior.

## Cambio aplicado

En `TripOfferAccessibilityService`, la detección pasiva de una pantalla de viaje asignado ya no ejecuta `LiveOfferAssistant.dismissFloatingOverlay()` de forma genérica. Esa llamada retiraba la oferta que estuviera seleccionada en ese instante, no necesariamente la oferta cuya aceptación acababa de detectarse. Si había llegado otra oferta entre la captura y el callback, podía descartarse la equivocada.

La transición de aceptación continúa delegándose a `HubEngine.processObservation(identifiedAcceptance)`. `HubEngine` identifica y retira la oferta por `offerRef`, confirma el cambio en Room y, al localizar el registro aceptado, actualiza el HUD del viaje activo. El HUD del viaje `EN_CURSO` no debe ser reemplazado por la nueva asignación.

## Pruebas de regresión añadidas

- Una oferta entrante de Uber no se interpreta como pantalla de finalización de un viaje Uber en curso.
- Si hay un viaje Uber `EN_CURSO` y llega otra oferta Uber, el snapshot conserva seleccionado el viaje actual y muestra la nueva oferta por separado.

## Alcance y validación

Se hizo una revisión estática del flujo y se añadieron pruebas Robolectric. No se ejecutó Gradle ni compilación APK en esta etapa, respetando la decisión de compilar una vez terminadas todas las reparaciones. La validación definitiva requiere ejecutar las pruebas y reproducir el escenario en el teléfono con una oferta encadenada real.
