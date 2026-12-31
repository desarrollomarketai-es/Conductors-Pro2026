# Segunda revisión: semántica segura de observabilidad de ofertas

Fecha: 2026-12-31  
Rama: `fix/hub-simulation-validation`

## Evidencia confirmada en código

Archivo: `app/src/main/java/com/example/domain/TripOfferAccessibilityService.kt`

La función privada `isDriverOfferStillVisible(driverPkg)`:

1. Lee `windows`; si es null devuelve null.
2. Recorre las ventanas recuperadas y toma sus roots.
3. Solo considera roots cuyo `packageName` coincide exactamente con `driverPkg`.
4. Si no encontró ninguna ventana de ese paquete, devuelve null.
5. Si encontró una ventana, concatena texto y contentDescription del árbol.
6. Devuelve el resultado de `fullText.length >= 8 && AppFilterGuard.hasAuthenticDriverOfferBrand(fullText, driverPkg)`.

La función no tiene referencias de llamada en el archivo y no está conectada al coordinador de presencia.

## Riesgo crítico de clasificación

El punto 6 devuelve `false` cuando la ventana fuente sí existe pero el texto recuperado no alcanza ocho caracteres o no contiene la marca auténtica de oferta.

Eso **no demuestra que la oferta haya desaparecido**. Puede ser:
- árbol parcialmente expuesto;
- ventana transitoria o contenido todavía no cargado;
- nodos no importantes omitidos por la app;
- pantalla de la app fuente que no es una pantalla de oferta;
- texto que no contiene los marcadores esperados aunque la oferta siga visible.

Por lo tanto, el valor booleano actual no es apto para alimentar directamente una transición `ABSENT`. Antes de usarlo hay que separar explícitamente:
- `VISIBLE`: evidencia positiva inequívoca de la oferta activa;
- `ABSENT`: ventana de la app fuente recuperada y examinada con una señal positiva de que la pantalla de oferta ya no está presente;
- `UNKNOWN`: árbol parcial, texto insuficiente, ventana no recuperada, error, paquete inesperado o pantalla no clasificable.

En particular, “no encontré marca de oferta” debe ser `UNKNOWN`, no `ABSENT`.

## Otra observación importante

`processDriverAccessibilitySnapshot` se invoca desde eventos de la app conductora y el extractor prioriza ventanas recuperables, luego root activo del paquete objetivo y finalmente `event.source`. La configuración XML habilita `flagRetrieveInteractiveWindows` y recuperación de contenido. Esto ofrece un canal candidato, pero no prueba que las tres apps expongan árboles completos de forma consistente.

## Decisión técnica

No conectar todavía `isDriverOfferStillVisible` al `OfferPresenceCoordinator`. Su contrato actual es demasiado ambiguo para liberar una oferta bloqueada.

El siguiente paso debe ser crear un clasificador puro, independiente de Android, que reciba evidencias estructuradas (paquete observado, ventana recuperada, integridad del árbol, señales positivas de oferta y señales positivas de pantalla sin oferta) y produzca solo `VISIBLE`, `ABSENT` o `UNKNOWN`. Añadir pruebas de mesa para impedir que una lectura incompleta se interprete como ausencia.

## Seguridad de comportamiento

- Cerrar/rechazar el HUB nunca libera la instancia fuente.
- Pérdida de foco o falta de ventana nunca libera la instancia.
- Excepción o fallo de lectura nunca libera la instancia.
- Texto insuficiente o sin marcadores nunca libera la instancia.
- Solo observaciones clasificadas explícitamente como `ABSENT` pueden incrementar el contador de ausencias.
- No usar viajes reales para validar; las pruebas deben ser sintéticas.
- No modificar código de producción ni `main` hasta demostrar el contrato.
