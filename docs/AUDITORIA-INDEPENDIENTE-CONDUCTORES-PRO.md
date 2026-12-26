# AUDITORÍA INDEPENDIENTE SOBRE EL PROYECTO ORIGINAL — CONDUCTORES PRO

**Fecha:** 2026-12-08  
**Proyecto:** Conductores Pro (`com.marketai.conductorespro`)  
**Ruta real:** `/home/cristian/Documentos/SaasMarketAi/Conductores Pro/Conductores Pro Final/conductores-pro`  
**Rama Git actual:** `arquitectura/e0-e1` (HEAD: `2a0a3b86`)

---

> **AVISO — DOCUMENTO HISTÓRICO (08/12/2026).** Este informe describe una revisión de una versión anterior del proyecto y NO representa el estado del ZIP actual. En particular, sus afirmaciones sobre `HubDatabase` basado en `SharedPreferences`, Room v12 y el pipeline paralelo `LiveOfferAssistant` deben considerarse obsoletas. Para el estado actual consultar `docs/AUDITORIA_ESTRUCTURAL_Y_REPARACIONES_2026-12-23.md` y la implementación vigente (`HubDatabase` adaptado a Room, `AppDatabase` v18).


## 1. Resumen ejecutivo

Conductores Pro cuenta con una base funcional sólida en módulos de negocio (evaluador de rentabilidad, estadísticas, mantenimiento, backup v2 y licencias con MarketAI), pero arrastra una **deuda arquitectónica crítica en el subsistema de captura y visualización del HUB en tiempo real** (`LiveOfferAssistant` + `TripOfferAccessibilityService` + `ScreenCaptureService`).

Durante el desarrollo se introdujo una arquitectura paralela (`com.example.hub.*`) que **coexiste sin reemplazar** al sistema anterior (`FloatingOverlayLayout` / `LiveOfferAssistant`), generando doble estado, parpadeos de ventana y desconexión entre la UI flotante y el motor nuevo.

---

## 2. Estado real del proyecto

- **Últimos commits:**
  - `2a0a3b86` — `feat(conductores-pro): E1.5/E1.7 - repositorio unico de viajes y transacciones`
  - `243bf64c` — `feat(conductores-pro): E1.1/E1.2 - esquema v10 exportado y migracion aditiva v10 a v11`
  - `8b5aeec7` — `docs(conductores-pro): ADRs E0, contrato MarketAI e inventario de binarios; ci: workflow Android`
  - `85b6a797` — `docs(conductores-pro): registrar ejecucion E0.1/E0.2 y decision autoDismissSeconds`
  - `ab73be52` (`v1.6.5-source-snapshot`) — `chore(conductores-pro): checkpoint v1.6.5 (E0.1) - firma externalizada y secretos de firma fuera del indice`
- **Archivos modificados sin commit:** `AppDatabase.kt`, `TripRepository.kt`, `DataBackupManager.kt`, `SettingsScreen.kt`, `AppViewModel.kt`, `file_paths.xml`, `ConductoresPro.apk`, `ConductoresPro.aab`.
- **Archivos sin seguimiento (untracked):** `BackupV2.kt`, `BackupRestoreSection.kt`, `BackupV2Test.kt`, `docs/E1.6-diseno-backup-v2.md`, `com.example.hub.*` (según estado del árbol de trabajo).

---

## 3. Arquitectura y persistencia

- **Room (`AppDatabase.kt`):** Versión `12`, con cadena completa de migraciones aditivas (`MIGRATION_1_2` hasta `MIGRATION_11_12`).
- **Persistencia paralela (`HubDatabase` vs `AppDatabase`):**
  - `com.example.hub.data.HubDatabase` persiste ofertas y viajes en `SharedPreferences` (`conductores_hub_db`) mediante `org.json` y luego espeja en `AppDatabase.tripDao()`.
  - Esto introduce **dos fuentes de verdad** si falla el espejado o si se restaura un backup en `AppDatabase` sin limpiar `SharedPreferences`.

---

## 4. Hallazgos técnicos

