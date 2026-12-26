# Etapa 0 — Instrumentación diagnóstica (sin cambios funcionales)

Esta etapa **no corrige** aceptar/rechazar, no toca OCR, ni la máquina de estados,
ni Room, ni las estadísticas. Solo agrega observación y evidencia reproducible.

## Qué se agregó

### 1. Identidad inequívoca del build

`app/build.gradle.kts` genera en `BuildConfig`:

- `GIT_SHA` (commit corto)
- `GIT_DIRTY` (`true` si había cambios sin commit al compilar)
- `BUILD_TIME` (ISO-8601)
- `STAGE0_DIAGNOSTICS` (bandera de la instrumentación)

Al arrancar la app y al conectar el servicio se escribe:

```text
stage=S0_BUILD versionName=... versionCode=... gitSha=... gitDirty=... builtAt=... sdk=... device=...
stage=S0_SERVICE windows=... flags=... eventTypes=...
```

Así una prueba de campo se puede atribuir sin ambigüedad a un APK/commit.

### 2. Jerarquía de la tarjeta y controles

En cada captura se vuelca el árbol de **todas las ventanas accesibles** a:

```text
files/stage0/<timestamp>_<seq>_<tag>.hierarchy.txt
```

Cada nodo registra: clase, paquete, `viewId`, texto/descripción (con enmascarado
de textos desconocidos), bounds, clickable/enabled/visible/focusable/scrollable,
acciones y marcas:

- `X?`: candidato a cierre/rechazo (texto/ID o botón pequeño arriba).
- `ACCEPT?`: candidato a aceptar.
- `HUD_OVERLAP`: el nodo se superpone con los bounds reales del HUD.
- `hudOverlapArea`: área de intersección en px².

En `hub_trace.log` se escribe un resumen `S0_HIERARCHY` y una línea por candidato
`S0_X_CANDIDATE` / `S0_ACCEPT_CANDIDATE`, sin direcciones completas.

### 3. Resultado real de las acciones nativas

- `S0_GESTURE_DISPATCH`: valor devuelto por `dispatchGesture` (encolado o no).
- `S0_GESTURE_RESULT`: callback real `completed` / `cancelled`.
- `S0_GESTURE_TARGET`: nodo/bounds sobre el que se disparó el gesto.
- `S0_ACTION_CLICK`: resultado booleano real de `ACTION_CLICK` (solo si se usó).
- `S0_ACCEPT_NO_MATCH`: no se encontró control de aceptar.
- `S0_REJECT_PATH`: deja explícito que el rechazo actual es **solo interno** y
  que **no busca ni toca** la X nativa.

### 4. Capturas antes/después de ACCEPT y REJECT

Cada acción del HUD dispara:

```text
before_accept / after1s_accept / after3s_accept
before_reject / after1s_reject / after3s_reject
```

Cada punto genera `.hierarchy.txt` + `.png`. Los PNG incluyen el HUD, por lo que
sirven para verificar visualmente si tapa la X nativa y si Uber pide un segundo
paso. También se captura `hud_shown`, `rawclick`, `heuristic_ACCEPT_SCREEN` y
`service_connected`.

### 5. Bounds reales del HUD

Al mostrarse o moverse el HUD se registra:

```text
stage=S0_HUD_BOUNDS event=shown|moved|dismissed left=... top=... right=... bottom=... screenW=... screenH=...
```

La jerarquía cruza esos bounds con cada nodo clicable candidato.

### 6. Capacidad de captura

`accessibility_service_config.xml` declara `android:canTakeScreenshot="true"`.
No se agregó `canPerformGestures` para no alterar el comportamiento actual.
Si el gesto no está permitido, quedará registrado como `returned=false` y/o
`cancelled`.

## Cómo recoger la evidencia

1. Instalar el APK de esta etapa.
2. Confirmar en Logcat/`hub_trace.log` la línea `S0_BUILD` con el SHA esperado.
3. Abrir Uber Driver y esperar una oferta.
4. Con el HUD visible, pulsar **ACEPTAR** una vez.
5. En otra oferta, pulsar **RECHAZAR** una vez.
6. Opcional: cerrar una oferta tocando la X nativa (sin HUD) para comparar.
7. Extraer:

```bash
adb exec-out run-as com.marketai.conductorespro cat files/hub_trace.log > hub_trace.log
adb exec-out run-as com.marketai.conductorespro tar cf - files/stage0 > stage0.tar
adb exec-out run-as com.marketai.conductorespro cat databases/calculadora_conductor.db > app.db
```

## Evidencia que responde cada pregunta

| Pregunta | Evidencia |
|---|---|
| Jerarquía de la tarjeta | `.hierarchy.txt` + `S0_HIERARCHY` |
| Nodos, coordenadas, bounds y controles | líneas de nodo + `S0_X_CANDIDATE` / `S0_ACCEPT_CANDIDATE` |
| Resultado real de `ACTION_CLICK` / `dispatchGesture` | `S0_ACTION_CLICK`, `S0_GESTURE_DISPATCH`, `S0_GESTURE_RESULT` |
| Capturas antes/después de ACCEPT/REJECT | `before_*` / `after1s_*` / `after3s_*` `.png` |
| ¿El HUD tapa la X? | `S0_HUD_BOUNDS` + `HUD_OVERLAP` + PNG |
| Pasos reales de Uber para aceptar | secuencia `before → after1s → after3s` y cambios de jerarquía |
| Build utilizado | `S0_BUILD` con `gitSha`, `gitDirty`, `builtAt` |

## Límites deliberados

- No se cambió ningún `if`, estado, transición, persistencia ni estadística.
- No se modificó el detector OCR ni los parsers.
- No se borraron ni migraron datos.
- Las capturas y jerarquías son archivos nuevos; `hub_trace.log` se conserva.
- El enmascarado de textos reduce datos personales; las capturas PNG son locales
  y deben extraerse solo para el diagnóstico.
