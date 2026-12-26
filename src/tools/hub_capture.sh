#!/usr/bin/env bash
# Captura en tiempo real de una sesión de diagnóstico de Conductores Pro.
#
# Uso:
#   tools/hub_capture.sh [directorio_salida]
#
# Requiere: teléfono conectado por USB, depuración USB autorizada, APK debug
# instalado (applicationId com.marketai.conductorespro).
#
# Genera en el directorio de salida:
#   logcat_full.txt  -> todo el logcat
#   logcat_hub.txt   -> solo las líneas relevantes para el HUB
#   hub_trace.txt    -> traza interna de la app (files/hub_trace.log)
#   device.txt       -> modelo, Android y versión instalada

set -u

PKG="com.marketai.conductorespro"
OUT="${1:-/tmp/opencode/hub-session-$(date +%Y%m%d_%H%M%S)}"

if ! adb devices | awk 'NR > 1 && $2 == "device" { found = 1 } END { exit(found ? 0 : 1) }'; then
    echo "ERROR: no hay ningún dispositivo ADB autorizado." >&2
    echo "Conectá el teléfono, desbloquealo y aceptá 'Permitir depuración USB'." >&2
    echo "Estado actual:" >&2
    adb devices -l >&2
    exit 1
fi

mkdir -p "$OUT" || exit 1

{
    echo "capturado_en=$(date -Iseconds)"
    echo "--- adb devices ---"
    adb devices -l
    echo "--- propiedades ---"
    adb shell getprop ro.product.manufacturer
    adb shell getprop ro.product.model
    adb shell getprop ro.build.version.release
    adb shell getprop ro.build.version.sdk
    echo "--- paquete ---"
    adb shell pm path "$PKG"
    adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode|firstInstallTime|lastUpdateTime"
} > "$OUT/device.txt" 2>&1

if ! adb shell pm path "$PKG" | grep -q "package:"; then
    echo "ERROR: $PKG no está instalado en el teléfono." >&2
    echo "Instalalo con: adb install -r app/build/outputs/apk/debug/app-debug.apk" >&2
    exit 1
fi

adb logcat -c

echo "Capturando en: $OUT"
echo "Hacé las pruebas (Uber, DiDi, Cabify). Ctrl+C para terminar."
echo

cleanup() {
    trap - INT TERM EXIT
    echo
    echo "Cerrando captura..."
    adb shell run-as "$PKG" cat files/hub_trace.log > "$OUT/hub_trace.txt" 2>/dev/null || true
    kill "$LOGPID" 2>/dev/null || true
    wait "$LOGPID" 2>/dev/null || true
    {
        echo
        echo "=== Traza interna (últimas líneas) ==="
        tail -n 40 "$OUT/hub_trace.txt" 2>/dev/null || true
    }
    echo
    echo "Archivos:"
    echo "  $OUT/logcat_full.txt"
    echo "  $OUT/logcat_hub.txt"
    echo "  $OUT/hub_trace.txt"
    echo "  $OUT/device.txt"
    exit 0
}

trap cleanup INT TERM EXIT

adb logcat -v threadtime > "$OUT/logcat_full.txt" &
LOGPID=$!

tail -n 0 -F "$OUT/logcat_full.txt" 2>/dev/null \
    | grep --line-buffered -E "HUB_TRACE|TripOfferAccessibilityService|LiveOfferAssistant|HubEngine|MultiAppTripManager|CalculadoraApp|ScreenCaptureService|Room|SQLite|AndroidRuntime" \
    | tee "$OUT/logcat_hub.txt"

# El bucle solo se alcanza si el logcat termina solo. Mantiene el script vivo
# si la app se reinicia.
wait "$LOGPID"
