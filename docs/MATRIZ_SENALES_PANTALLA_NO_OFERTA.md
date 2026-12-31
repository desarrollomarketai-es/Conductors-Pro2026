# Matriz de señales candidatas para presencia de ofertas

Fecha: 2026-12-31  
Rama: `fix/hub-simulation-validation`

## Alcance

Esta matriz identifica señales que ya existen en `AppFilterGuard` y que pueden ayudar a distinguir una oferta de pantallas de espera o de ganancias. **No certifica que sean suficientes para declarar ABSENT**. La clasificación definitiva depende además de demostrar que el árbol de la ventana de origen está completo y pertenece al paquete esperado.

## Plataformas autorizadas identificadas en el código

| Plataforma | Paquetes explícitos encontrados |
|---|---|
| Uber | `com.ubercab.driver` |
| DiDi | `com.didiglobal.driver`, `com.sdu.didi.gui`, `com.didichuxing.driver` |
| Cabify | `com.cabify.driver` |

La lista global también contiene otras plataformas, pero esta etapa se limita a Uber, DiDi y Cabify.

## Señales existentes que pueden identificar pantallas no-oferta

### Grupo A: saldo y ganancias

La función `isEarningsOrWalletScreen` reconoce marcadores como:
- `ganancias de hoy`, `ganancias del día`, `ganancias de la semana`
- `resumen de ganancias`, `mis ganancias`, `ingresos de hoy`
- `saldo actual`, `saldo disponible`, `tu saldo`, `billetera`, `carteira`
- `wallet`, `earnings summary`, `today's earnings`, `weekly earnings`, `payout`

Actualmente exige además un valor monetario y protege los casos en que coexiste una acción explícita de oferta. Es una buena señal candidata para pantalla de ganancias, pero no se debe usar una coincidencia aislada como ABSENT.

### Grupo B: estado de espera / mapa sin oferta

En `hasAuthenticDriverOfferBrand` se consideran señales negativas, entre otras:
- `estás en línea`, `en línea`, `estás conectado`
- `você está online`
- `buscando viajes`, `buscando corridas`, `buscando solicitudes`
- `sin conexión`, `desconectado`, `conectar`, `conectarse`
- `preferencias de viaje`, `configuración de servicios`

Estas señales pueden aparecer en el mapa de espera, pero no identifican de forma única una pantalla completa: pueden coexistir con elementos residuales, overlays o textos de otras regiones de la app.

### Grupo C: actividad del viaje

El código también reconoce señales de viaje en curso y de finalización mediante detectores de captura. Son estados distintos de una oferta entrante, pero no se debe inferir ABSENT a partir de su ausencia. Hace falta una señal positiva de estado y evidencia completa de ventana.

## Criterio conservador por plataforma

| Plataforma | Candidato de pantalla no-oferta | Estado actual |
|---|---|---|
| Uber | Panel de ganancias/saldo o mapa en espera con señal explícita | Candidato compartido; falta validar árbol completo y muestras reales |
| DiDi | Panel de ganancias/saldo o pantalla de búsqueda/espera | Candidato compartido; falta validar textos propios de DiDi y muestras reales |
| Cabify | Panel de ganancias/saldo o pantalla de disponibilidad/espera | Candidato compartido; falta validar textos propios de Cabify y muestras reales |

No se inventan cadenas exclusivas de DiDi o Cabify: el código inspeccionado no proporciona todavía una taxonomía específica y comprobada para ellas.

## Requisitos para convertir una señal candidata en ABSENT

Deben cumplirse simultáneamente:
1. La ventana fue recuperada y su paquete coincide exactamente con la plataforma activa.
2. La lectura no tuvo errores ni nodos omitidos conocidos.
3. El recorrido no fue truncado por profundidad, límites o interrupciones.
4. El texto corresponde a una pantalla no-oferta reconocida, no solo a la ausencia de marcadores de oferta.
5. No hay evidencia positiva contradictoria de oferta.
6. La señal se observa en dos snapshots completos consecutivos. Un UNKNOWN entre ambos reinicia la secuencia.

Cualquier incumplimiento produce UNKNOWN. El clasificador no debe emitir ABSENT por texto vacío, por falta de marca de oferta, por cambio de foco, por ventana no encontrada ni por timeout.

## Próxima evidencia necesaria

Capturar, sin aceptar ni rechazar viajes reales:
- Árboles de pantallas de espera, ganancias y mapa sin oferta de cada app.
- Árboles sintéticos incompletos y con errores para probar UNKNOWN.
- Árbol de una oferta visible y de la misma pantalla con overlay de Conductores Pro encima.
- Cambios de ventana y transiciones entre oferta y pantalla no-oferta.

Las capturas deben evitar nombres, direcciones, teléfonos, importes reales y cualquier dato personal. Se pueden usar datos redactados o fixtures sintéticos.

## Decisión

No conectar el coordinador a `TripOfferAccessibilityService` todavía. Las señales actuales sirven para orientar fixtures y pruebas, pero no demuestran completitud de Accessibility ni justifican una liberación automática de la oferta.
