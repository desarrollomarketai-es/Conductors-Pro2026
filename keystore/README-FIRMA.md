# Firma de release — Conductores Pro

Este documento reemplaza a `README-FIRMA.txt` (retirado del índice por contener credenciales).
**No incluye contraseñas, alias ni rutas absolutas.**

## Regla principal

- La clave de subida **se conserva** (no se rota) para mantener la continuidad en Google Play.
- El keystore y sus credenciales **no se versionan**.
- Nunca commitear `*.jks`, `*.keystore`, contraseñas, tokens ni `local.properties`.

## Configuración local

Definir las credenciales en `local.properties` (ignorado por git) o por variables de entorno:

```properties
# local.properties
conductorespro.storeFile=keystore/conductorespro-release.jks
conductorespro.storePassword=...
conductorespro.keyAlias=...
conductorespro.keyPassword=...
```

Variables de entorno equivalentes:

- `CONDUCTORESPRO_STORE_FILE`
- `CONDUCTORESPRO_STORE_PASSWORD`
- `CONDUCTORESPRO_KEY_ALIAS`
- `CONDUCTORESPRO_KEY_PASSWORD`

Las variables de entorno tienen prioridad sobre `local.properties`.
Si falta la configuración, las tareas `assembleRelease`/`bundleRelease` fallan con un mensaje claro.

## Verificación (sin imprimir contraseñas)

```sh
# Hash del archivo
sha256sum keystore/conductorespro-release.jks

# Huellas del certificado
keytool -list -v -keystore keystore/conductorespro-release.jks -alias <alias> -storepass:env CONDUCTORESPRO_STORE_PASSWORD
```

Comparar el SHA-256 del archivo y las huellas SHA-1/SHA-256 del certificado con la copia de respaldo
y con Google Play Console. La copia de respaldo vive fuera del repositorio, en una ubicación local
segura, con permisos `600`.

## Artefactos

Los `*.aab`/`*.apk` de release no deben agregarse al repositorio. Se generan localmente o en CI
confiable y se verifican con:

- APK: `apksigner verify --print-certs`
- AAB: `jarsigner -verify`
