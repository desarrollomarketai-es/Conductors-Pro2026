# Rediseño visual del mapa — 24/12/2026

Se actualizó la presentación de la pantalla real de mapa en Kotlin/Jetpack Compose:

- Paneles con jerarquía visual más clara, fondo azul noche, bordes azul pizarra y radios amplios.
- Filtros reorganizados por período, plataforma, día y horario, con chips de selección de mayor legibilidad.
- Acciones de mapa de calor y geocodificación integradas en una fila consistente.
- Marco del mapa y controles flotantes con mayor contraste y superficies más cuidadas.
- Mayor presencia visual de recorridos históricos seleccionados y del recorrido activo.

No se modificaron los criterios de filtrado, la obtención de coordenadas, el almacenamiento GPS, la selección de viajes ni las reglas que impiden dibujar recorridos GPS inventados. Se conservaron los tags de pruebas y las firmas públicas de los componentes.

No se ejecutó compilación ni pruebas Gradle en esta etapa; quedan para la verificación final del proyecto completo.
