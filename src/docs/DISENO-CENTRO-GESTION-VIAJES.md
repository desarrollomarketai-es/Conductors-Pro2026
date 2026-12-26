# Diseño — Centro de Gestión de Viajes

**Etapa A: auditoría y diseño técnico**
Documento de trabajo previo a cualquier cambio de código. No modifica la
aplicación. Complementa —no reemplaza— la etapa de supervisión de accesibilidad
(commit `c623f10`) y no la mezcla.

---

## 1. Resumen ejecutivo

La base ya tiene la mayor parte de la infraestructura necesaria:

- modelo unificado de viaje en `trips` (DB v13) con `offerId`, `hubOfferId`,
  `offerState`, `state`, `captureMethod`, `isManual`, `acceptedFare`,
  `actualCollectedFare` y `fareDifference`;
- tabla interna `processed_offers` para idempotencia;
- `HubEngine` + `HubDatabase` + `TripRepository` como única puerta de escritura;
- máquina de estados en `TripStateManager`;
- persistencia del viaje activo y reconstrucción tras reinicio;
- historial en el Escáner y diálogo de carga manual.

Pero hay cuatro brechas que impiden cumplir la especificación:

1. **La estadística cuenta `wasAccepted`, no viajes finalizados.** Hoy un viaje
   aceptado suma como realizado aunque nunca se haya asignado ni terminado.
2. **El estado `state` no se actualiza al aceptar desde la UI.** Varias rutas
   dejan `state = "FINALIZADA"` (valor por defecto de `TripRecord`) aunque el
   viaje solo esté aceptado; otras lo dejan en `MOSTRADA`. El campo existe pero
   no es confiable.
3. **No existe `ASIGNADA` ni `NO_ASIGNADA`**, ni historial de transiciones.
   `TripStateManager` no puede expresar los cuatro casos del documento.
4. **No hay una pantalla central**: el historial está dentro del Escáner, la
   carga manual en un diálogo y el cierre de jornada en otro flujo. No hay
   acciones de "no asignado", "cancelado" ni recuperación de ofertas.

La propuesta es aditiva y no destructiva: conservar los 689 registros, agregar
una tabla de historial de estados, normalizar el estado de las filas existentes
con un backfill explícito y construir el Centro de Gestión sobre el modelo que
ya existe.

---

## 2. Arquitectura actual (verificada en código)

### 2.1 Flujo de detección y persistencia

```
OCR / Accessibility / Notification
        ↓
HubEngine.processObservation / processRawCapture
        ↓  OfferValidator + OfferDeduplicator
HubOffer (state = MOSTRADA)
        ↓
HubDatabase.persistDetectedOffer → TripRepository.saveDetectedOffer
        ↓
trips (misma fila para todo el ciclo)  +  processed_offers
```

Puntos verificados:

- `HubEngine` persiste la oferta **antes** de mostrar el HUD y usa el `id` de la
  fila para aceptar/rechazar/finalizar. No inserta una segunda fila.
- `TripRepository` es la única puerta de escritura de `trips`
  (`docs/E1.5-E1.7-repositorio-y-transacciones.md`).
- `TripIntegrity` concentra las reglas puras y ya protege el importe bruto.

### 2.2 Tabla `trips` (v13)

Columnas relevantes para esta iniciativa:

| Columna | Uso actual | Observación |
|---|---|---|
| `grossFare` | Importe bruto ofrecido | Nunca se debe pisar |
| `actualCollectedFare` | Cobro real confirmado | `null` = no confirmado |
| `fareDifference` | Cobrado − ofrecido | `null` si no hay cobro |
| `offerId` / `hubOfferId` | Identidad de la oferta | Sin índice único en `trips` |
| `offerState` | Estado del ciclo | Legado |
| `state` | Estado del viaje | **Poco confiable hoy** |
| `captureMethod` | ACCESSIBILITY/NOTIFICATION/OCR/MANUAL | OK |
| `isManual` | Carga manual | OK |
| `wasAccepted` | Booleano legado | Es lo que usa Estadísticas |
| `updatedAt` / `syncedAt` | Marcas de tiempo | No hay historial |

### 2.3 Máquina de estados actual

