# Revisión HUB, filtros de pasajero y lectura por voz — 24/12/2026

## HUB de ofertas
- La tarjeta mantiene un ancho máximo de 336 dp y adapta su ancho al espacio disponible.
- Muestra siempre la información del pasajero que haya sido detectada: calificación y cantidad de viajes.
- Cuando el filtro de estrellas está activo, compara contra `minPassengerRating` y muestra alerta si queda por debajo.
- Cuando el filtro de cantidad de viajes está activo, compara contra `minPassengerTrips` y muestra alerta si queda por debajo.
- Si el filtro está activo pero la plataforma no entregó el dato, muestra `Sin dato` y una advertencia de que no se pudo verificar. No interpreta un dato desconocido como aprobado.
- La evaluación de dominio también persiste la advertencia de dato desconocido para calificación o cantidad de viajes; no depende solamente del renderizado del HUB.
- Las tasas mostradas en la oferta se calculan desde `grossFare` / distancia y `grossFare` / duración. Se identifican como BRUTO; no se presentan las tasas netas de contabilidad como si fueran el valor ofrecido.

## Voz
- Flujo estático trazado: `HubEngine` -> `LiveOfferAssistant.triggerOfferFeedback` -> `VoiceAssistant.speakTripOffer` -> `TextToSpeech.speak`.
- La lectura respeta `audioAlertEnabled`, inicializa el motor TTS y guarda temporalmente la frase si el motor todavía no terminó de inicializar.
- La frase ahora prioriza importe bruto, distancia, duración, bruto por km/h y datos del pasajero.
- Se añadió deduplicación acotada por identidad de oferta (últimas 64) para impedir que una observación repetida vuelva a disparar voz, tono y vibración.
- Si el TTS aún no está inicializado, `stop()` limpia el texto pendiente para que una oferta descartada no se lea después; la alerta del pasajero se verbaliza una sola vez.
- Si los filtros de estrellas o viajes están activos, lee alertas tanto por valores inferiores al mínimo como por datos no disponibles.
- No se anuncia `netProfit` como si fuera una métrica para decidir la oferta.

## Límite de verificación
Esta revisión es estática sobre el código fuente. Se corrigieron los dos huecos detectados: repetición del feedback para una misma oferta y ausencia de advertencia persistida cuando falta metadata de pasajero con el filtro activo. No se confirmó audio real en el Redmi ni se compiló el APK en esta sesión. Antes de dar por validado el comportamiento en campo, probar con el motor TTS instalado/seleccionado, volumen multimedia audible y `audioAlertEnabled` activo; verificar una oferta con pasajero bajo los mínimos, otra sin datos y dos notificaciones repetidas de la misma oferta. La deduplicación es por ID de oferta y tiene memoria acotada.
