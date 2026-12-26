# Auditoría GPS: continuidad ante pérdida temporal de señal

Fecha: 24-12-2026

## Cambios aplicados

1. **Reintento automático del proveedor**: `TripLocationTrackingService` vuelve a consultar cada 15 segundos si el proveedor de ubicación está disponible. Si Android apaga temporalmente GPS/Red y luego lo restablece, el servicio vuelve a evaluar e iniciar el `RouteRecorder` sin exigir cerrar y abrir Conductores Pro.
2. **No unir zonas sin datos**: `SmartMapStyleProvider.extractRealGpsPolylineSegments` divide una ruta cuando hay más de 120 segundos entre puntos consecutivos. `SmartMapView` dibuja cada tramo por separado; no representa como recorrido real una línea recta atravesando el intervalo sin señal.
3. **Datos conservados**: no se eliminan ni se modifican puntos GPS existentes. Todos siguen asociados al mismo `tripId`, ordenados por hora. Los fragmentos aislados de un solo punto no generan una polilínea ficticia.
4. **Sin interpolación inventada**: no se calculan posiciones durante el corte. El mapa muestra solamente tramos respaldados por puntos GPS reales.
5. **Orden cronológico**: se descartan callbacks que llegan con una marca temporal anterior o igual al último punto guardado. Esto evita que una lectura tardía de GPS/Red se inserte fuera de secuencia.
6. **Pruebas añadidas**: cobertura para dividir tras un corte largo, conservar puntos contiguos, no dibujar un fragmento de un solo punto y descartar lecturas fuera de orden.

## Criterio de segmentación

- Intervalo de hasta 120 segundos: los puntos pueden pertenecer al mismo tramo.
- Intervalo superior a 120 segundos: comienza un tramo nuevo.
- Cada tramo necesita al menos dos puntos para dibujar una línea.
- Los puntos individuales permanecen guardados y disponibles para los marcadores/detalle.

## Validación pendiente

No se ejecutó Gradle porque el entorno de trabajo no pudo resolver `services.gradle.org` (error DNS/`UnknownHostException`). La compilación y los tests instrumentados deberán ejecutarse en la PC del usuario al cerrar las reparaciones, tal como se acordó. La integridad del ZIP se valida por separado.