`OfferState`: `DETECTADA`, `MOSTRADA`, `ACEPTADA`, `RECHAZADA`, `EXPIRADA`,
`CANCELADA`, `EN_VIAJE`, `FINALIZADA`, `PENDIENTE_CONFIRMACION`.

`TripStateManager` ya define transiciones, pero:

- no tiene `ASIGNADA` ni `NO_ASIGNADA`;
- `transition()` devuelve el estado anterior en silencio cuando la transición
  no es válida: no hay error ni registro;
- no hay historial de cambios;
- `TripManager.acceptOffer()` crea el viaje directamente en `EN_VIAJE`
  (salta `ACEPTADA` y `ASIGNADA`);
- `TripIntegrity.accepted()` no escribe `state`, solo `offerState`.

### 2.4 Estadísticas actuales

`StatisticsScreen` calcula los viajes del período con:

```kotlin
trips.filter { it.wasAccepted && it.timestamp en el período }
```

Luego suma `grossFare`, `netProfit`, kilómetros y duración de esos registros.
Es decir: **aceptado = realizado**. Es exactamente lo que la especificación pide
corregir (secciones 5 y 6).

El "cierre de jornada" (`daily_shifts`) se suma aparte a las estadísticas. Hoy
puede convivir con viajes detectados del mismo día, con riesgo de doble conteo.

### 2.5 Pantallas actuales

- `OfferScannerScreen`: métricas del día, historial con dos pestañas
  (Aceptados / Sin aceptar), botón "Contado en estadísticas / Marcar como
  realizado" (`wasAccepted`) y "Registrar Viaje Manual".
- `StatisticsScreen`: filtros por período y subfiltros Aceptados/Rechazados.
- No hay pantalla de viajes pendientes de resolución.

---

## 3. Datos reales (copia del dispositivo, 689 filas)

Consulta sobre `/tmp/opencode/field_didi2/app.db` (v13):

| state | offerState | wasAccepted | filas |
|---|---|---|---|
| MOSTRADA | MOSTRADA | 0 | 662 |
| RECHAZADA | RECHAZADA | 0 | 20 |
| MOSTRADA | ACEPTADA | 1 | 7 |

- Total: **689**.
- Plataformas: DiDi 153, Uber 536 (529 con mayúscula "Uber" + 7 "UBER").
- `daily_shifts`: 0.
- **Ninguna fila tiene `state='FINALIZADA'`**, aunque `TripRecord` lo usa como
  valor por defecto. Eso confirma que el campo se escribe de forma
  inconsistente según la ruta.
- Las 7 filas aceptadas tienen `state=MOSTRADA` y `offerState=ACEPTADA`: están
  "aceptadas por el conductor" pero nunca avanzaron a asignada/finalizada.

Consecuencia: migrar sin backfill y empezar a filtrar por `state` contaría 0
viajes realizados (o 689 si se usara el default). El backfill es obligatorio y
debe ser explícito.

---

## 4. Brechas frente a la especificación

| Requisito | Estado actual | Brecha |
|---|---|---|
| Detección confiable Uber/DiDi | Funciona por OCR y accesibilidad | No se toca en esta iniciativa |
| Ofertas superpuestas | No contemplado | Trabajo de Etapa E |
| Identificar plataforma | OK (`platform`) | — |
| Conservar datos originales | OK (`grossFare`, `rawTextSnippet`) | — |
| Aceptar ≠ asignar | No modelado | Faltan estados y fechas |
| Asignar ≠ finalizar | No modelado | Faltan estados y fechas |
| Confirmación manual | `wasAccepted` | No distingue asignación/fin |
| No asignado | No existe | Falta estado y acción |
| Cancelado | Existe en enum | Sin acción de UI ni historial |
| Recuperar oferta reciente | Historial existe | Falta acción "registrar como aceptado" |
| Cargar viaje no detectado | Diálogo existe | Sin estados ni coincidencias |
| Prevención de duplicados | `processed_offers` + dedup 35 s | Falta búsqueda de coincidencia manual |
| Trazabilidad de estados | No existe | Falta tabla de eventos |
| Estadísticas en tiempo real | Flow de Room | Predicado incorrecto |
| Persistencia tras reinicio | Funciona para viaje activo | Faltan estados intermedios |

---

