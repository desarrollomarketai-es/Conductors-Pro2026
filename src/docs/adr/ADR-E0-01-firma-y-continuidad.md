# ADR-E0-01 — Firma y continuidad de Play

- **Estado:** aceptado (parcial; falta confirmar datos de Play Console, G-1).
- **Fecha:** 2026-12-07.
- **Contexto:** E0.1/E0.2 del `docs/PLAN-E0-E1.md`.

## Contexto

Conductores Pro se distribuye por Google Play. Para poder publicar actualizaciones sin perder
continuidad, la app debe seguir firmada con la **misma upload key** y el mismo `applicationId`.
La clave estaba versionada en el repositorio junto con su contraseña, lo que exponía la firma.

## Decisión

1. **Conservar la upload key actual, sin rotación.**
   - Keystore: `keystore/conductorespro-release.jks`.
   - Alias: `conductorespro`.
   - Esquemas: v1, v2 y v3 habilitados.
2. **No cambiar la identidad de Play.**
   - `applicationId`: `com.marketai.conductorespro`.
   - `namespace`: `com.example`.
   - `minSdk 26`, `targetSdk 36`, `compileSdk 36`.
   - `versionName` actual: `1.6.5`.
3. **Externalizar la configuración de firma.**
   - `app/build.gradle.kts` lee la firma desde variables de entorno o `local.properties`
     (`CONDUCTORESPRO_STORE_FILE`, `CONDUCTORESPRO_STORE_PASSWORD`, `CONDUCTORESPRO_KEY_ALIAS`,
     `CONDUCTORESPRO_KEY_PASSWORD`).
   - Si faltan credenciales, `assembleRelease`/`bundleRelease` fallan con mensaje claro.
4. **Sacar el material de firma del repositorio.**
   - JKS y `README-FIRMA.txt` retirados del índice con `git rm --cached` (copias locales intactas).
   - `keystore/README-FIRMA.md` documenta la configuración **sin valores**.
5. **Backup de la firma fuera del repositorio.**
   - Ubicación: `~/Documentos/Respaldo-ConductoresPro-Firma/conductorespro-release.jks`.
   - Permisos `600` en original y copia.
6. **El próximo `versionCode` = publicado + 1.** No se asume el `65` actual.

## Huellas del certificado (completas)

- **SHA-256:** `FF:F1:BE:F4:0E:3D:4E:17:CB:B3:E5:57:67:2B:41:93:AF:76:F1:CE:1A:9F:C6:A7:62:20:09:5F:BE:51:25:D9`
- **SHA-1:** `48:52:61:E4:6B:0A:9D:6B:23:77:98:BC:E6:C4:EE:1A:49:03:FF:68`

## Hash del archivo JKS

- **SHA-256 del archivo:** `f09647e58402723a1c36a952a0a50d4b9a9d8c724d92094a1066c0f728e3dee6`
- Original y copia de respaldo coinciden; ambas con permisos `600`.

## Evidencia de verificación

- `assembleRelease` → `BUILD SUCCESSFUL`.
- APK: `apksigner verify --print-certs` → certificado `FF:F1:BE:F4…25:D9`.
- AAB: `jarsigner -verify` → `jar verified.`; `keytool -printcert -jarfile` con el mismo certificado.
- Commit de checkpoint: `ab73be52`; tag local `v1.6.5-source-snapshot`.

## Consecuencias

- No cambia la identidad ni la firma; los testers no se ven afectados.
- Si se pierde el JKS, no se podrán publicar actualizaciones: el backup es crítico.
- Las credenciales ya no se versionan, pero **siguen en la historia de git** (ver ADR-E0-02 / G-2).

## Pendiente (G-1)

- Confirmar en **Play Console**: `versionCode` realmente publicado, huellas de la upload key y
  `applicationId`. Completar este ADR con esos datos antes de publicar.
- El valor `65` de `build.gradle.kts` es el actual del código, **no** se asume publicado.
