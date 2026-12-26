# Etapa de supervisión de accesibilidad

## Problema que resuelve

La app trataba "servicio habilitado en Ajustes" como sinónimo de "servicio
funcionando". En un dispositivo real eso permitió que el servicio estuviera
mudo durante horas mientras la interfaz mostraba todo activo: las ofertas se
seguían detectando por OCR, pero ninguna aceptación se podía confirmar.

Esta etapa separa tres cosas que antes se mezclaban:

1. **Habilitado**: el interruptor maestro de accesibilidad está encendido y el
   componente de la app figura en la lista de servicios habilitados.
2. **Conectado**: existe una instancia viva del servicio.
3. **Recibiendo eventos**: llegó al menos un `AccessibilityEvent` y hay un
   contador por paquete y tipo.

La ausencia de eventos **no** se interpreta como caída. Solo se marca
"desconectado" cuando la instancia del servicio desaparece o el sistema
confirma el unbind.

## Señales que se registran

| Señal | Origen | Qué prueba | Qué NO prueba |
|---|---|---|---|
| `masterEnabled` | `Settings.Secure.ACCESSIBILITY_ENABLED` | Interruptor maestro encendido | Que el componente esté listado |
| `componentListed` | `ENABLED_ACCESSIBILITY_SERVICES` | Componente presente en la lista | Que esté conectado |
| `connected` | `serviceConnected && instance != null` | Servicio realmente conectado | Que lleguen eventos |
| `heartbeatAlive` | `S0_ALIVE` cada 20 s | El objeto del servicio sigue vivo | Que el sistema entregue eventos |
| `lastEventAt` | `onAccessibilityEvent` | Última entrega real del sistema | Que sea una app de conductor |
| `lastDriverEventAt` | eventos de paquetes permitidos | Última entrega de Uber/DiDi/Cabify/etc. | Que la oferta se haya aceptado |
| Contadores | `onAccessibilityEvent` | Eventos por paquete y tipo | Detección OCR |
| `lastPartnerOfferAt` | HUD mostrado (OCR o accesibilidad) | Hay una app de conductor activa | Recepción de eventos de accesibilidad |

### Eventos de traza

- `S0_A11Y_STATE`: foto del estado (habilitado, conectado, heartbeat, última
  actividad, contadores, estado resuelto y anomalía).
- `S0_ALIVE`: heartbeat del servicio cada 20 s.
- `S0_EVENT_RX`: primer evento de cada paquete de conductor y luego como máximo
  uno cada 5 s por paquete, con tipo y contador.
- `S0_SERVICE_LOST`: solo para pérdidas confirmadas (`unbind`, `destroy`,
  `heartbeat_missing`, `interrupt` se registra aparte como estado, no como
  pérdida).

## Matriz de fallos

| Escenario | Señal observable | Estado visual | ¿Es anomalía real? |
|---|---|---|---|
| Accesibilidad apagada | `masterEnabled=false` o `componentListed=false` | Desactivado | No (configuración) |
| Habilitado pero nunca conectó | `settingEnabled=true`, `connected=false`, `everConnected=false` | Habilitado, sin conexión | Sí |
| Se desconectó después de estar conectado | `settingEnabled=true`, `connected=false`, `everConnected=true` | Desconectado | Sí |
| Conectado y sin eventos | `connected=true`, `lastEventAgeMs > 90 s` | Sin actividad reciente | No por sí solo |
| Conectado, sin eventos, pero hay ofertas OCR/HUD | `driverExpected=true` y `lastDriverEventAgeMs > 120 s` | Sin actividad reciente | Sí |
| Proceso congelado / heartbeat perdido | `connected=true`, `heartbeatAge > 60 s` | Sin actividad reciente | Sí |
| Ofertas por OCR sin eventos de accesibilidad | `partnerOffersTotal` sube y `driverEvents` no | Sin actividad reciente | Sí (no confundir OCR con accesibilidad) |
| Sin ofertas y sin eventos | `driverExpected=false` | Sin actividad reciente | No |

## Estados visuales

| Estado | Color | Significado |
|---|---|---|
| Recibiendo eventos | Verde | Conectado y con eventos recientes |
| Sin actividad reciente | Ámbar | Conectado, pero sin eventos recientes; no implica caída |
| Habilitado, sin conexión | Rojo | El sistema lo lista, pero no hay instancia viva |
| Desconectado | Rojo | Estuvo conectado y se perdió la conexión |
| Desactivado | Rojo | No está habilitado en Ajustes |

La tarjeta "SUPERVISIÓN DE ACCESIBILIDAD" muestra además:

- interruptor maestro y componente por separado;
- conexión real;
- heartbeat y su antigüedad;
- último evento de accesibilidad;
- último evento de app de conductor;
- ofertas detectadas por OCR/HUD, etiquetadas explícitamente como **no**
  accesibilidad;
- contadores por app y último tipo de evento.

## Cómo verificar la recuperación

1. Abrir Ajustes → Accesibilidad → Aplicaciones descargadas → Conductores Pro.
2. Confirmar en el sistema:

   ```sh
   adb shell settings get secure accessibility_enabled
   adb shell settings get secure enabled_accessibility_services
   adb shell dumpsys accessibility | grep -E "Enabled services|Bound services"
   ```

   Debe aparecer `1`, el componente de la app y el servicio en `Bound services`.

3. En la app, la tarjeta debe pasar a:
   - Habilitado en Ajustes: Sí
   - Servicio conectado: Sí
   - Heartbeat: OK
4. Con Uber o DiDi en primer plano deben aparecer líneas `S0_EVENT_RX` y crecer
   los contadores por app.
5. Al abrir una oferta debe registrarse `partner_offer_observed` y el estado
   debe seguir en "Recibiendo eventos".
6. Al desactivar el servicio desde Ajustes debe aparecer
   `S0_SERVICE_LOST reason=unbind` (o `destroy`) y el estado "Desconectado".
7. Al volver a activarlo debe aparecer `S0_A11Y_STATE event=connected` y
   reanudarse `S0_ALIVE`.

## Extracción de evidencia

```sh
adb shell run-as com.marketai.conductorespro grep -E \
  "S0_(A11Y_STATE|ALIVE|EVENT_RX|SERVICE_LOST)" files/hub_trace.log
```

## Límites conocidos

- Si muere todo el proceso, el watchdog que corre dentro de la app también
  muere. Al siguiente arranque se registra `previous_session_gap` como
  antecedente, pero no se puede emitir una alerta en pantalla en ese momento.
- Un servicio puede estar habilitado y conectado sin que la app de conductor
  emita eventos; por eso "sin actividad" no se trata como caída.
- La supervisión no confirma aceptaciones ni modifica viajes: solo observa el
  canal de accesibilidad.

## Garantías de no regresión

- No se modifica aceptar, rechazar, el detector OCR, la persistencia de viajes
  ni las estadísticas.
- No se borran ni migran registros: los 689 viajes existentes quedan intactos.
- Los archivos crudos de Etapa 0 (`files/stage0/`) no se alteran.
