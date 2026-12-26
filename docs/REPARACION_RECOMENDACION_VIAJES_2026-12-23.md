# Corrección de la recomendación de viajes — 23/12/2026

## Regla funcional correcta
La recomendación de aceptar/rechazar utiliza exclusivamente el importe bruto ofrecido por la plataforma dividido por los kilómetros y el tiempo estimados. Se compara contra los mínimos de pago por km y por hora configurados por el conductor.

No se descuentan combustible, mantenimiento, impuestos ni otros costos al evaluar una oferta. Esos costos se calculan por separado para la contabilidad del viaje y el cierre económico del día.

## Cambios
- `ProfitCalculator`: los ratios de decisión usan `grossFare / distance` y `grossFare / hours`.
- `profitPerKm`, `profitPerHour`, `netProfit` y los costos conservan su función contable para historial, estadísticas y resultados económicos.
- Se corrigieron las etiquetas de configuración para indicar que los mínimos son importes ofrecidos por la app, no metas netas.
- Se sustituyó la prueba incorrecta de objetivos netos por pruebas que verifican el criterio bruto.

## Verificación
ZIP íntegro comprobado. La compilación Gradle/JUnit no se ejecutó en este entorno; no se declara como validada.