### AUD-01 — Coexistencia del HUB viejo y el nuevo (`HubEngine` + `LiveOfferAssistant`)
- **Gravedad:** Crítica | **Clasificación:** Error confirmado
- **Archivo y líneas:** `app/src/main/java/com/example/domain/LiveOfferAssistant.kt` (líneas 260–355) y `app/src/main/java/com/example/hub/engine/HubEngine.kt`.
- **Evidencia:** `LiveOfferAssistant.processRawText` procesa la oferta, la envía a `HubEngine.processRawCapture` y luego sigue invocando `showFloatingOverlay` con `FloatingOverlayLayout` y `countdownRunnable`.
- **Explicación técnica:** El motor nuevo (`HubEngine`) no controla su propia ventana flotante; depende del `WindowManager` y del temporizador del sistema viejo.
- **Consecuencia para el usuario:** Parpadeos, desincronización entre la oferta en pantalla y el HUD, y fallos al cerrar desde la `X` en Uber.
- **Riesgo de datos:** Medio (posible desfase entre estado mostrado y estado persistido).
- **Reproducción:** Recibir una oferta en Uber con Accesibilidad y OCR activos simultáneamente.
- **Corrección recomendada:** Eliminar `FloatingOverlayLayout` / `countdownRunnable` de `LiveOfferAssistant` y conectar un único `OverlayManager` directamente a los `StateFlow` de `HubEngine`.

### AUD-02 — Cierre por botón `X` en Uber no garantizado cuando el nodo carece de texto/ID
- **Gravedad:** Alta | **Clasificación:** Riesgo demostrado
- **Archivo y líneas:** `app/src/main/java/com/example/domain/TripOfferAccessibilityService.kt` (líneas 89–160).
- **Evidencia:** `isRejectClick` depende de `text`, `contentDescription` o `viewIdResourceName` coincidentes con palabras clave.
- **Explicación técnica:** Si Uber renderiza el botón `X` como `ImageView` sin etiqueta accesible ni ID legible, `TYPE_VIEW_CLICKED` no dispara `rejectCurrentOffer()`.
- **Consecuencia para el usuario:** El HUD permanece abierto tras rechazar la oferta en Uber.
- **Corrección recomendada:** Implementar verificación diferida (~250ms) sobre `rootInActiveWindow` tras `TYPE_VIEW_CLICKED` para confirmar si la tarjeta de oferta sigue en pantalla.

### AUD-03 — Doble fuente de verdad entre `HubDatabase` (`SharedPreferences`) y `AppDatabase` (Room)
- **Gravedad:** Alta | **Clasificación:** Riesgo demostrado
- **Archivo y líneas:** `app/src/main/java/com/example/hub/data/HubPersistence.kt` (líneas 18–110).
- **Evidencia:** `HubDatabase` guarda ofertas, viaje activo y viajes completados en `SharedPreferences` y luego llama a `mirrorTripToAppDatabase`.
- **Consecuencia para el usuario:** Un restore de Backup V2 en Room no actualiza `HubDatabase` en `SharedPreferences`, pudiendo mostrar historial contradictorio.
- **Corrección recomendada:** Migrar el almacenamiento de `HubOffer` y `HubTrip` a entidades Room dentro de `AppDatabase`.

---

## 5. Hallazgos funcionales

- **Viajes e importes brutos:** `HubModels.kt` y `TripManager.kt` conservan `offeredGrossFare`, `acceptedGrossFare`, `actualCollectedFare` y `fareDifference` sin descontar gastos operativos.
- **Viajes manuales:** `TripManager.registerManualTrip` está implementado con `CaptureMethod.MANUAL` y chequeo anti-duplicados, pero **no está expuesto en la UI principal** (`Funcionalidad incompleta`).
- **MiniHUB flotante:** `MiniHubController.kt` gestiona el estado (`isVisible`, `isMinimized`), pero falta su vista `WindowManager` independiente conectada a `HubEngine.activeTrip` (`Funcionalidad incompleta`).

---

## 6. Riesgos para los datos

- **Pérdida de sincronía en Backup/Restore:** Si se restaura `AppDatabase` con modo *Reemplazar*, `conductores_hub_db` en `SharedPreferences` conserva datos previos si no se limpia explícitamente.
- **Test unitario fallido en suite previa:** En la ejecución previa de `TripOfferOcrParserTest > testHistoryRetentionConfigDefaultsAndBounds` (`TripOfferOcrParserTest.kt:425`) se registró un fallo de aserción en valores por defecto de retención de historial.

---

## 7. Seguridad y privacidad

- **Permisos sensibles:** `AccessibilityService` y `MediaProjection` (`ScreenCaptureService`) procesan texto de pantalla localmente sin enviarlo a servidores externos.
- **Firmas y secretos:** El checkpoint `v1.6.5` (`ab73be52`) externalizó las claves de firma fuera del índice Git.

