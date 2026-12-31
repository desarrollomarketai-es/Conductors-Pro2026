# Auditoría de observabilidad de ofertas fuente — 2026-12-31

## Alcance
Revisión estática de `TripOfferAccessibilityService.kt`, `accessibility_service_config.xml` y del pipeline de captura en el commit `8192476ac540a3b14b0f9f4f3cf21b6e43cfe2be`, rama `fix/hub-simulation-validation`.

No se modifica código de producción ni se toca `main`.

## Resultado de CI
El workflow Android CI #168, intento 2, terminó en `success`. El job `android` completó satisfactoriamente Run unit tests, generación de reportes, Assemble debug APK y Upload debug APK.

## Evidencia encontrada

### 1. La observación por eventos de Accessibility continúa siendo un canal disponible
`onAccessibilityEvent` acepta eventos de todos los paquetes, actualiza `currentForegroundPackage` y, para paquetes de conductor, encola snapshots de `TYPE_WINDOW_CONTENT_CHANGED` y `TYPE_WINDOW_STATE_CHANGED`.

El procesamiento diferido `processDriverAccessibilitySnapshot` extrae texto usando, en este orden:
1. `windows` (ventanas interactivas recuperables), filtrando por el paquete de la app conductora.
2. `rootInActiveWindow`, solo si corresponde al paquete objetivo.
3. `event.source` como fallback.

Por lo tanto, el código ya contiene una vía basada en eventos que puede seguir procesando eventos de la app fuente aunque el HUD sea una ventana superpuesta. Esto no demuestra que cada plataforma entregue eventos suficientes ni que su árbol permanezca accesible en todos los estados; requiere prueba de dispositivo por plataforma.

### 2. El watcher Uber no es una fuente confiable para el ciclo de vida posterior al cierre
`uberOfferWatcher.run()` se detiene inmediatamente cuando `LiveOfferAssistant.isOverlayShowing()` devuelve false (`WATCHER_STOP`, razón `hud_hidden`). Además, `onOfferDismissedFromHub` cancela el Runnable y resetea la oferta activa del detector.

El watcher consulta solamente `rootInActiveWindow` y solo acepta el root si su paquete contiene `uber`. Sus excepciones se silencian con `catch (_: Exception) {}`.

Conclusión: no debe utilizarse este watcher como autoridad de presencia de la oferta fuente después de cerrar el HUB.

### 3. Hay un helper de observabilidad que no está conectado
`isDriverOfferStillVisible(driverPkg)` recorre `windows`, busca una ventana del paquete indicado y clasifica el texto como oferta auténtica. Devuelve:
- `true/false` cuando encuentra una ventana de la app fuente;
- `null` cuando no puede observarla o no encuentra una ventana.

La función no tiene referencias de llamada en el archivo ni en la búsqueda del repositorio. Es importante que `null` no se convierta en ausencia: significa estado desconocido.

### 4. Configuración del servicio
El XML declara:
- `typeAllMask`;
- `flagRetrieveInteractiveWindows`;
- `flagIncludeNotImportantViews`;
- `flagReportViewIds`;
- `canRetrieveWindowContent=true`;
- `canTakeScreenshot=true`.

El servicio también aplica flags en `onServiceConnected`. La configuración habilita recuperación de ventanas/contenido, pero no garantiza que Uber, DiDi o Cabify expongan siempre todos los nodos ni que sus eventos sean completos.

### 5. El pipeline actual no tiene una transición explícita de presencia confirmada
El snapshot de evento puede volver a detectar y despachar una oferta auténtica. El bloqueo `claimOfferScreenKey` dura solo mientras el despacho está en ejecución. La captura posterior depende de PlatformAgents/HubEngine y no de un coordinador persistente de presencia.

No existe aún una conexión entre la evidencia de ventana fuente y `OfferPresenceCoordinator`.

## Contrato de integración propuesto (aún no implementado)

Por plataforma, mantener una instancia fuente activa y separar observabilidad de estado del HUB:

- `SOURCE_VISIBLE(signature, sourceRef?)`: evidencia positiva de ventana fuente con contenido de oferta auténtica.
- `HUB_DISMISSED(sourceRef?)`: solo registra cierre del HUB; no libera la instancia.
- `SOURCE_ABSENT_CONFIRMED`: solo tras observaciones negativas válidas y consecutivas de una ventana de la app fuente que fue efectivamente recuperada y examinada.
- `SOURCE_UNKNOWN`: ventana no recuperable, paquete ajeno, root del overlay, excepción, evento insuficiente o falta de evidencia. No incrementa ausencias.
- `NEW_SOURCE_INSTANCE`: se admite después de ausencia confirmada; puede tener la misma firma de plataforma, origen, destino e importe.

Una ausencia solo es válida si la observación identifica explícitamente una ventana de la plataforma objetivo y su contenido ya no presenta la oferta. La ausencia de una ventana en `windows`, el cambio de foreground, el cierre del HUB o el paso del tiempo no bastan por sí solos.

## Próximas verificaciones antes de tocar producción

1. Añadir pruebas unitarias para el adaptador de observabilidad: visible, ausente válida, desconocido, ventana del HUB, ventana de otra app y pérdida de acceso al árbol.
2. Definir cómo se obtiene una muestra de ausencia válida desde los eventos de cada plataforma sin tratar eventos de contenido no relacionados como prueba de desaparición.
3. Instrumentar logs estructurados de paquete, tipo de evento, IDs de ventana, paquete del root y resultado `VISIBLE/ABSENT/UNKNOWN`, sin guardar texto sensible de viajes.
4. Ejecutar pruebas con ventanas/eventos sintéticos. Luego, si hace falta validación de dispositivo, utilizar pantallas de prueba o material simulado; nunca aceptar un viaje real.
5. Solo después conectar el coordinador a la captura y ejecutar CI completo.

## Estado
- Coordinador JVM: implementado y aislado.
- Tests del coordinador: aprobados en CI #168 (intento 2).
- Adaptador Android de observabilidad: pendiente.
- Integración con captura de producción: pendiente y deliberadamente no iniciada.
- `main`: sin cambios.
