# Plan detallado — Etapas 0 y 1 · Conductores Pro

> Estado del documento: **plan de evaluación/evaluación previa a ejecución**.
> No se han modificado funcionalidades. Este archivo es documentación nueva.
> Fecha: 2026-12-07.

---

## 1. Decisiones recibidas (directrices del proyecto)

| # | Decisión | Impacto en el plan |
|---|---|---|
| 1 | Autorización para pasar a implementación, empezando por E0 y E1 | Ejecutar E0 → E1 con gates de decisión |
| 2 | App en prueba cerrada, 12 testers, **Play App Signing activo**, no publicada en producción | No publicar; conservar certificado; verificar `versionCode` real en Console |
| 3 | **Conservar la upload key actual**, sin rotación; copia en `~/Documentos/Respaldo-ConductoresPro-Firma/` | Externalizar secreto del repo; no cambiar firma |
| 4 | MarketAI es el backend comercial central (Mercado Pago → MarketAI → Conductores Pro) | Auditar API real de MarketAI; **no inventar endpoints**; no Play Billing |
| 5 | Membresías mensuales, trial 7 días; no inventar precios; audit/eliminar backdoors | Gate comercial antes de tocar gating |
| 6 | Plataformas base: DiDi, Uber, Cabify; InDrive/aRemo/Bolt solo con evidencia real | Parsers con evidencia; alta manual obligatoria |
| 7 | Privacidad del conductor primero; propuesta antes de cambiar política | Gate de privacidad antes de tocar PII |
| 8 | **El HUB será el motor principal**, reconstruible desde cero | E1 prepara el modelo de datos; el switch de motor queda en etapa posterior |
| 9 | Pruebas reales obligatorias antes de publicar | Ver dispositivos; no publicar sin regresión |
| 10 | Estabilidad > velocidad; preservar avance de los 12 testers | Sin releases nuevos hasta validación |
| 11 | **DECISIÓN DEFINITIVA: los backups son manuales y bajo responsabilidad y control exclusivo del usuario.** Sin backups automáticos ni programados, sin sincronización con servidores, sin rotación y sin eliminación automática de copias. La app no impone cantidad, ubicación ni período de conservación, y no borra ni modifica copias externas del usuario. | La sección 1.6 se reescribe como exportación/restauración **manual**; el cifrado, la integridad SHA-256 y la restauración atómica se conservan |

---

## 2. Estado verificado al iniciar (resumen ejecutivo)

- `HEAD` = `1ba0fdb9` (v1.5.5); el código v1.6.5 (`versionCode 65`) está sin commitear; `hub/` sin trackear.
- Release compila (R8 + lint vital, 13m36s) y firma con SHA-256 `FF:F1:...:25:D9`, igual al AAB v1.6.5.
- Tests: 69 ejecutados, 68 OK, 1 falla en `autoDismissSeconds` (espera 10; valor por defecto actual 12) — **comportamiento real a investigar antes de tocar el test o el código** (ver 0.8).
- Backups JKS: mismo SHA-256 `f09647e5...7dee6`; original con permisos `664`, copia `600`.
- No hay dispositivos ni emuladores conectados (`adb devices` vacío; `emulator/` no instalado).
- MarketAI **ya expone APIs** en `marketai-platform/routes/api.php`: `/api/v1/mobile/check-license`, `/api/v1/mobile/payment-proof`, `/check-license`, `/webhooks/mercadopago`. La app usa hoy `https://conductorespro.marketai.app/api` (DNS no resuelve) → contrato a auditar, no a asumir.
- El JKS y las contraseñas están en git y en `keystore/README-FIRMA.txt`; hay 40 AABs versionados (~513 MB).

---

## 3. Puertas de decisión (consultar antes de ejecutar el cambio concreto)

| ID | Decisión requerida | Por qué |
|---|---|---|
| **G-1** | `versionCode` real en Play Console y si el track cerrado usa 65 | No asumir 65; el próximo debe ser `publicado + 1` |
| **G-2** | ¿Reescribir historial de git para eliminar JKS/contraseñas? | La limpieza del working tree no requiere rewrite; el rewrite es destructivo y afecta todos los clones |
| **G-3** | ¿Dejar de trackear/eliminar 40 AABs y APKs del repo? | Cambio de historia/artefactos, requiere aprobación |
| **G-4** | Política de PII: ¿conservar `rawTextSnippet`, direcciones y datos de pasajero? ¿incluirlos en el **backup manual** cifrado? | Afecta privacidad de usuarios y el contenido que el conductor exporta manualmente |
| **G-5** | Estrategia de migración v10 → v11 sobre datos de los 12 testers, con **backup manual exportado y verificado previo** | Afecta integridad de datos existentes |
| **G-6** | Contrato MarketAI: `appKey`real de Conductores Pro, URL base, campos de respuesta, offline/clock-skew | No inventar endpoints ni simular validaciones |
| **G-7** | Funciones bloqueadas tras el trial (HUB, escáner, calculadora, historial, finanzas, estadísticas, IA) | Modelo comercial |
| **G-8** | Proveer dispositivo/emulator o autorizar instalación del emulator SDK | Pruebas reales |

> Las tareas marcadas con `[GATE]` se documentan y preparan, pero **no se aplican** hasta recibir la decisión.

---

## 4. Etapa 0 — Seguridad, firma, protección del proyecto y continuidad de Play

**Objetivo:** que exista un checkpoint reproducible del código que tienen los testers, sin exponer la clave de subida y sin perder continuidad en Play.

