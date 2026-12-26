# Auditoría — coherencia entre configuración y base de datos al restaurar

## Hallazgo
La restauración escribía primero los datos de Room y, después de confirmar la transacción, intentaba guardar la configuración en `SharedPreferences`. `PreferencesManager.saveConfig()` usaba `apply()` y absorbía excepciones; si la persistencia de configuración fallaba, el usuario recibía un error aunque los viajes, rutas y demás tablas ya hubieran sido reemplazados. La copia previa existía, pero la operación no quedaba coordinada entre ambos almacenes.

## Corrección aplicada
- Se agregó `saveConfigVerified()`: serializa, usa `commit()` y comprueba la lectura persistida antes de devolver éxito.
- `restorePendingBackup()` guarda y verifica primero la configuración fusionada, manteniendo intactos licencia, Mercado Pago, identidad y estados transitorios mediante `applyingBackup()`.
- Si la configuración no puede persistirse, la restauración de Room no comienza.
- Si la transacción Room falla, Room revierte sus tablas y la configuración se restaura al valor previo mediante otra escritura verificada.
- Se agregó una prueba Robolectric para comprobar que la escritura verificada es visible desde una nueva instancia del gestor.

## Alcance y límite
Room sigue usando una única transacción para viajes, rutas, sesiones, eventos, ofertas procesadas e incidentes. SharedPreferences y Room no comparten una transacción física; el nuevo orden evita el caso previo de DB confirmada con configuración fallida y agrega rollback compensatorio ante error de Room. La copia automática previa sigue siendo la salvaguarda para recuperación manual.

## Validación
Prueba agregada; ejecución de Gradle pendiente de la compilación integral acordada en el PC del usuario.
