# Mejora de navegación del mapa — 24/12/2026

## Problema corregido

La actualización de capas del mapa también volvía a ejecutar el encuadre de cámara. Como esa actualización ocurre al cambiar filtros, visibilidad de recorridos/puntos o selección de un viaje, el mapa podía recentrarse y modificar el zoom que el conductor había elegido manualmente.

## Cambio aplicado

- El encuadre automático inicial se realiza cuando aparecen coordenadas reales.
- Una vez encuadrados los datos iniciales, las actualizaciones visuales no vuelven a mover la cámara.
- Si la pantalla arranca sin coordenadas, conserva la posibilidad de encuadrar cuando llegan los primeros puntos reales.
- Los controles manuales de zoom y ubicación siguen disponibles.
- No se modifican ni eliminan viajes, puntos GPS, rutas, filtros ni registros persistidos.

## Verificación

Se verificó que el cambio está aplicado en ambas copias del árbol de código incluidas en el ZIP. No se ejecutó compilación ni pruebas Gradle; quedan para la etapa final acordada.
