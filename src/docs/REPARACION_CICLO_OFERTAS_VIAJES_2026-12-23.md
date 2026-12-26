# Reparación del ciclo de ofertas y viajes — 23/12/2026

## Cambios aplicados en `HubEngine`

1. **Aceptación dirigida por ID:** si una acción llega con un identificador explícito, ya no puede caer por error en `_currentOffer` y aceptar otra oferta distinta. Solo se admite la oferta identificada y todavía detectada.
2. **Doble aceptación protegida:** se reserva el ID mientras Room procesa la operación. Dos pulsaciones/eventos simultáneos no pueden crear dos aceptaciones de la misma oferta.
3. **Rechazo protegido:** se reserva el ID durante la persistencia y no se procesa una segunda decisión concurrente sobre esa oferta.
4. **Fallo de persistencia recuperable:** aceptación o rechazo retiran la oferta de la cola visual de inmediato, pero si Room falla, la oferta se restaura como `DETECTADA` para que no desaparezca silenciosamente.
5. **Watcher de Uber:** la confirmación de aceptación ahora detiene el watcher después de que Room confirma el cambio, no antes.
6. **Finalización idempotente respecto del estado activo:** el HUB solo intenta finalizar la fila que todavía está activa y usa una transición normal (sin `allowCorrection`). Si no existe o la transición falla, no libera indicadores ni registra falsamente un fin exitoso.
7. **Aislamiento por viaje:** al sincronizar los indicadores tras aceptar, solo se busca la fila correspondiente al ID de esa oferta; se eliminó el fallback que podía tomar por error otro viaje activo de otra plataforma.

## Reglas funcionales conservadas

- La detección es pasiva; Conductores Pro no acepta ni rechaza dentro de Uber/DiDi/Cabify.
- La aceptación y el rechazo confirmados en Conductores Pro actualizan la misma fila Room de la oferta detectada.
- La transición a `EN_CURSO` sigue siendo pasiva y FIFO por plataforma.
- La finalización del mini-HUB solo cierra el viaje correspondiente; el mini-HUB no debe permitir perder el registro al ocultarse.
- El importe de oferta continúa siendo bruto; los costos quedan separados para la contabilidad.

## Validación realizada

- Revisión estática de los bloques modificados y balance de delimitadores Kotlin: correcta.
- Se intentó ejecutar `bash gradlew testDebugUnitTest --offline`; el wrapper no pudo arrancar porque necesita descargar Gradle 9.3.1 y el entorno no pudo resolver `services.gradle.org` (`UnknownHostException`).
- Por lo tanto, **no se declara compilación ni suite de pruebas aprobada**. Falta ejecutar pruebas Gradle y validar el flujo real en Android.
