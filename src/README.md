# Conductores Pro

> **Un producto desarrollado por MarketAi & Entre Viajes y Pasajeros**

Asistente inteligente en tiempo real para conductores de plataformas de transporte compartido (**Uber, DiDi, Cabify, InDrive y aRemo**). Calcula rentabilidad neta real por kilómetro y por hora, detecta zonas de riesgo con rangos de altura de calles, gestiona desconexión multi-app y sincroniza cierres diarios de caja.

---

## 🤝 Patrocinador Oficial & Co-creador

Agradecemos especialmente la colaboración y patrocinio del canal de YouTube:

### 📺 **Entre Viajes y Pasajeros**
- **Canal de YouTube:** [@entreviajesypasajero](https://www.youtube.com/@entreviajesypasajero)
- **Rol en el proyecto:** Patrocinador oficial y consultor experto en dinámicas reales de conducción en calle, pruebas de campo de tarifas, tiempos de viaje en Uber y DiDi, y diseño de la experiencia de usuario para choferes.

---

## 🚀 Características Principales

1. **Lectura Inteligente de Ofertas (OCR & Accesibilidad)**:
   - Detección precisa de tarifas, distancias y tiempos en Uber, DiDi, Cabify e InDrive.
   - Algoritmo de descarte de decimales erróneos y validación de ratios de tarifa por km.
   
2. **Cálculo de Ganancia Neta Real**:
   - Deducción exacta según tipo de combustible: Nafta, GNC, Eléctrico o Mixto.
   - Descuento de comisiones específicas (ej. 10% en InDrive).
   - Cálculo de desgaste por kilómetro y tiempo muerto.

3. **Filtro de Zonas Peligrosas por Altura / Rango de Calles**:
   - Configuración de reglas como `"Callao 2000-7000"` o `"Rivadavia 8000 al 12000"`.
   - Alerta únicamente si el punto de recogida o destino cae dentro del tramo de riesgo.

4. **Protección Multi-App**:
   - Silencia ofertas de otras aplicaciones al iniciar un viaje para no interrumpir el GPS.
   - Reconexión escalonada de todas las aplicaciones instaladas al finalizar el viaje.
   - Detección automática de aceptación nativa y finalización de viajes.

5. **Estadísticas y Cierres de Turno Reales**:
   - Integración con el Cierre Diario manual del conductor para que las métricas reflejen el dinero real ingresado por app y los kilómetros recorridos.

---

## 🛠️ Requisitos de Compilación

- Android Studio Iguana / Ladybug o superior.
- JDK 17 o superior.
- Android SDK 34 (UpsideDownCake).
- Gradle 8.5+.

### Comandos útiles:

```bash
# Correr tests unitarios
./gradlew testDebugUnitTest --no-daemon

# Compilar APK Release
./gradlew assembleRelease --no-daemon
```
El APK se genera en: `app/build/outputs/apk/release/app-release.apk`
