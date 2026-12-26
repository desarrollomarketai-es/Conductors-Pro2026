# Conductores Pro — Reparaciones de auditoría estructural

Fecha: 23/12/2026  
Base: `ConductoresPro_lecturas_ganancias_fifo_reparado_2026-12-23.zip`  
Identidad preservada: `com.marketai.conductorespro`, versionName `1.8.0`, versionCode `70`, Room schema `18`.

## Reparaciones incorporadas

### AUD-CP-01 — Lectura de accesibilidad bloqueante
- El callback `onAccessibilityEvent()` ahora realiza las detecciones rápidas de clic y las exclusiones inmediatas, copia el `AccessibilityEvent` y entrega el recorrido de ventanas/nodos, clasificación y despacho a `serviceScope`.
- Se agregó un `Mutex` para serializar recorridos y un throttle de 90 ms para eventos `TYPE_WINDOW_CONTENT_CHANGED`, evitando lanzar múltiples recorridos pesados simultáneos.
- El detector de rechazo ahora sincroniza sus operaciones porque accesibilidad y watcher pueden consultarlo desde hilos diferentes; `activeRef(platform)` ya no devuelve accidentalmente la referencia de otra plataforma.
- La copia del evento se recicla en `finally`; el evento efímero original no se retiene después del callback.
- Se agregaron trazas de error para el procesamiento diferido.

**Pendiente de validación en dispositivo:** confirmar que la lectura de `windows`/`rootInActiveWindow` desde el dispatcher de fondo funciona correctamente en Android 14 del teléfono de prueba y comparar latencia real. La compilación Android no pudo ejecutarse en este entorno.

### AUD-CP-02 — Aceptación procesada dos veces
- Se eliminó la segunda llamada a `acceptPendingOfferForPlatform()` desde el servicio después de `processObservation()`.
- `processObservation(AcceptanceConfirmed)` es ahora el único propietario de la transición de aceptación.
- La traza ya no reporta un `HubTrip` ficticio como resultado inmediato; identifica que la confirmación queda pendiente de Room/StateFlow.

### AUD-CP-03 — Identidad exacta de oferta al aceptar
- `AcceptanceConfirmed` ahora transporta `offerRef`.
- El detector de clic de aceptación recibe la referencia que el detector de oferta considera visible.
- El motor acepta esa referencia exacta y valida plataforma + ID.
- Si no hay referencia, solo acepta cuando existe exactamente una oferta pendiente de esa plataforma. Con varios candidatos no elige arbitrariamente; deja una traza `HUB_ACCEPT_AMBIGUOUS`.

### AUD-CP-04 — Recuperación de pendientes tras reinicio
- Al iniciar el motor se leen las filas de Room.
- Las filas `DETECTADA` vigentes (TTL de 120 s) se reconstruyen en la cola FIFO y en `pendingOfferRecords`.
- Esas mismas ofertas se siembran en el deduplicador para evitar que la relectura genere duplicados, pero ya no quedan invisibles.
- Las filas `DETECTADA` vencidas se marcan `EXPIRADA`.
- La restauración se ejecuta también después de refrescar el historial.
- Las ofertas no pendientes conservan la ventana de deduplicación histórica de 24 h.

### AUD-CP-05 — Finalización ligada a la identidad del viaje
- `TripCompletionObserved` se resuelve por `tripId` o `offerRef` cuando están disponibles.
- Accesibilidad y OCR enriquecen la observación con la referencia del único viaje activo visible para esa plataforma.
- Si no hay identidad, se prioriza el único viaje `EN_CURSO` de esa plataforma; si no existe, se exige un único candidato `ACTIVO`. Así se conserva la secuencia FIFO de viajes encadenados sin cerrar el siguiente viaje por error.
- `TripRepository.finalizeLatestActiveTrip()` ya no toma el primer candidato a ciegas: prioriza el único `EN_CURSO` y, si no existe, exige un único candidato `ACTIVO`, también para señales genéricas sin plataforma.
- `TripManager.finishActiveTrip()` y el fallback de `finalizeTripFromHub()` dejaron de seleccionar el primer viaje arbitrariamente.
- Las señales `TripStarted` también transmiten `offerRef`/`tripId` y el motor prioriza esa identidad; solo usa FIFO cuando no existe ID.
- `MultiAppTripManager.onTripFinished()` ya no limpia indicadores ni configuración si Room no confirmó una única finalización.

### AUD-CP-06 — Filtro de ganancias consistente en OCR
- `ScreenCaptureService` ahora aplica `isEarningsOrWalletScreen()` antes de buscar una finalización.
- La puerta permite una tarjeta explícita de oferta sobre un fondo con ganancias, pero bloquea resúmenes de dinero que solo contienen km/min del mapa.
- Se agregaron pruebas de regresión para ambos escenarios.

### AUD-CP-07 — Documentación obsoleta
- `docs/AUDITORIA-INDEPENDIENTE-CONDUCTORES-PRO.md` fue marcada explícitamente como histórica y se indica qué afirmaciones ya no describen el código actual.

## Pruebas agregadas/ajustadas
- `HubEndToEndVerificationTest`: una aceptación detectada debe conservar el `offerRef` de la oferta visible.
- `OfferRejectionDetectorTest`: consultar la referencia de Uber no puede devolver la oferta activa de DiDi.
- Se ejecutaron pruebas de humo aisladas para filtro de ganancias y referencia de rechazo (`GUARD_SMOKE_TESTS_OK`, `REJECTION_IDENTITY_SMOKE_OK`).
- `RecoveryContractAndStatsTest`: contrato de identidad de aceptación y finalización.
- `AppFilterGuardTest`: un resumen de ganancias con km/min se bloquea; una oferta explícita sobre un fondo con ganancias sigue permitida.
- Se conserva `TripLifecyclePersistenceTest.testRestartSeedBlocksTheOfferAlreadyPersisted` para comprobar que una oferta pendiente sembrada se deduplica.

## Validación

- Compilación aislada con `kotlinc`: correcta para `AppFilterGuard.kt`, `HubModels.kt`, `OfferTextNormalizer.kt`, `OfferDeduplicator.kt` y `OfferRejectionDetector.kt`.
- Pruebas de humo ejecutadas: `GUARD_SMOKE_TESTS_OK` y `REJECTION_IDENTITY_SMOKE_OK`.
- Diez comprobaciones estáticas de los contratos reparados: todas aprobadas.
- Integridad del ZIP: se verificará después del empaquetado final.
- Compilación Gradle y suite Android: NO ejecutadas. No hay `gradle` instalado ni distribución local Gradle 9.3.1, y el wrapper requiere descargarla desde `services.gradle.org`.
- Pruebas en dispositivo: pendientes. En particular, comprobar la lectura de árboles de accesibilidad en background, aceptación de ofertas consecutivas y finalización con más de un viaje activo en la misma plataforma.

## Riesgos que siguen abiertos

1. El reconocimiento real de pantallas cambia entre versiones de Uber/DiDi/Cabify; hace falta validar con capturas y trazas reales del Redmi 12C.
2. La cola se recupera desde Room, pero la vigencia de 120 s debe confirmarse contra el tiempo real de vida de las tarjetas de oferta de cada app.
3. La identidad nativa de Uber/DiDi/Cabify no siempre está expuesta por Android. Cuando no exista ID externo, el motor evita decisiones ambiguas en vez de adivinar; esto puede requerir confirmación del conductor.
4. La auditoría completa de funciones desconectadas, UI, cálculos, estadísticas, mapas y licencias sigue siendo una etapa separada; este paquete cierra los hallazgos de la primera pasada, no certifica todo el producto.
