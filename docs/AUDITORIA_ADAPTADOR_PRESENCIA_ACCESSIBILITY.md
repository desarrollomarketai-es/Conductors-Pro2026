# Auditoría del adaptador de presencia Accessibility

Fecha: 2026-12-31  
Rama: `fix/hub-simulation-validation`  
Commit auditado: `445551bab3bfff16523558ff0496b9391b5d0605`

## Resultado

El clasificador JVM y el coordinador de presencia están validados como componentes puros, pero **todavía no existe evidencia suficiente para construir un adaptador Android que emita ABSENT de forma segura**. No conectar el coordinador a producción en esta etapa.

## Evidencia observada en `TripOfferAccessibilityService`

1. `extractTargetedOfferText` intenta leer `windows`, después `rootInActiveWindow` y finalmente `event.source`. Estas son fuentes alternativas; el método devuelve texto y paquete, pero no conserva qué ventana produjo el texto ni si la lectura fue completa.
2. `collectNodeTexts` ignora errores de lectura de nodos y continúa. También corta la recursión cuando la profundidad supera 40 y filtra nodos por paquete/ID. Por tanto, texto extraído no equivale a árbol completo.
3. El fallback `event.text`/`contentDescription` se usa cuando el recorrido del árbol no produjo texto. Es evidencia parcial del evento, no un snapshot completo de pantalla.
4. `isDriverOfferStillVisible` recorre `windows` y devuelve `null` si no encuentra ventana fuente, pero devuelve `false` cuando el texto no alcanza el umbral o no coincide con la marca de oferta. Ese `false` no demuestra que la oferta haya desaparecido: puede ser árbol parcial, transición o contenido no accesible. Además, no tiene llamadas en el archivo auditado.
5. El watcher Uber lee `rootInActiveWindow` solo mientras el HUB/overlay se considera visible y se detiene cuando el overlay se oculta. No cubre por sí mismo el período posterior al cierre del HUB.
6. El XML declara `flagRetrieveInteractiveWindows`, `flagIncludeNotImportantViews`, `canRetrieveWindowContent` y `canTakeScreenshot`; esas capacidades declaradas no prueban que cada app entregue un árbol completo y estable.

## Regla de implementación

El adaptador solo podrá producir:

- `VISIBLE`: evidencia positiva de oferta auténtica en una ventana recuperada de la app esperada.
- `ABSENT`: ventana de la app esperada recuperada, árbol demostrado completo y señal positiva explícita de una pantalla no-oferta conocida para esa plataforma.
- `UNKNOWN`: cualquier otro caso, incluidos ventana ausente, paquete diferente, excepción, lectura parcial, árbol vacío, transición, profundidad truncada o falta de una señal explícita.

**Nunca convertir “no encontré palabras de oferta” en ABSENT.** Un `UNKNOWN` debe interrumpir la secuencia de ausencias consecutivas, sin liberar la instancia activa.

## Trabajo requerido antes de conectar producción

1. Definir señales explícitas de pantalla no-oferta por Uber, DiDi y Cabify, respaldadas por ejemplos reales de árboles Accessibility capturados sin automatizar acciones.
2. Instrumentar la lectura de ventanas/nodos para registrar fuente, paquete, ventana, nodos visitados, nodos fallidos, truncamientos y motivo de incompletitud; no registrar datos sensibles del viaje.
3. Crear pruebas del adaptador para ventanas múltiples, overlay encima de app conductora, cambios de foco, árboles parciales, errores de nodo, transiciones y señales contradictorias.
4. Demostrar que cierre/rechazo del HUB mantiene bloqueada la misma instancia mientras la oferta siga visible, y que solo dos ausencias explícitas consecutivas permiten admitir una nueva instancia.
5. Recién después, proponer integración controlada. No modificar el flujo de producción ni `main` hasta contar con evidencia y autorización.

## Estado

- Coordinador JVM: implementado, aislado.
- Clasificador JVM: implementado, aislado.
- Pipeline sintético: implementado.
- CI del commit auditado: Android CI #178, éxito.
- Adaptador Android: pendiente; no debe inferir completitud con los datos actuales.
- Código de producción: sin cambios en esta etapa.
