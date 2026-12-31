# Integración real del Agente Evaluador Central — auditoría 2026-12-31

## Estado verificado en `fix/hub-simulation-validation`

Esta revisión se realizó sobre el contenido actual de la rama, no sobre documentos históricos.

### Hallazgos confirmados

1. `CentralOfferEvaluator` existe y sus pruebas cubren repetición, ausencia y UNKNOWN, pero **no tiene ningún consumidor en el flujo de producción**.
2. `AgentObservation.OfferObserved` no transporta identidad de señal fuente, ID de snapshot ni evidencia de completitud.
3. `TripOfferAccessibilityService.extractTargetedOfferText()` devuelve únicamente `Pair<String, String>` (texto y paquete). No devuelve ventana, ancla de tarjeta ni auditoría de recorrido.
4. `collectNodeTexts()` ignora silenciosamente errores, nodos nulos, límite de profundidad, subárboles filtrados y errores de lectura de hijos. Por lo tanto, su salida no puede probar ABSENT.
5. El extractor puede combinar texto de varias ventanas en una sola cadena y pierde la procedencia por ventana/nodo.
6. `processDriverAccessibilitySnapshot()` despacha texto a `CaptureDispatcher.dispatch()`, que crea observaciones sin identidad estructural.
7. `HubEngine.handleOfferObserved()` ejecuta `OfferValidator` y luego `OfferDeduplicator.isDuplicateOffer()` antes de persistir y encolar. Esta deduplicación por firma funcional bloquea indefinidamente una nueva instancia con la misma plataforma, tarifa y ruta.
8. `handleOfferUpdated()` puede convertir un cambio funcional en una nueva llamada a `handleOfferObserved()`, por lo que también deberá pasar por la misma compuerta central.
9. El watcher actual de Uber es independiente de la visibilidad del HUB y lee ventanas interactivas, pero alimenta `OfferRejectionDetector`, no `CentralOfferEvaluator`. Sigue siendo Uber-only y no aporta identidad estructural de tarjeta.
10. El cierre/rechazo del HUB no libera la presencia fuente. Esa separación debe conservarse.

## Decisión técnica

No conectar el evaluador usando el hash del texto, tarifa/ruta, timestamp, orden del evento ni `windowId` aislado. Ninguno representa de forma fiable el ciclo de vida de una tarjeta de oferta.

La captura debe producir un objeto de evidencia por ventana fuente, no una cadena agregada. Su contrato mínimo:

- `platform` y paquete fuente exacto.
- `windowId` de AccessibilityWindowInfo.
- Identidad estructural del ancla de oferta/tarjeta: viewIdResourceName, clase, bounds en pantalla y ruta de ancestros/slot estable dentro de la ventana.
- Identificador de snapshot único por lectura completa (no por evento repetido de la misma lectura).
- Root recuperado y origen de captura.
- Conteo de nodos visitados, hijos esperados, intentos de lectura y lecturas exitosas.
- Errores, hijos nulos, límites de profundidad, interrupciones y subárboles omitidos/filtrados.
- Clasificación VISIBLE / ABSENT / UNKNOWN.
- `treeComplete`, verdadero únicamente si el recorrido de la ventana fuente fue completo y verificable.

### Reglas de identidad

- La identidad de señal se construye a partir de ventana + ancla estructural/slot de tarjeta; nunca a partir del contenido comercial de la oferta.
- El mismo ancla visible mantiene el mismo `sourceSignalId` aunque cambie tarifa o texto.
- Una tarjeta reemplazada por otra ancla estructural obtiene identidad nueva y puede admitirse.
- Si no hay ancla fiable, emitir UNKNOWN y no crear una identidad improvisada.
- Si una ventana desaparece, eso por sí solo no prueba que la señal haya sido retirada: la captura debe demostrar una pantalla fuente completa y explícita sin oferta, o una ausencia verificable del slot dentro de una ventana fuente recuperada.
- Dos snapshots completos distintos ABSENT liberan. UNKNOWN o lectura incompleta reinicia la secuencia.

## Orden obligatorio de integración

1. Crear el modelo de evidencia y el resultado enriquecido del extractor sin romper los consumidores actuales.
2. Reescribir el recorrido del árbol para propagar errores y completitud; cualquier omisión que impida demostrar cobertura convierte el snapshot en UNKNOWN.
3. Extraer evidencia separada para cada ventana/plataforma y construir la identidad estructural de tarjeta.
4. Ampliar `AgentObservation` para transportar evidencia de presencia y snapshots.
5. Hacer que Accessibility, OCR y cualquier detector produzcan observaciones para un único evaluador central; ningún agente solicita UI directamente.
6. Integrar `CentralOfferEvaluator` en `HubEngine` antes de validación, persistencia y UI. La compuerta debe cubrir tanto `OfferObserved` como las rutas de actualización/reemplazo.
7. Eliminar la deduplicación permanente por firma funcional y las supresiones UI basadas en snapshots funcionales, únicamente después de demostrar que todas las entradas pasan por la compuerta.
8. Limitar la cola visual para que una única superficie no reproduzca ofertas obsoletas en secuencia. No descartar señales nuevas válidas.
9. Verificar que aceptación manual conserve el mini-HUB de viaje en curso y su botón FINALIZAR VIAJE sin reconstruir ese flujo.

## Pruebas sintéticas de aceptación

- 1.000 eventos VISIBLE de una misma señal/ancla: una admisión.
- Cerrar o rechazar el HUB mientras la fuente sigue VISIBLE: ninguna readmisión.
- Dos snapshots completos ABSENT con IDs distintos: liberar.
- Repetir el mismo snapshot ABSENT: no incrementar el contador.
- UNKNOWN o ABSENT incompleto entre ausencias: reiniciar el contador.
- La misma firma comercial reaparece con nueva identidad tras ausencia confirmada: admitir.
- Una tarjeta reemplazada por otra en la misma ventana: admitir como instancia nueva.
- Varias plataformas y ventanas: no cruzar identidades.
- Árbol con hijo nulo, excepción, límite de profundidad o subárbol omitido: UNKNOWN, nunca ABSENT.
- Ráfagas A/B/C: superficie visual única y acotada, sin overlays apilados ni cola infinita.
- Aceptación manual: mini-HUB existente, FINALIZAR VIAJE operativo.
- Ningún detector puede abrir UI ni aceptar/rechazar en la app conductora.

## Estado de validación y límites

Esta documentación no afirma que la integración esté implementada. La compuerta central sigue desconectada del flujo real; no corresponde instalar APK ni solicitar pruebas en la calle. La rama autorizada es `fix/hub-simulation-validation`; `main` no debe modificarse ni fusionarse sin autorización expresa.