### 0.1 Congelar el estado actual (inspección previa, sin cambios funcionales)
- Verificar `git status`, `git diff --stat` y `git log -1` contra el inventario de la auditoría.
- **Inspección previa al commit (obligatoria):** listar los archivos que se incluirán (`git status --porcelain`, `git diff --name-only`) y detectar/segmentar secretos y binarios sensibles: `keystore/*.jks`, `keystore/README-FIRMA.txt`, contraseñas, tokens, `.env`, `local.properties`, AAB/APK y artefactos de build.
- **`.gitignore` no desversiona lo ya trackeado:** ignorar un patrón **no** deja de versionar archivos ya registrados. Antes del checkpoint, identificar los archivos sensibles **ya trackeados** (`git ls-files`) y retirarlos del índice con `git rm --cached`, **sin eliminar las copias locales necesarias**.
- **Contraseñas en configuración versionada:** retirar contraseñas/tokens de archivos de configuración trackeados (p. ej. `keystore/README-FIRMA.txt` y configuración de build) y reemplazarlos por referencias a variables de entorno/`local.properties`; no commitear valores.
- **Excluirlos del checkpoint:** usar `.gitignore` y `git add` selectivo; el commit de checkpoint **no debe volver a introducir** claves, contraseñas ni binarios sensibles.
- **Limpieza del working tree ≠ reescritura del historial:** retirar secretos del índice/árbol de trabajo es limpieza; la reescritura del historial continúa **separada y sujeta a G-2**, y **no se ejecuta sin aprobación**.
- Crear rama de trabajo `arquitectura/e0-e1` y un commit de checkpoint con el source v1.6.5 + `hub/` + tests + documentación, ya filtrado.
- Crear tag local `v1.6.5-source-snapshot` y documentar qué artefactos se generaron desde ese estado.
- **Evidencia:** `git log --oneline -2`, `git tag -l`, `git status --porcelain`, `git ls-files` de sensibles, lista de archivos incluidos y resultado del escaneo de secretos.

### 0.2 Externalizar la configuración de firma (sin rotar la clave)
- Archivos: `app/build.gradle.kts`, `app/src/main/...`, `keystore/README-FIRMA.txt`, `.gitignore`, `gradle.properties`.
- Leer keystore y passwords desde variables de entorno con fallback a `local.properties` (ya ignorado). Ningún secreto en archivos trackeados ni en logs.
- Fallo rápido y mensaje claro si falta la configuración; mantener `enableV1/V2/V3Signing`.
- Permisos del JKS original: pasar de `664` a `600` (`chmod 600`) — la copia ya está `600`.
- **No se publica clave, alias ni contraseña en mensajes de build.**

### 0.3 Higiene de secretos en el repositorio `[GATE G-2]`
- Escanear el árbol y la historia en busca de las contraseñas reales del keystore, el secreto de generación de códigos de licencia y las rutas del JKS. **Nunca volver a escribir los valores reales en la documentación ni en ningún archivo versionado** (usar referencias genéricas).
- Propuesta: retirar secretos del índice con `git rm --cached` (conservando copias locales necesarias), agregar patrones a `.gitignore`, dejar un `keystore/README-FIRMA.md` sin valores (instrucciones de configuración local).
- **Recordatorio:** `.gitignore` no desversiona archivos ya trackeados; el escaneo debe cubrir tanto el working tree como `git ls-files` e historial.
- **Excepción aprobada (temporal):** el `SECRET_KEY` de generación de códigos de licencia se **mantiene temporalmente** por decisión del usuario; se documenta como deuda y se retira en la migración a MarketAI (ver `docs/LICENCIAS-MARKETAI.md`). No es material de firma ni permite publicar actualizaciones.
- La limpieza de historial (`filter-repo`/rewrite) **solo** con aprobación explícita; por defecto **no** reescribir.
- **Evidencia:** reporte de escaneo antes/después; decisión registrada.

### 0.4 Higiene de artefactos binarios `[GATE G-3]`
- Inventario de 40 AABs/APKs y copias del proyecto (`apps/`, `_archivo/`, `kimi/`).
- Propuesta: ignorar nuevos artefactos y mover los históricos a almacenamiento externo; **no borrar sin aprobación**.
- **Evidencia:** listado con hashes y tamaños; `.gitignore` actualizado.

### 0.5 Continuidad de Play `[GATE G-1]`
- Verificar en Play Console: `versionCode` del track cerrado, huellas SHA-1/SHA-256 de la upload key, `applicationId`.
- Registrar en un ADR: `applicationId com.marketai.conductorespro`, **huellas completas SHA-1 y SHA-256** del certificado (no truncadas), sin cambios de identidad.
- El próximo `versionCode` se calculará como `publicado + 1`, no como 65 por defecto.
- **Evidencia:** captura/datos provistos por el usuario + ADR firmado.

### 0.6 Verificación de la copia de firma
- `sha256sum` de ambos archivos JKS (ya coincide: `f09647e5...7dee6`).
- `keytool -list -v -keystore ... -alias conductorespro` en ambas copias; comparar y **registrar las huellas completas de certificado SHA-1 y SHA-256** de cada copia, además del SHA-256 de los archivos (sin imprimir passwords).
- Guardar el resultado como evidencia; permisos `600` en ambas.

### 0.7 Auditoría de contrato MarketAI (solo lectura) `[GATE G-6]`
- Revisar `marketai-platform/routes/api.php`, `AppLicenseController.php`, `DriverPaymentController.php`, `MercadoPagoWebhookController.php`, `LicenseController.php`, modelos `Plan/Subscription/Payment/PaymentProvider`, `SubscriptionLifecycle.php`, `.env.example`, `config/app.php`.
- Producir un documento de contrato: endpoint real, `appKey`, parámetros, respuesta, códigos de error, semántica de expiración/reembolso, y reglas offline/clock-skew. **Sin inventar rutas.**
- **Evidencia:** `CONTRATO-MARKETAI-CONDUCTORES.md` (borrador, sin implementación).

