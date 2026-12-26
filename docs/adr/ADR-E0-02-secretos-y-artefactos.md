# ADR-E0-02 — Secretos y artefactos

- **Estado:** aceptado (parcial; G-2 y G-3 pendientes).
- **Fecha:** 2026-12-07.
- **Contexto:** E0.1/E0.3/E0.4 del `docs/PLAN-E0-E1.md`.

## Contexto

La auditoría encontró material sensible versionado:

- `keystore/conductorespro-release.jks` y `keystore/README-FIRMA.txt` (con la contraseña del keystore).
- `SECRET_KEY` de generación de códigos de licencia en `LicenseManager.kt` y `app/web-admin/admin.js`.
- 44 artefactos `*.apk`/`*.aab` trackeados.
- JKS de **otra app** (`MarketAICleaner`) versionados fuera del proyecto.
- `.gitignore` no desversiona archivos ya trackeados.

## Decisión

### Firma (resuelto)

1. Retirar JKS y `README-FIRMA.txt` del índice con `git rm --cached`, **conservando las copias
   locales** necesarias.
2. Crear `keystore/README-FIRMA.md` sin valores (configuración local).
3. Externalizar la firma a variables de entorno/`local.properties` (ver ADR-E0-01).
4. Agregar patrones a `.gitignore`: `*.jks`, `*.keystore`, `keystore/README-FIRMA.txt`, `*.aab`,
   `*.apk`, `local.properties`, `.env` (salvo `.env.example`).

### Secreto de licencias (temporal, por decisión del usuario)

5. El `SECRET_KEY` de códigos locales se **mantiene temporalmente** para no romper a los testers
   mientras el backend de licencias de MarketAI no está desplegado.
   - Queda documentado como **deuda técnica** en `docs/LICENCIAS-MARKETAI.md`.
   - Se retira en la **Fase 2** de esa migración.
   - **No es material de firma**: no permite publicar actualizaciones; el generador de códigos en
     la UI está oculto en builds release (aunque el algoritmo viaja en el APK).

### Historial de git

6. **No se reescribe la historia.** La limpieza de índice/árbol no equivale a reescritura.
   Cualquier `filter-repo`/rewrite requiere aprobación explícita **G-2**.

### Artefactos binarios

7. Se genera **inventario** (`docs/INVENTARIO-BINARIOS.md`) con tamaño y SHA-256.
8. **No se mueve ni borra** ningún artefacto histórico. Su limpieza requiere aprobación **G-3**.
9. `.gitignore` ya evita versionar artefactos nuevos.

### Otras apps

10. Los JKS de `MarketAICleaner` (`apps/MarketAICleaner/...`, `marketai-platform/app/Apps/...`)
    quedan **fuera del alcance** de este checkpoint y se marcan para la higiene global (G-2).

### Copia local con contraseña

11. El `keystore/README-FIRMA.txt` local (ignorado por git) se conserva con permisos `600`.
    No se elimina (contiene información del usuario).

## Consecuencias

- El repositorio deja de incorporar secretos de firma.
- La historia existente aún contiene secretos; su exposición persiste hasta decidir G-2.
- El `SECRET_KEY` de licencias sigue en el APK de forma temporal (aceptado).
- Los binarios históricos siguen trackeados hasta G-3.

## Evidencia

- `git ls-tree -r --name-only HEAD` no contiene JKS, `local.properties` ni `README-FIRMA.txt`
  de Conductores Pro.
- `.gitignore` actualizado (raíz y proyecto).
- `docs/INVENTARIO-BINARIOS.md` con 44 artefactos y sus hashes.
- Commit de checkpoint `ab73be52`.

## Pendiente

- **G-2:** decidir si se reescribe la historia y limpiar JKS de otras apps.
- **G-3:** aprobar inventario/limpieza de binarios (mover a almacenamiento externo, no borrar).
- **Licencias:** retirar `SECRET_KEY` cuando el backend esté desplegado y validado.
