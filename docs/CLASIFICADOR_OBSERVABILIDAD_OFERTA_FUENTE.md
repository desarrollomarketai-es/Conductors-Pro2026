# Clasificador puro de observabilidad de oferta fuente

Fecha: 2026-12-31

Se añadió un clasificador JVM independiente de Android en:
- `app/src/main/java/com/example/hub/detector/SourceOfferVisibilityClassifier.kt`
- `app/src/test/java/com/example/hub/detector/SourceOfferVisibilityClassifierTest.kt`

## Contrato

El adaptador entrega evidencia estructurada:
- paquete esperado y observado;
- ventana fuente recuperada;
- integridad del árbol;
- detección positiva de oferta auténtica;
- detección positiva de pantalla explícitamente no-oferta;
- fallo de lectura.

Resultados:
- `VISIBLE`: señal positiva de oferta auténtica.
- `ABSENT`: ventana de la app fuente recuperada, paquete exacto, árbol completo y señal positiva de pantalla no-oferta.
- `UNKNOWN`: cualquier falta de evidencia, árbol parcial, ventana no recuperada, paquete distinto, fallo o pantalla ambigua.

Si hay señales contradictorias, `VISIBLE` tiene prioridad conservadora.

## Pruebas añadidas

Nueve pruebas cubren visible, ausencia explícita, árbol incompleto, ventana ausente, paquete ajeno, error, falta de señal negativa explícita, señales contradictorias y normalización de mayúsculas.

## Límite deliberado

El clasificador no interpreta texto Android ni inventa qué pantalla es “no-oferta”. La futura capa Android debe aportar esa señal solo cuando tenga evidencia verificable. Hasta entonces, el comportamiento correcto es `UNKNOWN`.

No se conecta al pipeline de producción. No se modifica `main`.
