# Auditoría GPS: reinicio del servicio y recuperación de ubicaciones — 24/12/2026

## Alcance
Se revisó la continuidad del seguimiento GPS cuando Android destruye el proceso, cuando el usuario vuelve a abrir Conductores Pro y cuando el proveedor entrega una ubicación almacenada.

## Hallazgo corregido: ubicación almacenada anterior al viaje
`LocationManager` puede entregar una ubicación cuya marca temporal sea anterior al momento de inicio o reanudación del seguimiento. Antes, el coordinador validaba coordenadas, precisión y orden respecto del último punto, pero no la antigüedad absoluta. Una lectura antigua podía quedar guardada como primer punto del recorrido nuevo.

### Cambio
- El servicio entrega al coordinador la hora actual del sistema junto con cada lectura.
- Se descartan lecturas con más de 120 segundos de antigüedad.
- Se descartan lecturas con más de 30 segundos de adelanto respecto del reloj actual.
- Se mantiene la validación existente de coordenadas, precisión, consentimiento, pausa, viaje y orden cronológico.
- Se añadieron pruebas para ubicación almacenada antigua, marca temporal futura y lectura reciente válida.

## Recuperación del servicio
- El servicio devuelve `START_STICKY`; si Android mata el proceso del servicio y decide recrearlo, `onStartCommand` admite `intent == null` y reconstruye el estado desde preferencias y Room.
- Al volver a abrir la app, `MainActivity.onStart()` llama a `resumeRouteRecordingIfNeeded()`, que vuelve a sincronizar el servicio después de cargar los viajes desde Room.
- Los puntos ya guardados permanecen en Room y el coordinador recupera el último punto para evitar insertar de nuevo la misma lectura.

## Límite deliberado de Android
No se agregó un arranque automático de un servicio GPS al reiniciar el teléfono. Android moderno restringe el inicio de servicios foreground de tipo `location` desde receptores de arranque si la app no tiene los permisos de ubicación en segundo plano aplicables. Conductores Pro no solicita `ACCESS_BACKGROUND_LOCATION` para mantener el seguimiento optativo y limitado al servicio autorizado por el usuario. Después de reiniciar el teléfono, el usuario debe abrir Conductores Pro; la app sincroniza el viaje en curso y reanuda el registro si el consentimiento y los permisos siguen vigentes.

## Validación
- Revisión estática de los caminos `START_STICKY`, `onStartCommand(intent == null)`, recuperación Room y re-sincronización desde `MainActivity.onStart()`.
- Se añadieron pruebas unitarias para antigüedad y adelanto de marcas temporales.
- La ejecución de Gradle/tests queda pendiente de la compilación final en el PC del usuario por la restricción DNS del entorno actual.

## Hallazgo adicional corregido: sincronización basada en lista de pantalla
`TripLocationTrackingService.sync()` detenía el servicio si la lista `activeTrips` recibida desde la UI llegaba vacía. Esa lista es una instantánea de pantalla y puede estar momentáneamente desactualizada durante la reconstrucción de `MainActivity`; usarla para detener el GPS podía impedir la recuperación automática aunque Room ya conservara un viaje `EN_CURSO`.

### Cambio
- Con consentimiento y permiso válidos, `sync()` ahora solicita iniciar/sincronizar el servicio sin decidir a partir de la lista recibida.
- El flujo observado por el servicio consulta Room (`getAllTrips()`) y el `TripLocationCoordinator` decide si debe grabar el viaje `EN_CURSO`, esperar un viaje `ACTIVO` o detenerse porque realmente no quedan viajes.
- No se modifica el estado de ningún viaje ni se cambia la asociación de puntos GPS.

### Validación
- Revisión estática del camino `MainActivity.onStart()` → `resumeRouteRecordingIfNeeded()` → `sync()` → `TripLocationTrackingService.ensureObserving()` → Room.
- La compilación y ejecución de pruebas automatizadas siguen pendientes.