### 0.8 CI Android (sin publicación)
- Workflow `.github/workflows/android.yml`: JDK 17, SDK 36, `./gradlew testDebugUnitTest assembleRelease` y verificación de firma; **sin publicar en Play**.
- **Verificación según artefacto:** APK con `apksigner verify --print-certs` (esquema APK); **AAB con `jarsigner -verify`** (el AAB es un JAR y `apksigner` no aplica). Reportar ambas por separado.
- **Secretos de firma en GitHub Actions:** usarlos **solo** en workflows confiables (rama protegida / environment con aprobación; evitar `pull_request_target` desde forks). Nunca imprimirlos en logs, ni incluirlos en artefactos, cachés o mensajes. Aplicar permisos mínimos y enmascarado.
- **No** se modifica la expectativa del test `autoDismissSeconds` para “hacerlo pasar”: primero se investiga el comportamiento real (¿12 s es el valor correcto?) y luego se corrige el test **o** el código según corresponda, documentando la decisión. La suite debe quedar verde sin forzar el resultado.

### 0.9 Documentación ADR
- `docs/adr/ADR-E0-01-firma-y-continuidad.md`, `ADR-E0-02-secretos-y-artefactos.md`, `CONTRATO-MARKETAI-CONDUCTORES.md`.

**Criterios de aceptación E0**
1. Checkpoint commiteado y taggeado; **archivos sensibles ya trackeados retirados del índice** (`git ls-files`), sin JKS, contraseñas, archivos locales ni binarios sensibles; checkout limpio compila.
2. `./gradlew :app:testDebugUnitTest --no-daemon` → suite en verde (69/69, resolviendo `autoDismissSeconds` con base en el comportamiento real, no forzando el test).
3. `./gradlew :app:assembleRelease --no-daemon` → BUILD SUCCESSFUL; **APK verificado con `apksigner`** y **AAB con `jarsigner -verify`**, ambos con la identidad esperada (`FF:F1:...:25:D9`).
4. No aparece ninguna contraseña de firma ni material del keystore (`*.jks`, `storePassword`, `keyPassword`) en archivos trackeados (escaneo); documentado que `.gitignore` no desversiona lo ya trackeado. El `SECRET_KEY` de generación de licencias se mantiene **temporalmente** por decisión aprobada (`docs/LICENCIAS-MARKETAI.md`) y **no** se considera material de firma.
5. JKS original y copia con `600`, mismo SHA-256 de archivo y **huellas completas de certificado SHA-1/SHA-256 registradas**.
6. ADR de firma + contrato MarketAI aprobados; **secretos de firma de CI restringidos a workflows confiables, sin imprimirse ni publicarse como artefactos**.

---

## 5. Etapa 1 — Arquitectura, base de datos, persistencia, integridad y backups

**Objetivo:** que los datos de los testers no se puedan perder, que el modelo de datos soporte al HUB como motor principal y que el backup/restore **manual** sea completo, íntegro, cifrado y atómico. **Sin activar todavía el HUB como motor** (cambio funcional de etapa posterior).

### 1.1 Inventario y fixtures de datos actuales
- Exportar esquema real de la DB v10 (`exportSchema = true` + `app/schemas/`).
- **Inventariar todas las tablas y almacenamiento reales**, incluyendo datos financieros y operativos (viajes, turnos, mantenimiento, documentos/adjuntos, gastos, combustible, vehículo, preferencias y configuraciones), **verificando contra el esquema real y el almacenamiento de archivos; no inventar tablas**.
- Generar fixtures sintéticos (no datos reales de testers) con viajes, turnos, mantenimiento, documentos y las demás entidades que existan realmente.
- Checks previos: `PRAGMA integrity_check`, conteo de filas y hashes de las fixtures.
- **Entregable:** `docs/inventario-datos-v10.md`.

### 1.2 Migraciones deterministas `[GATE G-5]`
- Archivo: `app/src/main/java/com/example/data/local/AppDatabase.kt`.
- Quitar `fallbackToDestructiveMigration()`; reemplazar `try/catch` silenciosos por migraciones explícitas y validables.
- **Solo migraciones aditivas** v10 → v11: agregar columnas, **no borrar ni renombrar** las existentes.
- **Condición obligatoria para datos reales:** antes de migrar una base real de los testers debe existir un **backup manual exportado y verificado** (checksum SHA-256 válido y lectura/validación efectiva del archivo). Sin esa verificación no se migra una DB real. Las pruebas con fixtures sintéticas **no** necesitan esperar esta condición.
- **Recuperación ante interrupción:** documentar qué ocurre si la migración se interrumpe (proceso/app cerrada o corte de energía): la migración debe ejecutarse en transacción y la DB debe quedar en v10 o v11 completa, nunca a medias; definir detección y reintento seguro.
- **Versiones anteriores:** documentar el manejo de instalaciones sobre versiones previas (v9 y anteriores) y la política de downgrade, sin borrar la DB.
- Agregar `MigrationTestHelper` con tests v9→v10, v10→v11 y fixture con datos.
- Política de downgrade: bloquear instalación de versiones anteriores (documentado), nunca borrar la DB.

### 1.3 Modelo unificado de viaje (preparación para el HUB)
- Archivos: `data/model/DriverModels.kt`, `hub/model/HubModels.kt`, `AppDatabase.kt`.
- En la tabla `trips`, columnas nuevas: `offerId`, `hubOfferId`, `offerState`, `captureMethod`, `acceptedFare`, `actualCollectedFare`, `fareDifference`, `isManual`, `manualSource`, `syncedAt`, `updatedAt`.
- Mantener `grossFare`, `wasAccepted`, `decision` y los campos de costos por compatibilidad de lectura.
- Nota: `actualCollectedFare` es la base para la futura confirmación del importe cobrado; la UI se implementa en etapa posterior.
- **Definición:** `fareDifference = actualCollectedFare - grossFare`. Si `actualCollectedFare` **no está confirmado**, `fareDifference` debe quedar **`null`/no confirmado**; no se asume 0 ni se calcula sobre importes estimados.
- Los viajes manuales deberán marcarse `isManual = true` con la misma estructura que los automáticos.

