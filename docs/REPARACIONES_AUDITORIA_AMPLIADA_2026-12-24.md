# Conductores Pro — Reparaciones de auditoría ampliada

Fecha: 24/12/2026  
Base: `ConductoresPro_reparacion_integral_auditoria_2026-12-23.zip`  
Alcance: corrección de hallazgos AUD-CP-08 a AUD-CP-16 y de inconsistencias relacionadas detectadas al seguir las rutas de métricas y objetivos.

## Decisión comercial que se respeta

- **No se utiliza Google Play Billing ni Google Play para cobrar suscripciones.**
- La contratación corresponde a **MarketAI**, con cobro mediante **Mercado Pago**.
- MarketAI es la autoridad de clientes, pagos y licencias; Conductores Pro consulta el backend.
- Se conserva el período de prueba de 7 días.
- Se conservan los códigos manuales únicamente como mecanismo transitorio/administrativo.
- Endpoint móvil acordado: `/api/v1/mobile/check-license`.
- El servidor debe verificar notificaciones/webhooks de Mercado Pago y activar o renovar la licencia. Esa parte pertenece al backend MarketAI y no se puede validar desde este proyecto Android aislado.

## Reparaciones aplicadas

### AUD-CP-08 — Aceptación histórica adhesiva

- `TripLifecycle.apply()` ya no borra `wasAccepted` cuando un viaje aceptado pasa después a `CANCELADA` o `NO_ASIGNADA`.
- `acceptedFare` también se conserva como evidencia de aceptación.
- Se subió Room de versión 18 a 19 y se agregó `MIGRATION_18_19`.
- La migración recupera aceptación usando estado actual, `acceptedFare`, `assignedAt`, eventos históricos y `processed_offers.acceptedAt`. No marca como aceptadas ofertas que solo fueron detectadas o rechazadas.
- Se añadieron pruebas de regresión para cancelación y no asignación posteriores a la aceptación.

### AUD-CP-09 y AUD-CP-10 — Estadísticas coherentes

- La aceptación histórica se calcula con `wasAccepted` y el estado canónico.
- Los registros manuales siguen contando para viajes completados, ingresos, gastos y kilómetros, pero quedan fuera del denominador de ofertas y de las tasas de aceptación/rechazo.
- Se añadió `completedOffers` para calcular la tasa de finalización sin que los viajes manuales inflen el numerador.
- Una oferta aceptada y luego cancelada conserva su aceptación histórica, pero no genera ingresos pendientes ni realizados.
- Se añadieron pruebas para viajes manuales y ofertas canceladas después de aceptar.

### AUD-CP-11 y AUD-CP-12 — Separación bruto/neto

- `targetHourlyRate` y `targetRatePerKm` siguen siendo mínimos **brutos ofrecidos por las aplicaciones** para evaluar ofertas.
- Se añadió `plannedDailyHours` como dato independiente para la planificación de la meta diaria.
- La planificación compara el ritmo neto realizado con `dailyIncomeGoal / plannedDailyHours`; ya no reutiliza el mínimo bruto por hora.
- `SetDailyGoalDialog` guarda meta diaria y horas planificadas, sin sobrescribir los mínimos brutos configurados.
- El evaluador alternativo `evaluateOfferAgainstGoal()` usa `grossFare / duración`, nunca `profitPerHour` neto.
- El mapa horario compara el resultado neto histórico con el ritmo neto necesario.
- Se corrigió la selección de ingresos diarios para no comparar `totalEarnings` bruto del cierre con neto de viajes.
- El progreso financiero del escáner usa `FinancialGoalManager`, incluyendo el cierre diario si todavía no hay viajes detallados; los viajes manuales completados sí suman al objetivo.
- Se añadieron pruebas de separación bruto/neto.

**Límite del dato de cierre:** el modelo actual `DailyShiftSummary.netProfit` solo descuenta el combustible registrado (`totalEarnings + bonusEarnings - fuelExpense`). Cuando no hay detalle de viajes, la meta refleja ese neto disponible; mantenimiento, impuestos u otros costos no guardados en ese cierre todavía no pueden descontarse desde ese resumen.

### Objetivos financieros y resumen del escáner

- `FinancialGoalManager` ahora calcula progreso diario/semanal en neto: viajes detallados usan cobro confirmado menos costos y suman bonos del cierre; si no hay detalle de viajes, usa el neto del cierre diario.
- El resumen del escáner separa ofertas observadas de viajes completados. Los manuales aportan al objetivo económico, pero no a las tasas del escáner.
- La barra de progreso de la meta usa neto realizado, no importe bruto ofrecido.
- El widget `MiniGoalProgressWidget` quedó conectado al escáner y abre el diálogo de configuración de la meta.
- Se añadieron pruebas para el neto del cierre y para el neto de viajes detallados.

### AUD-CP-15 — Mercado Pago / MarketAI, sin Google Play Billing

