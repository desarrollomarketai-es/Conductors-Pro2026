# Reparación de lecturas de ganancias Uber y continuidad FIFO

Fecha: 23/12/2026

## 1. Problema encontrado

La protección anterior contra pantallas de ganancias existía, pero `AppFilterGuard.hasAuthenticDriverOfferBrand()` también consideraba que encontrar métricas `km` y `min` era suficiente para inferir una oferta activa. En Uber, el panel de ganancias puede convivir con textos del mapa que contienen distancias y tiempos. Esa combinación podía dejar pasar el resumen económico como si fuera una oferta.

Además, el extractor de tarifa no cubría de forma explícita variantes como `Ganancias de hoy $X` y `Saldo actual $X` cuando aparecían junto a una tarjeta real.

## 2. Cambios aplicados

- Se agregó `AppFilterGuard.isEarningsOrWalletScreen()` para reconocer paneles de ganancias, saldo, billetera y pagos.
- Las métricas de mapa (`km`/`min`) ya no anulan por sí solas una señal de ganancias.
- Una tarjeta de oferta explícita puede seguir procesándose aunque el fondo de Uber muestre un resumen; se reconocen acciones y marcadores concretos como `Toca para aceptar`, `Aceptar por`, `Oferta del pasajero` y `Solicitud de viaje`.
- El servicio de accesibilidad descarta los paneles de ganancias antes de evaluar finalización, aceptación pasiva o despacho de ofertas.
- El watcher de Uber aplica el mismo filtro para que el panel de ganancias no se convierta en una señal de oferta ni de viaje en curso.
- El extractor de tarifa elimina expresamente importes asociados a `Ganancias de hoy`, `Saldo actual/disponible` y otros totales diarios/semanales.

## 3. Continuidad FIFO

La cola de viajes activos ya se ordenaba por `assignedAt` ascendente, con `id` ascendente como desempate; el viaje `EN_CURSO` conserva prioridad sobre los asignados `ACTIVO`. Se mantuvo esa regla.

Se corrigió un caso adicional: si Room falla al persistir una aceptación o un rechazo, la oferta vuelve ahora a su posición original en la cola. Antes se reinsertaba al final, lo que podía alterar el orden FIFO después de un fallo transitorio.

## 4. Pruebas incorporadas

- Panel de ganancias de Uber con importe acumulado, saldo, km y minutos: debe rechazarse como oferta.
- Tarjeta Uber real con acción explícita, aunque el fondo muestre ganancias/saldo: debe conservarse y extraer el importe de la tarjeta, no el total acumulado.
- Se conserva la prueba existente de cola FIFO de viajes activos y promoción del siguiente viaje sin auto-iniciarlo.

## 5. Validación ejecutada

- Compilación aislada de `AppFilterGuard.kt` con `kotlinc`: correcta.
- Pruebas de humo del filtro de ganancias y de la tarjeta explícita: `GUARD_SMOKE_TESTS_OK`.
- La suite Gradle completa no pudo ejecutarse: el entorno no pudo descargar Gradle 9.3.1 desde `services.gradle.org` (`UnknownHostException`). Por lo tanto, no se declara compilación Android ni suite completa aprobada.