## 5. Modelo de estados propuesto

### 5.1 Estados canónicos

Se conservan los valores existentes y se agregan los que faltan. Para no
renombrar datos históricos, `ACEPTADA` pasa a significar **"aceptada por el
conductor"** y en la UI se muestra como *"Aceptada por vos"*. No se crea un
valor nuevo `ACEPTADA_POR_CONDUCTOR` que obligue a migrar filas.

| Estado | Significado | ¿Cuenta como realizado? |
|---|---|---|
| `DETECTADA` | Oferta capturada, aún sin decisión | No |
| `MOSTRADA` | Alias legado de DETECTADA (se conserva) | No |
| `PENDIENTE_CONFIRMACION` | Oferta cerrada sin decisión clara | No |
| `ACEPTADA` | El conductor confirma que aceptó en Uber/DiDi | No |
| `ASIGNADA` | La plataforma confirmó la asignación | No |
| `EN_VIAJE` | Viaje en curso | No |
| `FINALIZADA` | El conductor confirma que terminó | **Sí** |
| `RECHAZADA` | El conductor rechazó | No |
| `NO_ASIGNADA` | Aceptó pero la plataforma no se lo asignó | No |
| `CANCELADA` | Cancelado por conductor/pasajero/plataforma | No (se cuenta aparte) |
| `EXPIRADA` | Oferta sin respuesta dentro de la política | No |

`wasAccepted` se mantiene sincronizado por compatibilidad:

```
wasAccepted = state in (ACEPTADA, ASIGNADA, EN_VIAJE, FINALIZADA)
```

### 5.2 Transiciones normales

```
DETECTADA / MOSTRADA
    → ACEPTADA | RECHAZADA | EXPIRADA | PENDIENTE_CONFIRMACION

ACEPTADA
    → ASIGNADA | NO_ASIGNADA | CANCELADA | EXPIRADA

ASIGNADA
    → EN_VIAJE | CANCELADA | NO_ASIGNADA

EN_VIAJE
    → FINALIZADA | CANCELADA

FINALIZADA, RECHAZADA, NO_ASIGNADA, CANCELADA, EXPIRADA
    → corrección explícita (ver 5.3)
```

### 5.3 Correcciones con historial

La especificación exige corregir sin borrar historial. Se implementa un segundo
camino:

```kotlin
TripStateManager.transition(from, to)   // estricto, para el flujo normal
TripStateManager.correct(from, to)      // permite corregir desde cualquier estado
```

Toda transición (normal o corrección) pasa por un único punto que:

1. valida la transición;
2. escribe `state`, `updatedAt` y la fecha específica
   (`assignedAt`, `finalizedAt`, `notAssignedAt`, `cancelledAt`);
3. inserta una fila en `trip_state_events`;
4. devuelve `Result` para que la UI pueda mostrar el rechazo.

Nunca se modifica ni se borra un evento anterior.

---

## 6. Cambios de base de datos (migración 13 → 14)

Todo aditivo. No se renombra ni se elimina ninguna columna. No se borra ningún
registro. Se prueba primero sobre una copia de la base real.

### 6.1 Columnas nuevas en `trips`

| Columna | Tipo | Default | Uso |
|---|---|---|---|
| `assignedAt` | INTEGER | 0 | Asignación confirmada |
| `finalizedAt` | INTEGER | 0 | Fin confirmado |
| `notAssignedAt` | INTEGER | 0 | No asignado |
| `cancelledAt` | INTEGER | 0 | Cancelado |
| `stateSource` | TEXT | `''` | DETECCION, HUD, CENTRO, OCR, MIGRACION, CORRECCION |
| `stateUpdatedAt` | INTEGER | 0 | Última transición |
| `needsReview` | INTEGER | 0 | Fila que requiere decisión del conductor |
| `matchedTripId` | INTEGER | 0 | Vínculo con una oferta recuperada |
| `manualMatchConfirmed` | INTEGER | 0 | El conductor confirmó la coincidencia |

Índices nuevos:

- `index_trips_state_updated` sobre `(state, stateUpdatedAt)`;
- `index_trips_finalized` sobre `(finalizedAt)`;
- `index_trips_needs_review` sobre `(needsReview)`.

