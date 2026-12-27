# Consolidación de estructura — 26/12/2026

## Fuente oficial

La única raíz válida del proyecto Android es la raíz del repositorio:
- `settings.gradle.kts` incluye el módulo `:app`.
- `./gradlew testDebugUnitTest` y `./gradlew assembleDebug` se ejecutan desde la raíz.
- GitHub Actions publica reportes y APK desde `app/build/`.

## Auditoría de la copia anidada

Antes de retirar `src/` se compararon los árboles versionados:
- Los 192 archivos de `src/app/` tenían correspondencia en `app/`.
- 188 archivos eran idénticos.
- En los cuatro restantes se conservó la versión de la raíz, que contiene cambios posteriores: deduplicación del feedback de ofertas, validaciones más estrictas de datos de pasajeros, cambios del seguimiento GPS y mejoras de información del pasajero en el HUB.
- Los 34 documentos de `src/docs/` ya estaban en `docs/`; 33 eran idénticos y el documento restante de la raíz incluía una ampliación posterior.
- Los dos scripts de `src/tools/` ya existían idénticos en `tools/`.
- Los archivos Gradle, wrapper, README, metadata y reglas ignore de la copia anidada tenían equivalentes idénticos en la raíz.

El único archivo sin equivalente en la raíz era `src/keystore/README-FIRMA.md`; se conservó como `keystore/README-FIRMA.md`.

## Resultado

Se retira la estructura Gradle duplicada `src/`. No se reemplazó ningún archivo de la aplicación principal ni se modificó lógica funcional. La carpeta `app/` de la raíz queda como única fuente de código compilable.

## Validación pendiente

La consolidación estructural no corrige por sí misma el fallo de la prueba `Phase2GpsRaceTest.lateRoomEmissionWithZeroActiveTrips_transitionsCleanlyToWaitingTrip`. El CI previo continúa registrado como fallido; deben volver a ejecutarse pruebas y compilación después de este commit.
