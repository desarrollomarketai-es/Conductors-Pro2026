# Diagnóstico del ciclo de una oferta

Instrumentación **observacional** añadida en el commit `chore: instrumentar trazabilidad del ciclo de oferta`.
No corrige ninguna regla: solo registra cada etapa para poder correlacionar la oferta que muestra la
plataforma, la que detecta Accessibility, la fila de Room y el HUD.

## Dónde quedan las trazas

- Logcat, tag `HUB_TRACE`.
- Archivo interno `files/hub_trace.log` (rotación simple a 1 MB).

```sh
adb logcat -c
adb logcat -s HUB_TRACE:I > hub_trace_logcat.txt
# Segunda vía, incluye lo ocurrido antes de conectar logcat:
adb shell run-as com.marketai.conductorespro cat files/hub_trace.log > hub_trace_file.txt
```

`run-as` funciona porque el APK es `debug`.

## Formato de cada línea

```
ts=<epoch ms> t=<HH:mm:ss.SSS> stage=<ETAPA> ref=<id de oferta> campo=valor ...
```

`ref` es el `HubOffer.id` cuando ya existe. Antes de eso se usa el hash del texto de pantalla y el paquete.

## Etapas registradas

| Etapa | Significado |
| --- | --- |
| `APP_START`, `SERVICE_CONNECTED` | Arranque del proceso y conexión del servicio de accesibilidad |
| `A11Y_SCAN` | Llegan eventos de ventana/contenido de una app de conductor (máx. 1 cada 400 ms) |
| `A11Y_EXTRACT` | Texto extraído, tamaño, hash, `ms` de recorrido del árbol y edad del evento |
| `A11Y_DISPATCH`, `A11Y_DISPATCH_DONE` | Envío al `HubEngine` y tiempo total; `engineOffer` es el id devuelto |
| `HUB_VALIDATE_REJECT`, `HUB_DEDUP_SUPPRESS` | La oferta se descartó por validación o por deduplicación |
| `HUB_OFFER` | Oferta aceptada por el motor (id, plataforma, importe) |
| `HUB_PERSIST` | Fila real de Room (`rowId`) y `ms` que tardó |
| `HUD_SHOW_POST` | Se va a publicar el HUD en el hilo principal y retraso desde la detección |
| `HUD_ADDED`, `HUD_ERROR`, `HUD_PERMISSION_DENIED` | Resultado real de mostrar el overlay |
| `HUD_TIMEOUT`, `HUD_DISMISS` | El HUD se cerró por cuenta atrás o por llamada explícita |
| `CLICK_RAW` | **Todo** clic de una app de conductor: `pkg/class/text/desc/resId`, `overlay`, oferta del motor y del detector, edad del evento |
| `ACCEPT_CLICK`, `ACCEPT_SCREEN` | Aceptación por clic o detectada por texto de pantalla, con estado del motor antes/después |
| `REJECT_CONFIRMED`, `REJECT_IGNORED`, `REJECT_NONE` | Decisión del detector de X y resultado en el motor |
| `ACCEPT_MATCH` | Qué fila eligió `autoAcceptDetectedTrip` (`memory`, `latest_platform`, `latest_any`, `stub`) |
| `ROOM_ACCEPT` | Fila realmente marcada como aceptada |
| `FINISH_CLICK`, `FINISH_SCREEN`, `HUB_FINISH` | Finalización detectada y si el viaje activo del motor seguía presente |

## Protocolo mínimo de captura

1. Instalar el APK y activar el servicio de accesibilidad.
2. `adb logcat -c` y empezar a capturar `HUB_TRACE`.
3. Por cada plataforma (Uber, DiDi, Cabify), en una misma sesión:
   - esperar una oferta y **no tocarla** hasta anotar la hora en que aparece en pantalla;
   - pulsar la X de la plataforma;
   - esperar la siguiente oferta y aceptarla;
   - finalizar el viaje desde la app nativa;
   - esperar una segunda oferta para comprobar que el HUB ya no cree que hay viaje activo.
4. Repetir al menos 3 ofertas por plataforma, incluyendo dos ofertas consecutivas sin cerrar la app.
5. Exportar también el archivo interno con `run-as`.

## Hipótesis que la captura debe confirmar o descartar

- **X que no rechaza**: si no aparece `CLICK_RAW` al pulsar X, el evento no llega como `TYPE_VIEW_CLICKED`
  (o no llega con paquete de conductor). Si aparece con `overlay=false`, el problema es la puerta
  `LiveOfferAssistant.isOverlayShowing()`. Si aparece y termina en `REJECT_NONE`/`REJECT_IGNORED`,
  el detector no reconoce ese nodo y la traza muestra su `text/desc/resId` real.
- **HUB lento**: comparar `eventAgeMs`, `A11Y_EXTRACT.ms`, `HUB_PERSIST.ms` y el retraso de
  `HUD_SHOW_POST`. El HUD se publica después de escribir en Room, así que una escritura lenta
  retrasa la tarjeta.
- **HUD/HUB desincronizado**: revisar si tras finalizar aparece `FINISH_CLICK`/`FINISH_SCREEN` con
  `engineTripBefore` distinto de `null` y sin un `HUB_FINISH` posterior. Esos cierres nativos avisan
  a `MultiAppTripManager` pero no al `HubEngine`, que puede conservar el viaje activo.

## Hallazgos del diagnóstico en dispositivo (registrados, sin corregir todavía)

Estos problemas ya aparecen en las capturas reales y quedan **abiertos** como tareas de corrección
(fuera del alcance y del commit de la Vía A, que corrigió sólo la interceptación de toque):

1. **Cierre del HUD ≠ rechazo real**: `LiveOfferAssistant.dismissFloatingOverlay` sólo remueve la
   ventana y no informa al motor (`HubEngine`/`OfferRejectionDetector`). Un dismiss no debe usarse como
   decisión de rechazo.
2. **Watcher de ausencia de Uber sin ticks**: en toda la sesión solo hubo `WATCHER_START`/`WATCHER_STOP`
   sin un único `WATCHER_TICK`, por lo que el fallback por desaparición no pudo validarse.
3. **OCR pausa mientras el HUD está visible**: `ScreenCaptureService.startOcrLoop` salta el frame si
   `LiveOfferAssistant.isOverlayShowing()`.
4. **Extracción de accesibilidad en hilo principal**: `onAccessibilityEvent` llama a
   `extractTargetedOfferText` de forma síncrona (`A11Y_EXTRACT.ms` llegó a 5000 ms).
5. **Retrasos de `HUD_SHOW_POST`**: la publicación ocurre después de persistir en Room
   (`HUB_PERSIST.ms` llegó a 1623 ms).
6. **Duplicados de oferta**: dedup por origen/destino que cambia con el OCR
   (`HUB_OFFER` del mismo fare con distinto origen/destino).

## Privacidad

No se registran nombres, teléfonos ni direcciones: solo ids, importes, distancias, duraciones y
etiquetas de los nodos pulsados (recortadas a 120 caracteres). Aun así, revisar el archivo antes de
compartirlo.