### 6.2 Tabla nueva `trip_state_events`

```sql
CREATE TABLE trip_state_events (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    tripId INTEGER NOT NULL,
    fromState TEXT NOT NULL,
    toState TEXT NOT NULL,
    changedAt INTEGER NOT NULL,
    source TEXT NOT NULL,
    actor TEXT NOT NULL,
    isManual INTEGER NOT NULL,
    note TEXT NOT NULL
);
CREATE INDEX index_trip_state_events_tripId ON trip_state_events(tripId, changedAt);
```

`actor`: `DRIVER` o `SYSTEM`. `source`: de dónde vino el cambio.
`isManual`: si fue confirmación manual.

### 6.3 Backfill no destructivo

```sql
-- 662 ofertas sin aceptar: quedan como DETECTADA/MOSTRADA (no cuentan).
UPDATE trips SET needsReview = 0, stateUpdatedAt = timestamp
WHERE wasAccepted = 0 AND state IN ('', 'DETECTADA', 'MOSTRADA');

-- 20 rechazadas: se conservan.
UPDATE trips SET state = 'RECHAZADA', stateUpdatedAt = timestamp
WHERE offerState = 'RECHAZADA' AND state NOT IN ('RECHAZADA');

-- 7 aceptadas sin asignación/fin: se reclasifican como ACEPTADA + revisión.
UPDATE trips SET state = 'ACEPTADA', needsReview = 1,
                 stateUpdatedAt = COALESCE(NULLIF(updatedAt, 0), timestamp)
WHERE wasAccepted = 1 AND state NOT IN ('EN_VIAJE', 'FINALIZADA', 'CANCELADA');

-- Una fila de historial inicial por cada viaje.
INSERT INTO trip_state_events (tripId, fromState, toState, changedAt, source, actor, isManual, note)
SELECT id, '', state, timestamp, 'MIGRACION', 'SYSTEM', wasAccepted,
       'Backfill de migracion 13->14'
FROM trips;
```

**Efecto en estadísticas:** las 7 filas aceptadas dejan de contarse como
realizadas porque el nuevo predicado exige `FINALIZADA`. Quedan visibles en
"Pendientes de resolución" para que el conductor confirme si se asignaron o
finalizaron. Es el cambio más sensible y está marcado como decisión abierta
(sección 10).

### 6.4 Rollback

La migración no destruye datos. Antes de aplicarla se copia la base a
`files/backups/pre_migracion_13_14.db`. Si algo falla, se restaura esa copia.
No se usa `fallbackToDestructiveMigration`.

---

## 7. Identidad, duplicados y carga manual

### 7.1 Identidad

- `offerId` de la plataforma si existe; si no, UUID generado al detectar.
- `hubOfferId` espeja el mismo valor para las filas del HUB.
- `processed_offers.offerId` ya es único y sirve de idempotencia.
- Falta un índice único en `trips(offerId)`; **no se agrega ahora** porque hay
  filas históricas con `offerId=''` y podría fallar. Se resuelve con búsqueda
  transaccional en `TripRepository`.

### 7.2 Coincidencia para recuperación manual

Antes de crear un viaje manual o recuperar una oferta, se buscan candidatos:

1. misma plataforma;
2. timestamp dentro de ±15 minutos;
3. importe con tolerancia ±5 %;
4. kilómetros dentro de ±1 km (si existen);
5. origen/destino normalizados (si existen).

Si hay uno o más candidatos, se muestra una lista y el conductor elige:

- **Usar este registro** (actualiza la fila, no inserta);
- **Es otro viaje** (crea uno nuevo y deja `matchedTripId`/nota).

Nunca se fusiona automáticamente.

### 7.3 Carga manual

El formulario actual (`AddManualTripDialog`) se reutiliza, pero:

- agrega selector de estado inicial (`ACEPTADA`, `ASIGNADA`, `FINALIZADA`);
- `isManual = true`, `captureMethod = MANUAL`, `source = CENTRO`;
- si el estado es `FINALIZADA`, pide importe cobrado y calcula diferencia;
- si es `ACEPTADA`/`ASIGNADA`, **no** cuenta como realizado;
- los campos desconocidos quedan vacíos, no se inventan.

---

## 8. Centro de Gestión (diseño de pantalla)

