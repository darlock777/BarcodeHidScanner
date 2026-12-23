# Escáner de Códigos de Barras Bluetooth HID (Android)

Aplicación Android que usa la cámara trasera (ZXing) para escanear códigos de barras (**EAN-13, EAN-8, UPC-A y Code 128**) y enviar los caracteres a una PC Windows como si fueran pulsaciones de teclado físico mediante la API nativa `BluetoothHidDevice` (Android 9 / API 28+).

No requiere instalar ningún programa adicional en la PC.

## Requisitos

- **Android Studio** (Iguana / Jellyfish / Koala o superior)
- **JDK 17**
- **Teléfono físico con Android 9.0 (API 28) o superior** (el emulador de Android no soporta `BluetoothHidDevice`)
- **PC con Windows 10/11** con Bluetooth activo

## Estructura del proyecto

- `app/src/main/java/com/example/barcodehidscanner/MainActivity.kt` — Interfaz principal, permisos, escaneo continuo ZXing e historial.
- `app/src/main/java/com/example/barcodehidscanner/BluetoothHidKeyboard.kt` — Registro del perfil `BluetoothHidDevice`, descriptor HID de teclado, conexión/desconexión y envío de reportes.
- `app/src/main/java/com/example/barcodehidscanner/HidKeyMap.kt` — Conversión de caracteres ASCII a códigos de tecla HID (layout US QWERTY).
- `app/src/main/java/com/example/barcodehidscanner/ScanHistoryItem.kt` — Modelo de datos del historial.
- `app/src/main/java/com/example/barcodehidscanner/ScanHistoryAdapter.kt` — Adaptador `RecyclerView` para mostrar el historial.
- `app/src/main/res/layout/activity_main.xml` — Diseño de la pantalla (cámara, botones Bluetooth, switch Enter e historial).

## Cómo compilar y ejecutar en Android Studio

1. Abre **Android Studio** → **Open** y selecciona la carpeta `BarcodeHidScanner`.
2. Espera a que Gradle sincronice las dependencias (descargará `zxing-android-embedded:4.3.0`).
3. Conecta tu teléfono Android físico por USB con **Depuración USB** habilitada.
4. Pulsa **Run (▶)** para instalar la app en el teléfono.
5. Al abrirla por primera vez, acepta los permisos de **Cámara** y **Bluetooth** (`Dispositivos cercanos` en Android 12+).

## Cómo emparejar con Windows (sin software adicional)

1. En la app, pulsa **"Hacer visible"** para que el teléfono sea detectable durante 120 segundos.
2. En Windows, ve a **Configuración → Bluetooth y dispositivos → Agregar dispositivo → Bluetooth**.
3. Selecciona tu teléfono en la lista y confirma el código de emparejamiento en ambos dispositivos.
4. Si no se conecta automáticamente como teclado, vuelve a la app y pulsa **"Conectar PC"**, luego selecciona tu computadora.
5. Abre el Bloc de notas, Excel o cualquier campo de texto en Windows y escanea un código de barras: el texto se escribirá automáticamente (con **Enter** opcional al final).

## Notas importantes

- **Teclado en Windows**: los códigos HID de letras/números (`0-9`, `a-z`, `A-Z`) funcionan en cualquier idioma. Para símbolos especiales en **Code 128** (como `-`, `/`, `:`, `_`), `HidKeyMap` usa la distribución estándar **US QWERTY**. Si usas teclado en Español en Windows y notas algún símbolo distinto, ajusta las constantes correspondientes en `HidKeyMap.kt`.
- **Soporte de hardware**: algunos fabricantes antiguos o gamas muy bajas deshabilitan el perfil `BluetoothHidDevice` en su firmware. La app lo detectará y mostrará un aviso si ocurre.
- **Anti-rebote**: la app espera `1500 ms` antes de volver a aceptar el mismo código y `700 ms` entre códigos distintos para evitar lecturas duplicadas accidentales.
