# Auditoría y reparación GPS — 24/12/2026

## Hallazgos y cambios aplicados

1. **No grabar durante la espera de un viaje aceptado.** `ACTIVO` representa un viaje aceptado/asignado que todavía no comenzó. Antes, `TripLocationCoordinator` elegía el primer elemento de `TripLifecycle.activeTrips()`, por lo que podía empezar a registrar GPS mientras el conductor todavía esperaba que la plataforma iniciara el viaje. Ahora solo selecciona un viaje cuyo estado canónico sea `EN_CURSO`.
2. **Mantener vivo el servicio mientras hay un viaje aceptado esperando inicio.** No bastaba con ignorar `ACTIVO`: detener el servicio habría impedido detectar la transición posterior a `EN_CURSO`. Se agregó `WAIT_FOR_TRIP_START_KEEP_NOTIFICATION`. En ese estado el servicio detiene el grabador, conserva la observación de Room y espera la señal pasiva de inicio. Si no queda ningún viaje aceptado ni en curso, sigue deteniéndose normalmente.
3. **Recuperar el último punto al reiniciar el proceso.** El coordinador ahora recupera desde Room el punto GPS más reciente del viaje en curso. Esto evita insertar otra vez exactamente la misma lectura si Android recrea el servicio/proceso y el proveedor repite la última ubicación. Se agregó una consulta DAO ordenada por `recordedAt DESC, id DESC LIMIT 1`; no requiere migración de base de datos.
4. **Aislamiento de rutas.** Cada punto sigue persistiendo con el `tripId` esperado; los callbacks de un grabador anterior se descartan si el servicio ya cambió de viaje. Al finalizar/cambiar el viaje se completa el relleno de coordenadas del anterior antes de asociar puntos al siguiente.

## Pruebas agregadas/ajustadas

- Un viaje `ACTIVO` no inicia grabación hasta pasar a `EN_CURSO`.
- El servicio/coordinador conserva la espera de un viaje aceptado sin grabar puntos.
- En viajes encadenados, DiDi no recibe puntos mientras Uber está en curso; comienza a grabar recién después de la transición de DiDi a `EN_CURSO`.
- Tras recrear el coordinador (simulación de reinicio del proceso), la última lectura persistida no se duplica y una lectura nueva sí se guarda.

## Verificación ejecutada

- Revisión estática de las referencias a `CoordinatorAction`: el nuevo estado de espera está contemplado en el `when` del servicio.
- **No se pudo ejecutar Gradle ni afirmar compilación/tests:** el wrapper requiere descargar Gradle 9.3.1 desde `services.gradle.org`, pero el entorno no tiene conectividad DNS (`UnknownHostException`). La suite debe ejecutarse en un entorno con la distribución disponible.

## Límite funcional que se conserva

La grabación GPS es optativa y requiere consentimiento y permisos. No se inventan coordenadas. Si la plataforma no produce señal de inicio (`EN_CURSO`), el viaje aceptado permanece esperando y no se crea un recorrido ficticio.