---

## 8. Backup y restauración

- **Diseño:** Documentado en `docs/E1.6-diseno-backup-v2.md`.
- **Implementación:** `BackupV2.kt` y `BackupRestoreSection.kt` presentes.
- **Verificación ejecutada:** `./gradlew testDebugUnitTest --tests "com.example.BackupV2Test"` finalizó con `BUILD SUCCESSFUL`.

---

## 9. Pruebas y cobertura

- **`BackupV2Test`:** `BUILD SUCCESSFUL` (ejecutado en esta auditoría).
- **`HubArchitectureTest`:** Cubre detectores, validador, deduplicador y máquina de estados en memoria, pero **no** cubre `WindowManager` ni reinicio real de proceso.
- **Pruebas instrumentadas en dispositivo:** Pendientes para el ciclo completo de `MiniHubController` y `HubEngine`.

---

## 10. Problemas introducidos durante el desarrollo

1. **Cierre prematuro del HUD al segundo:** Al agregar `dismissFloatingOverlay()` sobre `TYPE_WINDOW_CONTENT_CHANGED` y sobre `ScreenCaptureService` (`!hasAuthenticDriverOfferBrand`), eventos parciales de Uber cerraron el HUD inmediatamente tras abrirse.
2. **Bloqueo por `dismissEpoch`:** La protección anti-race `dismissEpoch` canceló ofertas reales nuevas mientras se procesaban en segundo plano (`"Oferta descartada mientras se procesaba; omitiendo apertura de HUD"`).
3. **Reconstrucción parcial del HUB:** Se creó `com.example.hub.*` sin retirar `FloatingOverlayLayout` ni `LiveOfferAssistant.showFloatingOverlay`, manteniendo el problema de raíz.

---

## 11. Decisiones que necesitan revisión

- **Mantener `SharedPreferences` en `HubDatabase`:** Debe reemplazarse por tablas Room en `AppDatabase` para garantizar transacciones ACID y compatibilidad total con Backup V2.
- **Dependencia de `LiveOfferAssistant` para mostrar UI:** Debe eliminarse por completo para que `HubEngine` sea el único dueño del ciclo de vida del overlay.

---

## 12. Matriz de gravedad y prioridades

| ID | Gravedad | Tipo | Prioridad |
| :--- | :--- | :--- | :---: |
| AUD-01 | Crítica | Error confirmado | P0 |
| AUD-02 | Alta | Riesgo demostrado | P1 |
| AUD-03 | Alta | Riesgo demostrado | P1 |
| Viaje Manual en UI | Media | Funcionalidad incompleta | P2 |
| Vista flotante MiniHUB | Media | Funcionalidad incompleta | P2 |

---

## 13. Plan recomendado de correcciones

1. **P0:** Desacoplar y eliminar `FloatingOverlayLayout` / `LiveOfferAssistant.showFloatingOverlay`; conectar un `HubOverlayService` único a `HubEngine.currentOffer` y `HubEngine.activeTrip`.
2. **P1:** Migrar `HubDatabase` a entidades Room dentro de `AppDatabase` e incluirlas en `BackupV2`.
3. **P1:** Implementar detección de cierre en `TripOfferAccessibilityService` verificando `rootInActiveWindow` 250ms después de `TYPE_VIEW_CLICKED`.
4. **P2:** Exponer el formulario de **Viaje Manual** en el HUB principal y la vista flotante de `MiniHubController`.

---

## 14. Conclusión sobre la preparación técnica del proyecto

El proyecto **no está listo para publicación definitiva en Google Play** en lo que respecta al nuevo HUB hasta resolver `AUD-01` (eliminación total del overlay viejo) y `AUD-03` (unificación de persistencia en Room). Los módulos de cálculo, estadísticas, licencias MarketAI y Backup V2 sí presentan una base estable.

---

## Limitaciones de la auditoría

- Por restricción explícita de solo lectura, no se realizaron modificaciones de código ni pruebas instrumentadas en dispositivo físico durante esta auditoría.
- No se ejecutó la suite completa de UI/Compose ni pruebas de reinicio de dispositivo en vivo; las conclusiones sobre `WindowManager` y `AccessibilityService` se basan en análisis estático del código fuente y logs previos de la sesión.