- Se reemplazó la pantalla falsa de Google Play por el flujo de cuenta MarketAI y Mercado Pago.
- Se conectó el botón de verificación con el callback existente `onSyncServer` y el guardado del correo.
- La respuesta del servidor puede entregar `checkoutUrl`/`checkout_url`; la app solo conserva enlaces HTTPS de dominios MarketAI o Mercado Pago.
- El botón de pago permanece deshabilitado mientras MarketAI no entregue un enlace real. No se inventa ni se abre un checkout de ejemplo.
- `LicenseManager.openMercadoPagoCheckout()` valida HTTPS y dominio permitido antes de abrirlo.
- Se corrigió la ruta de consulta para `/api/v1/mobile/check-license`, tolerando bases configuradas antiguas terminadas en `/api` o `/api/v1/mobile`.
- Se retiró el flujo antiguo de comprobante por transferencia/WhatsApp. Los códigos manuales permanecen en la pestaña de transición.
- Se actualizaron los textos de onboarding y preguntas frecuentes para reflejar Mercado Pago.

**Pendiente externo:** crear/configurar el checkout real en MarketAI, configurar URL y credenciales, procesar webhooks verificados e idempotentes, y firmar respuestas de licencia. La app Android no debe activar una suscripción por el simple retorno del navegador: la activación depende de la confirmación del servidor.

### AUD-CP-14 y AUD-CP-16 — Código visual desconectado

- Se conectó `MiniGoalProgressWidget` al escáner.
- Se retiró `LiveOcrOverviewCards`, un componente duplicado sin uso; la pantalla actual utiliza `ScannedTripsAnalyticsView`.
- Se eliminó `ServicesStatusScreen`, que solo mostraba interruptores locales ficticios y no controlaba servicios reales. El escáner ya muestra el estado real de permisos y diagnóstico.
- La analítica OCR ahora excluye registros manuales.
- Se corrigió además el botón “Limpiar historial escaneado”: antes llamaba a `clearAllTrips()` y podía borrar viajes manuales y activos. Ahora elimina solo filas escaneadas históricas, preserva viajes manuales, ofertas detectadas pendientes y viajes activos, y limpia sus eventos, puntos GPS, referencias de incidentes y registros procesados asociados.

### AUD-CP-13 — Onboarding

- Se actualizó el texto comercial para Mercado Pago.
- La pantalla de onboarding sigue sin conectarse automáticamente al arranque. Se deja explícitamente pendiente porque activarla ahora podría mostrar el onboarding a instalaciones existentes que nunca registraron la preferencia; hace falta una política de migración/primer inicio antes de cambiar ese comportamiento.

## Validaciones realizadas en este entorno

- La consulta SQL de `MIGRATION_18_19` se ejecutó sobre SQLite de prueba con filas de cancelación, no asignación, rechazo y evento histórico: recuperó las aceptaciones esperadas y no marcó el rechazo.
- La consulta de limpieza del historial escaneado se probó sobre SQLite: elimina solo históricos automáticos y conserva manuales, ofertas detectadas pendientes y viajes activos.
- Se actualizó la prueba de migración Room 16→19 para ejecutar la migración nueva y comprobar que `wasAccepted` se conserva. La comparación exacta de `trip_incidents` se omite si falta el archivo histórico `18.json`, que no está versionado en este proyecto.
- Se revisó sintácticamente por separado el código Kotlin de lógica de negocio; no aparecieron diagnósticos de sintaxis en los archivos que terminaron el análisis.
- Se revisaron referencias para confirmar que el widget de meta quedó conectado y que el componente OCR duplicado y la pantalla de servicios falsa ya no tienen referencias.
- Se verificó que el único uso de `targetHourlyRate` dentro de `StrategyEngine` como configuración se mantiene en el evaluador de ofertas brutas; la planificación diaria usa `plannedDailyHours`.

## Validaciones pendientes

- No se pudo ejecutar Gradle ni la suite Android: el wrapper necesita descargar Gradle 9.3.1 desde `services.gradle.org`, y el entorno no resuelve ese host.
- No se generó APK ni se probó en Redmi 12C.
- No se validó el backend MarketAI, el checkout real ni los webhooks de Mercado Pago.
- No se activó el onboarding al arranque por el riesgo de alterar el primer inicio de instalaciones existentes.

**Estado:** reparaciones de código incorporadas; compilación Android, pruebas completas, backend comercial y prueba en dispositivo siguen pendientes. No declarar esta versión como validada para producción hasta completar esas comprobaciones.

## Continuación de auditoría — retención e integridad referencial

### AUD-CP-17 — Incidentes quedaban vinculados a viajes eliminados por retención

La eliminación manual y la limpieza del historial escaneado desvinculaban los incidentes, pero `deleteTripsOlderThan()` no lo hacía. Ahora limpia `trip_incidents.tripId` para los IDs que la misma transacción elimina, conservando el incidente y su contenido.

### AUD-CP-18 — La retención podía borrar deduplicadores de viajes activos

`processed_offers.deleteOlderThan()` borraba por antigüedad sin considerar si la oferta seguía vinculada a un viaje activo. Ahora conserva esos registros mientras el viaje relacionado permanezca en un estado activo; elimina únicamente huellas antiguas sin viaje activo asociado.

Ambos cambios se ejecutan dentro de la transacción de retención del repositorio. Pendiente: ejecutar pruebas Room/Gradle completas y verificar en dispositivo.

### AUD-CP-19 — Eliminar un viaje individual dejaba una huella de oferta procesada

`deleteTrip()` eliminaba el viaje, eventos y puntos GPS, pero no la fila relacionada de `processed_offers`. Esa huella huérfana podía hacer que el deduplicador siguiera tratando como procesada una oferta cuyo registro el conductor había eliminado. Ahora la eliminación individual limpia también las huellas asociadas dentro de la misma transacción; los incidentes se conservan desvinculados.