### 1.4 Índices, consultas y paginación
- Índices: `trips(timestamp)`, `trips(platform, timestamp)`, `daily_shifts(dateEpochMillis)`, tabla de dedup (identidad según 1.5).
- Reemplazar `getAllTrips()` sin límite por consultas paginadas en el repositorio (mantener un Flow agregado para compatibilidad temporal).
- **Correctitud de paginación:** debe conservar **todos** los registros y el **orden cronológico**, con clave estable de desempate (p. ej. `timestamp` + `id`) para evitar duplicados u omisiones entre páginas.
- **No se cambia la UI** en esta etapa.

### 1.5 Transacciones y coherencia de escritura
- Envolver en transacción la **fase de base de datos** del restore, el gasto rápido, el cierre de turno y el espejo HUB→Room (los archivos externos se coordinan aparte; ver 1.6).
- Unificar `saveTrip` / `saveManualTrip` en un único repositorio (sin cambiar comportamiento visible).
- Persistir la deduplicación en `processed_offers` **separando dos conceptos distintos** (sin cerrar la identidad a `(platform, fare, origin, destination, timestamp)`):
  - **Idempotencia de escritura:** un **ID interno único** por oferta/evento aceptado evita escribir dos veces el mismo evento ante reintentos. **No demuestra** que dos ofertas distintas sean iguales.
  - **Detección de posibles duplicados:** **ID real de oferta** cuando la plataforma lo expone (señal más fuerte), más **huella normalizada** (plataforma + tarifa + origen/destino normalizados) y ventana temporal como señales de apoyo.
  - Ante **ambigüedad**, priorizar conservar el viaje (falso negativo) antes que descartar uno legítimo; si aplica, marcarlo para revisión, sin borrado automático.
  - La tabla sustituye las ventanas en memoria **sin activarlas aún**; política de expiración a definir.

### 1.6 Backup/Restore v2 — manual, bajo control exclusivo del usuario `[GATE G-4]`