Nueva pantalla `TripManagementScreen`, accesible desde una pestaña principal
"Viajes". No reemplaza al Escáner: lo complementa.

### Sección A — Pendientes de resolución

- Ofertas `ACEPTADA` o `CON `needsReview=1`.
- Acciones: **Confirmar asignación**, **NO ASIGNADO**, **Cancelado**,
  **Finalizar**, **Editar datos**, **Vincular a oferta detectada**.
- Ordenadas por antigüedad; las más recientes primero.

### Sección B — Asignados / en curso

- `ASIGNADA` y `EN_VIAJE`.
- Acciones: **Iniciar**, **Finalizar**, **Cancelar**, **Corregir**.

### Sección C — Historial reciente

- `DETECTADA`, `RECHAZADA`, `NO_ASIGNADA`, `CANCELADA`, `FINALIZADA`,
  `EXPIRADA`.
- Filtros por estado, plataforma y fecha.
- Acción **Recuperar como aceptada** para ofertas recientes.

### Sección D — Carga manual

- Botón destacado **+ CARGAR VIAJE NO DETECTADO**.
- Abre el formulario de 7.3.

### Tarjeta de viaje

Plataforma · importe ofrecido · km · duración · hora · estado (color) ·
método (Detectada/Manual) · campos pendientes · acciones disponibles.

Colores de estado:

| Estado | Color |
|---|---|
| DETECTADA / MOSTRADA | Azul |
| ACEPTADA | Ámbar |
| ASIGNADA | Cian |
| EN_VIAJE | Verde claro |
| FINALIZADA | Verde |
| NO_ASIGNADA | Naranja |
| CANCELADA | Rojo |
| RECHAZADA / EXPIRADA | Gris |

---

## 9. Estadísticas (Etapa D)

Predicados propuestos, todos derivados de `state` y fechas:

| Métrica | Predicado |
|---|---|
| Ofertas detectadas | todas las filas del período |
| Aceptadas por el conductor | `state` en `ACEPTADA/ASIGNADA/EN_VIAJE/FINALIZADA` |
| Asignadas | `state` en `ASIGNADA/EN_VIAJE/FINALIZADA` o `assignedAt > 0` |
| Viajes realizados | `state = FINALIZADA` |
| No asignados | `state = NO_ASIGNADA` |
| Cancelados | `state = CANCELADA` |
| Rechazados | `state = RECHAZADA` |
| Ingreso bruto | `grossFare` de finalizados |
| Cobrado real | `actualCollectedFare` confirmado |
| Diferencia | `fareDifference` confirmada |
| Ganancia neta | cobrado/ofrecido − costos, solo finalizados |

Reglas:

- una oferta detectada no suma;
- una aceptación no suma como realizada;
- un no asignado no suma ingresos;
- un cancelado se muestra separado;
- nunca se cuenta dos veces la misma fila;
- `grossFare` nunca se modifica retrospectivamente.

**Doble conteo con `daily_shifts`:** pendiente de decisión (sección 10). La
opción recomendada es que, para un día con viajes finalizados del HUB, el turno
manual no vuelva a sumar esos importes; se muestran como "turno cargado" y
"viajes del HUB" en columnas separadas, y el total usa una sola fuente.

---

## 10. Decisiones abiertas

1. **Las 7 filas aceptadas del 9-dic.** Opción A (recomendada): pasan a
   `ACEPTADA + needsReview` y dejan de contar como realizadas hasta que el
   conductor confirme. Opción B: se grandfathered como `FINALIZADA` para no
   cambiar el histórico. La A es más fiel a la especificación; la B conserva el
   número histórico.
2. **Navegación.** ¿Nueva pestaña "Viajes" (6 pestañas) o acceso desde el
   Escáner? Recomendada: nueva pestaña, porque la especificación pide una
   pantalla central.
3. **`daily_shifts` vs viajes del HUB.** Cómo evitar el doble conteo (ver 9).
4. **Nombre visible de `ACEPTADA`.** Mostrar "Aceptada por vos" sin renombrar
   el valor almacenado.

---

## 11. Plan de implementación

| Etapa | Entregable | No incluye |
|---|---|---|
| A (este doc) | Auditoría, modelo, migración, pantalla, riesgos | Código |
| B | Migración 13→14, tabla de eventos, repositorio de transiciones, recuperación y carga manual | Detección, OCR |
| C | Máquina de estados consolidada, deduplicación manual, persistencia tras reinicio | Estadísticas |
| D | Estadísticas por estado, separación ofertas/aceptadas/asignadas/finalizadas, tiempo real | Detección |
| E | Pruebas Uber/DiDi, superpuestas, conteo de perdidas/duplicados/falsos positivos | — |

Cada etapa en commits separados. La supervisión de accesibilidad no se toca.

---

## 12. Matriz de pruebas (sección 10 de la especificación)

| # | Prueba | Componente | Verificación |
|---|---|---|---|
| 1 | Oferta rechazada | HubEngine/TripRepository | `state=RECHAZADA`, no suma |
| 2 | Oferta aceptada manual | Centro | `state=ACEPTADA`, no suma como realizada |
| 3 | Aceptada → NO_ASIGNADA | Centro | `state=NO_ASIGNADA`, sin ingresos |
| 4 | Aceptada sin confirmar en HUB | Ofertas recientes | Se recupera la misma fila |
| 5 | Recuperar oferta reciente | Centro | Sin fila nueva, `matchedTripId` |
| 6 | Carga manual no detectada | Formulario | `isManual=1`, `MANUAL` |
| 7 | Varias ofertas consecutivas | Deduplicador | Sin pérdidas ni duplicados |
| 8 | Ofertas superpuestas | Etapa E | Registro de cada una o limitación documentada |
| 9 | Viaje cancelado | Centro | `CANCELADA`, separado |
| 10 | Viaje finalizado | Centro | `FINALIZADA`, suma una vez |
| 11 | Corrección de importe/km | Centro | `grossFare` intacto, evento nuevo |
| 12 | Reinicio con pendientes | HubTripRepository | Estados reconstruidos |
| 13 | Detección duplicada | Deduplicador/`processed_offers` | Una sola fila |
| 14 | Recuperar sin duplicar | Coincidencia manual | No crea segunda fila |
| 15 | Estadísticas inmediatas | Flow Room | Se actualiza sin reiniciar |

Cada prueba se valida en UI, base (`trips`, `processed_offers`,
`trip_state_events`) y estadísticas.

---

## 13. Riesgos y mitigaciones

| Riesgo | Impacto | Mitigación |
|---|---|---|
| `state` inconsistente en datos históricos | Estadísticas erróneas | Backfill explícito + tabla de eventos |
| `TripRecord.state` default `FINALIZADA` | Viajes aceptados contados como hechos | Corregir todas las rutas de escritura antes de Etapa D |
| Las 7 aceptadas cambian el histórico | Diferencia visible | Decisión abierta + revisión en pantalla |
| Doble conteo `daily_shifts` | Ingresos inflados | Regla única por día (sección 9) |
| Duplicados manuales | Viajes repetidos | Búsqueda de coincidencia + confirmación |
| Migración fallida | Pérdida de datos | Copia previa + sin fallback destructivo |
| Ofertas superpuestas no recuperables | Pérdida de ofertas | Carga manual + limitación documentada |
| Mezclar con supervisión | Regresión | Commits y archivos separados |

---

## 14. Criterios de aceptación (mapeo)

1. Pantalla única → sección 8.
2. Recuperar ofertas → secciones 7.2 y 8-A/C.
3. Cargar viajes no detectados → 7.3 y 8-D.
4. NO_ASIGNADO / CANCELADO inmediatos → 5 y 8.
5. Sin duplicados → 7.1 y 7.2.
6. Estados tras reinicio → `TripRepository` + Room.
7. Estadísticas reales → 9.
8. Bruto/cobrado separados → 6.1 y 9.
9. No finalizados no cuentan → 9.
10. Historial conservado → 6.2 y 6.3.

---

## 15. Conclusión

El trabajo no requiere reescribir el HUB: requiere **hacer confiable el estado
del viaje** y **construir la pantalla que faltaba**. La base v13, el repositorio
único y la persistencia ya existen. Lo crítico es la migración no destructiva,
el backfill de las 689 filas y corregir el predicado de estadísticas.
