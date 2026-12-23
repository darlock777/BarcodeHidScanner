package com.example.barcodehidscanner

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log
import java.util.concurrent.Executors

/**
 * Gestiona el registro del teléfono como teclado Bluetooth HID mediante la API
 * [BluetoothHidDevice] (disponible desde Android 9 / API 28).
 *
 * Permite:
 * 1. Registrar el perfil HID con un descriptor de teclado estándar (Report ID 1).
 * 2. Conectarse o desconectarse de una PC Windows emparejada.
 * 3. Enviar cadenas de texto como pulsaciones reales de teclado (sin software en la PC).
 */
class BluetoothHidKeyboard(
    private val context: Context,
    private val listener: Listener
) {

    interface Listener {
        fun onServiceReady(isRegistered: Boolean)
        fun onConnectionStateChanged(device: BluetoothDevice?, state: Int)
        fun onError(message: String)
    }

    companion object {
        private const val TAG = "BluetoothHidKeyboard"

        // ID de reporte definido en el descriptor HID
        private const val REPORT_ID_KEYBOARD = 1

        // Pausa entre eventos press/release para asegurar que Windows procese cada tecla
        private const val KEY_EVENT_DELAY_MS = 12L

        /**
         * Descriptor HID estándar para un teclado de 6 teclas simultáneas (Boot/Report)
         * con soporte para LEDs (NumLock, CapsLock, ScrollLock), compatible nativamente
         * con Windows sin instalar drivers adicionales.
         */
        val KEYBOARD_REPORT_DESCRIPTOR = byteArrayOf(
            0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop)
            0x09.toByte(), 0x06.toByte(), // Usage (Keyboard)
            0xA1.toByte(), 0x01.toByte(), // Collection (Application)
            0x85.toByte(), REPORT_ID_KEYBOARD.toByte(), // Report ID (1)

            // Byte 0: Modificadores (Ctrl, Shift, Alt, GUI)
            0x05.toByte(), 0x07.toByte(), //   Usage Page (Key Codes)
            0x19.toByte(), 0xE0.toByte(), //   Usage Minimum (224 - Left Control)
            0x29.toByte(), 0xE7.toByte(), //   Usage Maximum (231 - Right GUI)
            0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
            0x25.toByte(), 0x01.toByte(), //   Logical Maximum (1)
            0x75.toByte(), 0x01.toByte(), //   Report Size (1)
            0x95.toByte(), 0x08.toByte(), //   Report Count (8)
            0x81.toByte(), 0x02.toByte(), //   Input (Data, Variable, Absolute)

            // Byte 1: Reservado
            0x95.toByte(), 0x01.toByte(), //   Report Count (1)
            0x75.toByte(), 0x08.toByte(), //   Report Size (8)
            0x81.toByte(), 0x01.toByte(), //   Input (Constant)

            // Output report para LEDs de teclado (5 bits + 3 bits relleno)
            0x95.toByte(), 0x05.toByte(), //   Report Count (5)
            0x75.toByte(), 0x01.toByte(), //   Report Size (1)
            0x05.toByte(), 0x08.toByte(), //   Usage Page (LEDs)
            0x19.toByte(), 0x01.toByte(), //   Usage Minimum (Num Lock)
            0x29.toByte(), 0x05.toByte(), //   Usage Maximum (Kana)
            0x91.toByte(), 0x02.toByte(), //   Output (Data, Variable, Absolute)
            0x95.toByte(), 0x01.toByte(), //   Report Count (1)
            0x75.toByte(), 0x03.toByte(), //   Report Size (3)
            0x91.toByte(), 0x01.toByte(), //   Output (Constant)

            // Bytes 2..7: Hasta 6 teclas presionadas simultáneamente
            0x95.toByte(), 0x06.toByte(), //   Report Count (6)
            0x75.toByte(), 0x08.toByte(), //   Report Size (8)
            0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
            0x25.toByte(), 0x65.toByte(), //   Logical Maximum (101)
            0x05.toByte(), 0x07.toByte(), //   Usage Page (Key Codes)
            0x19.toByte(), 0x00.toByte(), //   Usage Minimum (0)
            0x29.toByte(), 0x65.toByte(), //   Usage Maximum (101)
            0x81.toByte(), 0x00.toByte(), //   Input (Data, Array)

            0xC0.toByte()                 // End Collection
        )
    }

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    val bluetoothAdapter: BluetoothAdapter? = bluetoothManager.adapter

    private val callbackExecutor = Executors.newSingleThreadExecutor()
    private val sendExecutor = Executors.newSingleThreadExecutor()

    private var hidDevice: BluetoothHidDevice? = null
    private var isRegistered = false
    var connectedDevice: BluetoothDevice? = null
        private set

    val isConnected: Boolean
        get() = connectedDevice != null

    /**
     * Inicia el enlace con el perfil BluetoothHidDevice del sistema.
     */
    fun initialize() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            listener.onError("El dispositivo no cuenta con Bluetooth.")
            return
        }
        val supported = adapter.getProfileProxy(
            context,
            serviceListener,
            BluetoothProfile.HID_DEVICE
        )
        if (!supported) {
            listener.onError("Este dispositivo no soporta el perfil Bluetooth HID.")
        }
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hidDevice = proxy as? BluetoothHidDevice
            registerHidApp()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hidDevice = null
            isRegistered = false
            connectedDevice = null
            listener.onServiceReady(false)
            listener.onConnectionStateChanged(null, BluetoothProfile.STATE_DISCONNECTED)
        }
    }

    /**
     * Registra esta aplicación ante el stack Bluetooth como un teclado HID.
     */
    @SuppressLint("MissingPermission")
    private fun registerHidApp() {
        val hid = hidDevice ?: return
        val sdpSettings = BluetoothHidDeviceAppSdpSettings(
            "Escáner HID Android",
            "Teclado escáner de códigos de barras",
            "BarcodeHidScanner",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD,
            KEYBOARD_REPORT_DESCRIPTOR
        )

        try {
            val result = hid.registerApp(sdpSettings, null, null, callbackExecutor, hidCallback)
            if (!result) {
                listener.onError("No se pudo registrar el servicio Bluetooth HID.")
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Sin permiso Bluetooth para registrar HID", e)
            listener.onError("Faltan permisos de Bluetooth.")
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isRegistered = registered
            Log.d(TAG, "onAppStatusChanged: registered=$registered, plugged=${pluggedDevice?.name}")
            listener.onServiceReady(registered)

            // Si Windows ya estaba emparejado y se reconecta automáticamente
            if (registered && pluggedDevice != null) {
                connectedDevice = pluggedDevice
                listener.onConnectionStateChanged(pluggedDevice, BluetoothProfile.STATE_CONNECTED)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            Log.d(TAG, "onConnectionStateChanged: device=${device?.name}, state=$state")
            connectedDevice = if (state == BluetoothProfile.STATE_CONNECTED) device else null
            listener.onConnectionStateChanged(device, state)
        }

        @SuppressLint("MissingPermission")
        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            // Responder con un reporte vacío cuando el host consulta el estado del teclado
            val emptyReport = ByteArray(8)
            hidDevice?.replyReport(device, type, id, emptyReport)
        }

        @SuppressLint("MissingPermission")
        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            // Confirmar recepción de reportes de salida (p. ej. cambio de estado de LEDs)
            hidDevice?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }

        @SuppressLint("MissingPermission")
        override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {
            // Aceptar protocolo Report/Boot sin errores
            hidDevice?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }
    }

    /**
     * Devuelve la lista de dispositivos Bluetooth ya emparejados con el teléfono.
     */
    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> {
        return try {
            bluetoothAdapter?.bondedDevices?.toList().orEmpty()
        } catch (e: SecurityException) {
            Log.e(TAG, "Error leyendo dispositivos emparejados", e)
            emptyList()
        }
    }

    /**
     * Inicia la conexión HID hacia una PC previamente emparejada.
     */
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice): Boolean {
        val hid = hidDevice ?: return false
        if (!isRegistered) {
            listener.onError("El perfil HID aún no está registrado.")
            return false
        }
        return try {
            listener.onConnectionStateChanged(device, BluetoothProfile.STATE_CONNECTING)
            hid.connect(device)
        } catch (e: SecurityException) {
            Log.e(TAG, "Sin permiso para conectar Bluetooth HID", e)
            listener.onError("Faltan permisos para conectar por Bluetooth.")
            false
        }
    }

    /**
     * Desconecta el dispositivo HID actual.
     */
    @SuppressLint("MissingPermission")
    fun disconnect(): Boolean {
        val hid = hidDevice ?: return false
        val device = connectedDevice ?: return false
        return try {
            hid.disconnect(device)
        } catch (e: SecurityException) {
            Log.e(TAG, "Sin permiso para desconectar Bluetooth HID", e)
            false
        }
    }

    /**
     * Envía una cadena de texto carácter por carácter como pulsaciones de teclado HID.
     * Se ejecuta en un hilo secundario para no bloquear la interfaz ni la cámara.
     *
     * @param text Código de barras leído.
     * @param appendEnter Si es true, envía la tecla Enter al finalizar.
     * @param onComplete Callback invocado al terminar con true si se envió todo.
     */
    @SuppressLint("MissingPermission")
    fun sendText(
        text: String,
        appendEnter: Boolean,
        onComplete: (Boolean) -> Unit
    ) {
        val hid = hidDevice
        val host = connectedDevice
        if (hid == null || host == null) {
            onComplete(false)
            return
        }

        sendExecutor.execute {
            var allOk = true
            try {
                for (char in text) {
                    val keyPair = HidKeyMap.toHidKey(char) ?: continue
                    if (!sendKeyStroke(hid, host, keyPair.first, keyPair.second)) {
                        allOk = false
                        break
                    }
                }
                if (allOk && appendEnter) {
                    allOk = sendKeyStroke(hid, host, HidKeyMap.MODIFIER_NONE, HidKeyMap.KEY_ENTER)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error enviando reporte HID", e)
                allOk = false
            }
            onComplete(allOk)
        }
    }

    /**
     * Envía un ciclo completo de tecla: PRESIONAR -> esperar -> SOLTAR -> esperar.
     */
    @SuppressLint("MissingPermission")
    private fun sendKeyStroke(
        hid: BluetoothHidDevice,
        host: BluetoothDevice,
        modifier: Byte,
        keyCode: Byte
    ): Boolean {
        val pressReport = byteArrayOf(modifier, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00)
        val releaseReport = ByteArray(8)

        val pressed = hid.sendReport(host, REPORT_ID_KEYBOARD, pressReport)
        Thread.sleep(KEY_EVENT_DELAY_MS)
        val released = hid.sendReport(host, REPORT_ID_KEYBOARD, releaseReport)
        Thread.sleep(KEY_EVENT_DELAY_MS)

        return pressed && released
    }

    /**
     * Libera el perfil HID y cierra los ejecutores al destruir la Activity.
     */
    @SuppressLint("MissingPermission")
    fun release() {
        try {
            hidDevice?.unregisterApp()
            hidDevice?.let { proxy ->
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error liberando recursos HID", e)
        } finally {
            hidDevice = null
            connectedDevice = null
            isRegistered = false
            callbackExecutor.shutdownNow()
            sendExecutor.shutdownNow()
        }
    }
}