> **Decisión definitiva (directriz #11):** el respaldo es una acción **manual**, iniciada y
> controlada por el conductor. La app **no** genera, programa, sincroniza, rota ni elimina
> respaldos por su cuenta. El conductor decide cuántas copias hace, dónde las guarda y por
> cuánto tiempo las conserva; la app no le impone cantidades, ubicaciones ni plazos, y no
> borra, modifica ni reemplaza sus copias externas.

**Lo que la app sí implementa**
- **Exportación manual** cuando el usuario lo solicita, con todos los datos necesarios para recuperar su información.
- **Restauración manual** desde un archivo que el usuario selecciona.
- **Cifrado por defecto (propuesto)** para todos los archivos v2, sujeto a aprobación del diseño criptográfico antes de implementar.
- **Integridad** verificada (**etiqueta AES-GCM y SHA-256**) antes de restaurar.
- **Identificación** de la versión de esquema y de la app dentro del archivo.
- **Información clara** del respaldo: fecha de creación, tamaño, contenido (tablas/conteos) y versión.
- **Detección** de archivos corruptos o incompatibles, con mensajes claros.
- **Restauración segura y atómica**, con protección de los datos actuales antes de sobrescribir.
- **Portabilidad**: el archivo debe poder trasladarse a otro teléfono e importarse allí.

**Lo que la app NO implementa (excluido por decisión)**
- Copias diarias/horarias automáticas (no hay "tres copias diarias").
- Backups programados o por temporizador.
- Sincronización automática de respaldos con servidores/nube.
- Rotación automática de copias.
- Eliminación o purga automática de respaldos antiguos.
- Cualquier generación de copias sin intervención explícita del usuario.

**Archivos**
- `domain/DataBackupManager.kt`, `ui/viewmodel/AppViewModel.kt`, `res/xml/*rules.xml`, `AndroidManifest.xml`.

**Formato v2 (archivo único)**
- Cabecera con `schemaVersion`, `appVersion`, `exportDate`, `sourceDevice`, resumen de contenido (tablas/conteos/estado HUB) y parámetros de cifrado.
- **`checksum` SHA-256 (detecta corrupción, no autentica):** se calcula sobre el **payload canónico exacto** definido; el propio campo `checksum` **no se incluye** en el contenido hasheado. La serialización canónica, los bytes cubiertos (claro y/o cifrado) y el orden de verificación se detallan en la sección de integridad criptográfica y en `BACKUP-MANUAL-v2.md`.
- **Inventario ampliado, a verificar contra el esquema real y el almacenamiento de archivos (no inventar tablas):** viajes, turnos, mantenimiento, documentos y **archivos adjuntos**, **gastos**, **combustible**, **datos del vehículo**, estado del HUB, **preferencias y configuraciones necesarias** para reconstruir la experiencia. La lista definitiva de tablas/campos y de archivos se obtiene en 1.1 y se registra en `BACKUP-MANUAL-v2.md`.
- **Excluir por defecto** (sujeto a G-4): `rawTextSnippet` y PIN.
- **Nunca se restauran desde un backup:** licencias, suscripciones, derechos de acceso y credenciales. **MarketAI sigue siendo la fuente de verdad comercial**; el estado de acceso se revalida contra MarketAI, no se reconstruye desde el archivo.
- **Comprobantes/información de pagos aportados por el conductor:** tratamiento **separado**, definido según el inventario real y la política **G-4**; si se incluyen, no otorgan derechos de acceso ni sustituyen la validación de MarketAI.

**Cifrado e integridad criptográfica (propuesta sujeta a aprobación)**
- **Cifrado por defecto de todos los archivos v2**, a **presentar y aprobar antes de implementar**.
- **Dos capas distintas, no intercambiables:**
  - **SHA-256:** detecta **corrupción** del contenido; por sí solo **no autentica** el origen ni protege contra manipulación deliberada.
  - **AES-256-GCM:** aporta confidencialidad y **autenticación** mediante la etiqueta (tag) GCM; una etiqueta inválida implica rechazo.
- **Serialización canónica:** definir un formato determinista (orden de campos, encoding, normalización) para que el hash sea reproducible; documentar **los bytes exactos** cubiertos por SHA-256 (payload canónico en claro y/o bloque cifrado) y que el `checksum` no se incluye a sí mismo.
- **AAD:** autenticar como datos asociados los metadatos de cabecera (versión de formato, `schemaVersion`, `appVersion`, `exportDate`, KDF, salt, nonce, algoritmo); cualquier alteración invalida el descifrado.
- **Orden de verificación propuesto:** (1) leer y validar cabecera; (2) derivar clave con KDF; (3) **verificar la etiqueta AES-GCM antes de interpretar o restaurar**; (4) verificar SHA-256 sobre el payload definido; (5) validar esquema/versión y manifiesto de archivos. **Ningún contenido se restaura antes de validar correctamente la etiqueta GCM.**
- **KDF:** evaluar la **compatibilidad real en Android** (API mínima, dependencias, rendimiento, tamaño) **antes** de elegir entre Argon2id y PBKDF2-HMAC-SHA256; la elección y sus parámetros (coste, memoria, salt aleatorio por exportación) deben **aprobarse antes de implementar**. No asumir disponibilidad.
- **Nonce único** por cifrado; no reutilizar. Metadatos de cifrado sin incluir la clave.
- La app no almacena la contraseña del respaldo ni puede recuperar un archivo si el usuario la pierde; se advertirá antes de exportar.
- Sin claves ni secretos en el repositorio ni en logs.

**Exportación (control del usuario)**
- El destino lo elige el usuario mediante el selector del sistema (Storage Access Framework): carpeta local, tarjeta SD, disco externo/USB, equipo de escritorio o nube montada por el sistema operativo.
- La app escribe **solo** el archivo que el usuario pide y en la ubicación que el usuario elige; no crea carpetas de respaldo propias ni mantiene un historial de copias.
- **Si el usuario elige un proveedor de nube:** la app solo entrega el archivo al selector del sistema. Cualquier sincronización posterior pertenece a ese proveedor; Conductores Pro **no** la implementa ni la inicia, y no monitorea, re-sube, rota ni elimina la copia.

**Restauración (segura, coordinada y atómica)**
- El usuario selecciona el archivo; antes de tocar datos: validar cabecera, derivar clave, **verificar la etiqueta AES-GCM**, verificar SHA-256 y validar `schemaVersion`/versión (ver integridad criptográfica).
- **Restauración coordinada de Room + archivos adjuntos:** una transacción Room **no** garantiza atomicidad de archivos fuera de la base de datos. Diseñar por etapas:
  1. Descifrar y verificar el archivo en un **área temporal**.
  2. Materializar los adjuntos en **staging** y validar tamaño/hash de cada uno contra el manifiesto.
  3. Validar referencias DB↔archivos (que cada ruta/ID referenciado exista en staging).
  4. Aplicar los cambios de la DB en **transacción**.
  5. Mover/renombrar los archivos de staging a su ubicación final de forma controlada (temp + rename).
  6. Limpiar staging y temporales.
- **Sin referencias huérfanas:** no confirmar la DB hasta que los archivos referenciados estén presentes y validados. Si un adjunto falta o no coincide, **rechazar la restauración** (o reportar y pedir decisión) sin dejar la DB apuntando a archivos inexistentes.
- **Rollback global:** si falla cualquier etapa, revertir los archivos ya movidos y restaurar la DB desde la **instantánea temporal**, que cubre la DB y la lista de archivos afectados. Reportar el estado final.
- **Compatibilidad entre versiones:** documentar desde/hacia qué `schemaVersion` y `appVersion` se puede restaurar y el comportamiento ante archivos más nuevos o más viejos (rechazo claro o migración explícita; nunca destructiva).
- **Protección previa (instantánea exclusivamente temporal):** se genera **solo** durante una restauración solicitada por el usuario, sirve únicamente para **rollback** si la operación falla y **se elimina al completar correctamente** la restauración. **No** es un backup del usuario, **no** es un sistema de retención y **no** se genera en ningún otro momento.
- Política de conflicto explícita (merge por ID vs. reemplazo) con confirmación del usuario; se reportan las filas realmente insertadas/omitidas.
- I/O en `Dispatchers.IO`; verificar **espacio suficiente** antes de staging; limpiar temporales propios al terminar.
- Mensajes claros ante: archivo corrupto, **tag GCM inválido**, checksum inválido, **adjunto faltante o inconsistente**, versión de esquema incompatible, contraseña/descifrado incorrecto, espacio insuficiente.

**Nota sobre el estado actual:** hoy `DataBackupManager` exporta un JSON incompleto, sin checksum ni cifrado, y restaura licencia/pagos; esta etapa lo reemplaza por el formato v2 descrito, manteniendo la restauración como acción manual.

### 1.7 Fuente de verdad y persistencia del HUB hacia Room (capa de datos)
- **Room es la fuente persistente de verdad** para viajes y datos operativos/financieros.
- **Los repositorios centralizan todas las escrituras**; ningún motor escribe directamente en paralelo.
- **HUB y legacy usan adaptadores de compatibilidad** que leen/escriben a través de esos repositorios, evitando dos motores independientes escribiendo los mismos viajes.
- **Impedir escrituras del legacy fuera de los repositorios:** auditar llamadas directas a DAO/SharedPreferences para viajes y cerrarlas; el legacy no debe persistir viajes por su cuenta.
- Archivos: `hub/data/HubPersistence.kt`, `hub/data/*Repository*`, `AppDatabase.kt`.
- Migrar el JSON de SharedPreferences a entidades Room, con import único y no destructivo del estado actual.
- `HubSyncManager` deja de ser cola en memoria o se documenta como eliminado al implementar la etapa posterior.

### 1.8 Robustez de preferencias
- Archivos: `data/local/PreferencesManager.kt`.
- JSON versionado y **escrituras atómicas** (temp efímero + rename; el temporal se elimina al completar).
- **Sin copias `.bak` persistentes automáticas:** no se genera ni conserva un `.bak` por defecto; si la recuperación ante corrupción requiriera una copia de recuperación, se **propone y aprueba específicamente** antes de implementarla.
- Recuperación ante corrupción definida explícitamente y sin crear un sistema de backups automáticos; **informar al usuario** cuando se detecte corrupción (p. ej. descartar estado inválido y volver a valores seguros, indicando qué se restableció).
- Separar estado transitorio (`isTripInProgress`, `activeTrip*`) de la configuración; **declarar la intención** sin moverlo todavía (evita cambios funcionales).

### 1.9 Correcciones de integridad que no cambian UI
- Respetar `autoSaveTrips` en el punto de inserción; extender retención a turnos/HUB.
- **Verificar que `autoSaveTrips` no provoque pérdida inesperada de viajes:** si está desactivado, informar/confirmar el descarte y no afectar viajes ya guardados; probar con viajes aceptados, manuales y en curso.
- Corregir el fallback `getLatestTrip()` en auto-aceptación para no marcar viajes de otra plataforma.
- Ajustar la comparación de plataforma de forma case-insensitive consistente.
- Estas son correcciones de datos; se activan con la suite verde y after G-5/G-4.

### 1.10 Pruebas de la Etapa 1
- Unitarias: migraciones, **exportación/restauración manual** (v1→v2 y v2 actual), checksum SHA-256 (con cobertura correcta, sin autoinclusión), **cifrado/descifrado** (y contraseña incorrecta), conflictos de restore, identidad de dedup, fixtures corruptos y archivos incompatibles.
- Casos obligatorios adicionales: **archivo incompleto/truncado**, **restauración interrumpida** (rollback desde la instantánea temporal), **falta de espacio** y **restauración en otro teléfono** (portabilidad).
- **Manipulación y corrupción criptográfica:** alterar bytes del payload, cabecera/AAD, `salt`, `nonce` y etiqueta GCM; verificar que se rechaza **antes de restaurar** y distinguir el fallo de SHA-256 (corrupción) del fallo de etiqueta GCM (autenticación).
- **Consistencia de adjuntos:** adjunto faltante, tamaño/hash distinto y referencia DB huérfana; la restauración se rechaza sin dejar la DB apuntando a archivos inexistentes.
- **Compatibilidad entre versiones:** backup de esquema/versión más nuevo y más viejo que el soportado; comportamiento documentado y no destructivo.
- **`autoSaveTrips`:** con la opción desactivada, verificar que no se pierden viajes ya guardados ni aceptados en curso.
- **Escrituras legacy:** verificar que ningún componente persiste viajes fuera de los repositorios (pruebas y/o inspección de llamadas).
- Verificar que la **paginación** conserva todos los registros y el orden cronológico, sin duplicados ni omisiones.
- Verificar que la app **no** genera respaldos sin acción del usuario (no hay jobs, alarmas ni workers de backup) y que no borra copias externas.
- Instrumentadas (cuando haya dispositivo): instalación sobre DB v10 con datos, migración, exportación manual a un destino elegido, restauración atómica, reversible ante fallo, sin conexión.
- **Sin publicación** hasta completar regresión.

**Criterios de aceptación E1**
1. DB v10 con datos de fixture migra a v11 y conserva el 100% de las filas (`PRAGMA integrity_check` = ok), con recuperación documentada ante interrupción.
2. No existe `fallbackToDestructiveMigration()`; los tests de migración pasan.
3. **Antes de migrar una DB real de los testers existe un backup manual exportado y verificado** (checksum SHA-256 válido y lectura efectiva del archivo); sin esa verificación no se migra una DB real.
4. La exportación es **solo manual**: no existe ningún job, alarma, worker ni servicio que genere, programe, sincronice, rote o elimine respaldos sin acción explícita del usuario; la app no borra ni modifica copias externas.
5. El archivo v2 identifica `schemaVersion`, `appVersion`, fecha, tamaño y contenido; el checksum SHA-256 cubre el payload canónico definido **sin incluirse a sí mismo**; restaura todas las tablas del inventario verificado.
6. Los respaldos v2 se cifran **por defecto** (pendiente de aprobar KDF/dependencias Android y parámetros); **la etiqueta AES-GCM se valida antes de restaurar cualquier contenido**; una contraseña incorrecta se rechaza sin tocar los datos locales.
7. Un archivo corrupto, incompleto, manipulado o de esquema incompatible es rechazado sin borrar datos locales; **un adjunto faltante o inconsistente también se rechaza**; la restauración coordinada DB+archivos revierte todo si falla una etapa y la instantánea temporal se elimina al completar correctamente.
8. La compatibilidad entre versiones de restauración está documentada y es no destructiva (más nuevo/más viejo).
9. La paginación conserva todos los registros y el orden cronológico, sin duplicados ni omisiones.
10. `autoSaveTrips` no provoca pérdida inesperada de viajes y **ningún componente legacy escribe viajes fuera de los repositorios**.
11. `./gradlew :app:testDebugUnitTest --no-daemon` y `assembleRelease` en verde; firma sin cambios.
12. El esquema exportado está versionado en `app/schemas/` y documentado.
13. Ningún cambio funcional visible para los 12 testers (sin subir a Play).

---

## 6. Archivos que necesito revisar / ya revisados

**Android (fuente de verdad)**
- `app/build.gradle.kts`, `gradle.properties`, `.gitignore`, `README.md`, `local.properties`
- `keystore/conductorespro-release.jks`, `keystore/README-FIRMA.txt`
- `app/src/main/AndroidManifest.xml`, `res/xml/{backup_rules,data_extraction_rules,file_paths,accessibility_service_config}.xml`
- `data/local/{AppDatabase,PreferencesManager}.kt`, `data/model/DriverModels.kt`
- `domain/{DataBackupManager,LicenseManager,LiveOfferAssistant,MultiAppTripManager,ProfitCalculator,TripOfferAccessibilityService,ScreenCaptureService,TripNotificationListenerService}.kt`
- `hub/{model/HubModels,data/HubPersistence,engine/HubEngine,engine/TripManager,engine/OfferDeduplicator,ui/MiniHubController}.kt`
- `ui/viewmodel/AppViewModel.kt`, `ui/screens/{SettingsScreen,StatisticsScreen,OfferScannerScreen,MainActivity}.kt`
- `app/src/test/java/com/example/**` (fixtures y tests)

**MarketAI (contrato comercial, solo lectura)**
- `marketai-platform/routes/api.php`
- `app/Http/Controllers/Catalog/{AppLicenseController,LicenseController,DriverPaymentController,MercadoPagoWebhookController}.php`
- `app/Services/Catalog/{PluginLicenseService,SubscriptionLifecycle}.php`
- `app/Models/Catalog/{Plan,Subscription,Payment,PaymentProvider}.php`
- `.env.example`, `config/app.php`, `documentacion/decisiones/ADR-0003-tipos-de-app-y-acceso.md`

**Entorno / evidencia**
- Git: historial, branches (`main`), tags, `git status`
- JKS original y copia, `sha256sum`, `keytool`
- Play Console: `versionCode` y huellas (usuario)
- Dispositivos: `adb devices`, SDK installado

---

## 7. Riesgos específicos de E0/E1 y mitigación

| Riesgo | Mitigación |
|---|---|
| Publicar con `versionCode` incorrecto | Gate G-1; no publicar sin dato de Console |
| Perder la upload key / exponerla | No rotar; copia verificada; sacar del repo; permisos 600 |
| Reescritura de historia destructiva | Gate G-2; por defecto no reescribir |
| Pérdida de datos de testers en migración | Aditiva + tests con fixtures; **backup manual exportado y verificado obligatorio antes de migrar una DB real**; sin fallback destructivo |
| Migración interrumpida | Transacción + recuperación documentada y reintento seguro; la DB queda en v10 o v11 completa |
| Restore que pise licencia o filas | Backup v2 excluye licencia/suscripción (MarketAI es la fuente comercial); conflicto explícito; transacción; instantánea temporal solo para rollback, eliminada al completar |
| Restauración deja DB apuntando a archivos inexistentes | Staging + validación de referencias DB↔archivos + rollback global; transacción Room no cubre archivos externos |
| Fuga de secretos de firma en CI | Workflows confiables, permisos mínimos, enmascarado; nunca imprimir ni publicar como artefactos |
| KDF incompatible en Android | Evaluar API mínima, dependencias y rendimiento antes de elegir Argon2id/PBKDF2; parámetros aprobados antes de implementar |
| Corrupción de preferencias | Recuperación definida e información clara al usuario; sin `.bak` persistente automático |
| El conductor no realiza respaldos | La app no puede imponerlo: ofrece exportación manual clara, verificación e información del contenido; la conservación de copias es responsabilidad del usuario |
| Que la app genere, sincronice o borre copias sin querer | Prohibido por diseño: sin jobs/alarmas/workers de backup; tests que verifican ausencia de automatismos y de manipulación de archivos externos |
| Cambio de privacidad sin aprobación | Gate G-4; propuesta antes de implementar |
| Contrato MarketAI inventado | Gate G-6; documentar API real antes de cablear |
| Romper la prueba cerrada | Sin subir a Play; regresión completa antes de release |
| Sin dispositivos para probar | Gate G-8; instalar emulador o usar dispositivo real; no inventar resultados |

---

## 8. Realidad de pruebas / dispositivos

- `adb devices`: **sin dispositivos conectados**.
- No existe el directorio `emulator/` en `/home/cristian/android-sdk`; por ahora **no hay AVD**.
- Sí hay: JDK 17, Gradle wrapper 9.3.1, platforms android-36/37, build-tools 35/36 y `platform-tools/adb`.
- Evidencia disponible hasta hoy: solo **tests unitarios JVM** y builds locales; **ninguna prueba en dispositivo**.
- Se necesita: dispositivo real o autorización para instalar el emulator; y evidencia real (capturas/textos de notificaciones) de DiDi, Uber y Cabify antes de tocar parsers.

---

## 9. Entregables documentales de esta primera etapa

1. `docs/PLAN-E0-E1.md` (este archivo).
2. `docs/inventario-datos-v10.md` (poblado en 1.1).
3. `docs/adr/ADR-E0-01-firma-y-continuidad.md`.
4. `docs/adr/ADR-E0-02-secretos-y-artefactos.md`.
5. `docs/CONTRATO-MARKETAI-CONDUCTORES.md` (borrador basado en código real).
6. `docs/MATRIZ-FUNCIONALIDADES.md` (qué existe, qué se conserva, qué se reemplaza) — requisito para no eliminar funciones sin verificar.
7. `docs/BACKUP-MANUAL-v2.md` (inventario verificado, formato, serialización canónica, KDF/salt/nonce/AES-GCM/AAD, cobertura exacta del SHA-256, compatibilidad entre versiones y restauración coordinada DB+adjuntos) — borrador a aprobar antes de implementar.

---

## 10. Fuera de alcance de E0/E1

- Activar el HUB como motor principal (etapa posterior).
- Cambiar la identidad de Play o la firma.
- Implementar el modelo comercial o gating por trial.
- Modificar parsers sin evidencia real de las apps.
- Publicar una nueva versión en cualquier track.
- Reescribir la historia de git sin aprobación.
- Cambiar la política de privacidad sin propuesta aprobada.
- Implementar backups automáticos, programados, sincronización con servidores, rotación o eliminación automática de copias (excluido por la decisión definitiva #11: el respaldo es manual y bajo control del usuario).

---

## 11. Registro de ejecución

### E0.1 — Checkpoint (completado)
- Rama `arquitectura/e0-e1`; commit `ab73be52`; tag local `v1.6.5-source-snapshot`.
- JKS y `README-FIRMA.txt` de Conductores Pro retirados del índice (`git rm --cached`, copias locales intactas).
- `local.properties` no versionado (permisos `600`).
- Evidencia: `git log --oneline -1`, `git tag -l`, `git ls-tree -r --name-only HEAD`.

### E0.2 — Firma externalizada (completado)
- `app/build.gradle.kts` lee la firma desde variables de entorno o `local.properties`; falla con mensaje claro si faltan credenciales.
- `assembleRelease` OK; APK verificado con `apksigner` y AAB con `jarsigner`, certificado `FF:F1:BE:F4…25:D9` (SHA-1 `48:52:61:E4…`).

### `autoDismissSeconds` (resuelto)
- El campo no tiene consumidor de comportamiento; `HEAD`, el test y el fallback de `SettingsScreen` usaban `10`.
- El cambio sin commitear a `12` se revirtió a `10`; `testDebugUnitTest` = 69/69.

### Licencias (decisión temporal)
- Se mantiene el `SECRET_KEY` de códigos locales **temporalmente** por decisión aprobada; ver `docs/LICENCIAS-MARKETAI.md`.
- Se retirará en la Fase 2 de la migración a MarketAI.

### Pendiente E0
- G-1: `versionCode` real en Play Console.
- G-3: inventario/limpieza de binarios (40 AAB/APK) — requiere aprobación.
- ADRs E0-01/E0-02 y `CONTRATO-MARKETAI-CONDUCTORES.md`.
- CI Android (APK `apksigner`, AAB `jarsigner`).
- JKS de `MarketAICleaner` versionados: tratar en G-2 (higiene global del repo).

### E1.1 — Esquema real e inventario de datos (completado)
- `exportSchema = true` + `room.schemaLocation` → `app/schemas/.../10.json` (v10 real
  de los testers), `11.json` (modelo unificado) y `12.json` (dedup interno).
- `docs/inventario-datos-v10.md`: tablas/columnas reales, preferencias, archivos en
  caché, ausencia de tablas de adjuntos/gastos/combustible inventadas y reglas de
  exclusión del backup (PIN, licencia, `rawTextSnippet`).
- Conteos reales de filas: pendientes de dispositivo (G-8); no se inventaron.

### E1.2 — Migraciones deterministas v10 → v12 (completado en código)
- `MIGRATION_10_11` aditiva (11 columnas + 3 índices).
- `MIGRATION_11_12` crea solo la tabla interna `processed_offers` + 2 índices.
- Eliminado `fallbackToDestructiveMigration()`: una migración faltante ahora falla
  de forma explícita en lugar de borrar datos.
- `actualCollectedFare`/`fareDifference` quedan `NULL` en filas existentes.
- Verificación local con SQLite sobre los `createSql` de `10.json`: cadena 10→11→12,
  esquema final idéntico a `12.json`, `PRAGMA integrity_check = ok`, 4/4 fixtures
  conservadas e índice único de `offerId` verificado.
- Pendiente: `MigrationTestHelper` y prueba en dispositivo (G-8); backup manual
  verificado antes de migrar una DB real (G-5).

### E1.4 — Paginación (base preparada)
- `TripDao.getTripsPage(limit, offset)` con orden `timestamp DESC, id DESC` (clave
  estable de desempate). Aún no se cambia la UI ni se reemplaza `getAllTrips()`.

### E1.5 + E1.7 — Repositorio único y transacciones (completado en código)
- `data/repository/TripRepository.kt` es la única puerta de escritura de viajes;
  UI, `LiveOfferAssistant` y `HubPersistence` ya no escriben DAOs directamente.
- Reglas puras en `TripIntegrity.kt`: bruto conservado, cobro separado y nullable,
  `fareDifference` solo con cobro confirmado, manuales marcados, aceptación sobre
  la misma fila, espejo idempotente por `hubOfferId` y re-detección que no degrada
  una oferta ya aceptada.
- Transacciones: oferta+identidad, manual, aceptación, cobro, espejo, restore
  (viajes+turnos), gasto rápido, borrado y retención.
- `processed_offers` (v12) registra identidad real y huella de apoyo; **no se usa
  todavía para rechazar ofertas** (política de expiración pendiente).
- HUB: Room se escribe antes que las preferencias; si falla el espejo, el viaje
  activo no se descarta. Lista completada + limpieza de activo en una sola escritura.
- `TripManager.finishActiveTrip`: sin cobro confirmado, `actualCollectedFare` y
  `fareDifference` quedan `NULL` (antes asumía el aceptado y diff 0).
- Evidencia: 79/79 tests JVM; `docs/E1.5-E1.7-repositorio-y-transacciones.md`.
- Pendiente: prueba en dispositivo (G-8), reconciliación de viajes HUB previos y
  activación de la política de deduplicación.
