package com.example.barcodehidscanner

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.barcodehidscanner.databinding.ActivityMainBinding
import com.google.zxing.BarcodeFormat
import com.google.zxing.ResultPoint
import com.google.zxing.client.android.BeepManager
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pantalla principal de la aplicación:
 * - Vista de cámara trasera para escanear EAN-13, EAN-8, UPC-A y Code 128.
 * - Control de conexión/desconexión Bluetooth HID hacia una PC Windows.
 * - Historial básico de códigos escaneados en la sesión.
 */
class MainActivity : AppCompatActivity(), BluetoothHidKeyboard.Listener {

    companion object {
        // Tiempo mínimo entre dos lecturas del mismo código para evitar duplicados
        private const val SAME_CODE_DEBOUNCE_MS = 1500L
        // Tiempo mínimo entre cualquier par de lecturas consecutivas
        private const val ANY_CODE_DEBOUNCE_MS = 700L
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var hidKeyboard: BluetoothHidKeyboard
    private lateinit var beepManager: BeepManager
    private val historyAdapter = ScanHistoryAdapter()

    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var lastScannedCode: String? = null
    private var lastScanTimestamp = 0L
    private var isCameraPermissionGranted = false
    private var isHidInitialized = false

    // Lanzador para solicitar permisos de cámara y Bluetooth en tiempo de ejecución
    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        isCameraPermissionGranted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        if (isCameraPermissionGranted) {
            binding.barcodeScannerView.resume()
        } else {
            Toast.makeText(
                this,
                "Se necesita permiso de cámara para escanear códigos.",
                Toast.LENGTH_LONG
            ).show()
        }

        if (hasBluetoothPermissions()) {
            ensureBluetoothEnabledAndInitHid()
        } else {
            updateStatusUi(getString(R.string.status_disconnected), R.color.status_off)
            Toast.makeText(
                this,
                "Se necesitan permisos de Bluetooth para actuar como teclado HID.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // Lanzador para activar Bluetooth si el usuario lo tenía apagado
    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (hidKeyboard.bluetoothAdapter?.isEnabled == true) {
            initHidIfNeeded()
        } else {
            updateStatusUi(getString(R.string.status_bt_off), R.color.status_off)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        beepManager = BeepManager(this).apply {
            isBeepEnabled = true
            isVibrateEnabled = true
        }
        hidKeyboard = BluetoothHidKeyboard(this, this)

        setupRecyclerView()
        setupScanner()
        setupButtons()
        requestRequiredPermissions()
    }

    private fun setupRecyclerView() {
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = historyAdapter
        updateEmptyHistoryVisibility()
    }

    /**
     * Configura ZXing para decodificar únicamente EAN-13, EAN-8, UPC-A y Code 128
     * usando la cámara trasera de forma continua.
     */
    private fun setupScanner() {
        val supportedFormats = listOf(
            BarcodeFormat.EAN_13,
            BarcodeFormat.EAN_8,
            BarcodeFormat.UPC_A,
            BarcodeFormat.CODE_128
        )
        binding.barcodeScannerView.barcodeView.decoderFactory =
            DefaultDecoderFactory(supportedFormats)
        binding.barcodeScannerView.setStatusText(getString(R.string.scanner_prompt))
        binding.barcodeScannerView.decodeContinuous(barcodeCallback)
    }

    private fun setupButtons() {
        binding.btnConnectToggle.setOnClickListener {
            if (!hasBluetoothPermissions()) {
                requestRequiredPermissions()
                return@setOnClickListener
            }
            if (hidKeyboard.bluetoothAdapter?.isEnabled != true) {
                promptEnableBluetooth()
                return@setOnClickListener
            }
            if (hidKeyboard.isConnected) {
                hidKeyboard.disconnect()
            } else {
                showPairedDevicesDialog()
            }
        }

        binding.btnDiscoverable.setOnClickListener {
            if (!hasBluetoothPermissions()) {
                requestRequiredPermissions()
                return@setOnClickListener
            }
            makeDeviceDiscoverable()
        }

        binding.btnClearHistory.setOnClickListener {
            historyAdapter.clear()
            updateEmptyHistoryVisibility()
        }
    }

    /**
     * Callback que se dispara cada vez que la cámara detecta un código de barras.
     */
    private val barcodeCallback = object : BarcodeCallback {
        override fun barcodeResult(result: BarcodeResult?) {
            val text = result?.text?.takeIf { it.isNotEmpty() } ?: return
            val formatName = result.barcodeFormat?.name ?: "UNKNOWN"

            // Anti-rebote para evitar enviar el mismo código decenas de veces por segundo
            val now = SystemClock.elapsedRealtime()
            val elapsed = now - lastScanTimestamp
            if (elapsed < ANY_CODE_DEBOUNCE_MS) return
            if (text == lastScannedCode && elapsed < SAME_CODE_DEBOUNCE_MS) return

            lastScannedCode = text
            lastScanTimestamp = now

            beepManager.playBeepSoundAndVibrate()
            handleScannedBarcode(text, formatName)
        }

        override fun possibleResultPoints(resultPoints: MutableList<ResultPoint>?) {
            // No requerido
        }
    }

    /**
     * Envía el código escaneado por Bluetooth HID (si hay una PC conectada)
     * y lo agrega al historial en pantalla.
     */
    private fun handleScannedBarcode(value: String, format: String) {
        val timeText = timeFormatter.format(Date())
        val sendEnter = binding.switchSendEnter.isChecked

        if (hidKeyboard.isConnected) {
            hidKeyboard.sendText(value, sendEnter) { success ->
                runOnUiThread {
                    addHistoryEntry(value, format, timeText, sentViaHid = success)
                    if (!success) {
                        Toast.makeText(
                            this,
                            "No se pudo enviar el código por Bluetooth HID.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        } else {
            addHistoryEntry(value, format, timeText, sentViaHid = false)
            Toast.makeText(
                this,
                "Código leído ($value). Conecta la PC para escribirlo automáticamente.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun addHistoryEntry(
        value: String,
        format: String,
        timestamp: String,
        sentViaHid: Boolean
    ) {
        historyAdapter.addItem(
            ScanHistoryItem(
                value = value,
                format = format,
                timestamp = timestamp,
                sentViaHid = sentViaHid
            )
        )
        binding.rvHistory.scrollToPosition(0)
        updateEmptyHistoryVisibility()
    }

    private fun updateEmptyHistoryVisibility() {
        binding.tvEmptyHistory.visibility =
            if (historyAdapter.itemCount == 0) View.VISIBLE else View.GONE
    }

    /**
     * Muestra un diálogo para elegir la PC Windows previamente emparejada.
     */
    @SuppressLint("MissingPermission")
    private fun showPairedDevicesDialog() {
        initHidIfNeeded()
        val pairedDevices = hidKeyboard.getPairedDevices()

        if (pairedDevices.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("No hay dispositivos emparejados")
                .setMessage(
                    "Pulsa \"Hacer visible\" y desde Windows ve a:\n" +
                        "Configuración > Bluetooth y dispositivos > Agregar dispositivo.\n\n" +
                        "Una vez emparejado, vuelve a pulsar \"Conectar PC\"."
                )
                .setPositiveButton("Entendido", null)
                .show()
            return
        }

        val labels = pairedDevices.map { device ->
            val name = device.name ?: "Dispositivo sin nombre"
            "$name\n${device.address}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Selecciona tu PC Windows")
            .setItems(labels) { _, index ->
                hidKeyboard.connect(pairedDevices[index])
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /**
     * Hace visible el teléfono durante 120 segundos para que Windows lo detecte
     * y lo empareje como un teclado Bluetooth.
     */
    @SuppressLint("MissingPermission")
    private fun makeDeviceDiscoverable() {
        initHidIfNeeded()
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
        }
        startActivity(intent)
    }

    private fun requestRequiredPermissions() {
        val needed = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.CAMERA)
        } else {
            isCameraPermissionGranted = true
        }

        // En Android 12+ (API 31) BLUETOOTH_CONNECT y BLUETOOTH_SCAN son permisos en tiempo de ejecución
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.BLUETOOTH_SCAN)
            }
        }

        if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed.toTypedArray())
        } else {
            ensureBluetoothEnabledAndInitHid()
        }
    }

    private fun hasBluetoothPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun ensureBluetoothEnabledAndInitHid() {
        val adapter = hidKeyboard.bluetoothAdapter
        if (adapter == null) {
            updateStatusUi(getString(R.string.status_unsupported), R.color.status_off)
            return
        }
        if (!adapter.isEnabled) {
            updateStatusUi(getString(R.string.status_bt_off), R.color.status_off)
            promptEnableBluetooth()
            return
        }
        initHidIfNeeded()
    }

    @SuppressLint("MissingPermission")
    private fun promptEnableBluetooth() {
        val enableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
        enableBluetoothLauncher.launch(enableIntent)
    }

    private fun initHidIfNeeded() {
        if (isHidInitialized) return
        isHidInitialized = true
        updateStatusUi(getString(R.string.status_registering), R.color.status_warn)
        hidKeyboard.initialize()
    }

    // ---- Callbacks de BluetoothHidKeyboard.Listener ----

    override fun onServiceReady(isRegistered: Boolean) {
        runOnUiThread {
            if (isRegistered) {
                if (!hidKeyboard.isConnected) {
                    updateStatusUi(getString(R.string.status_ready), R.color.status_warn)
                }
            } else {
                isHidInitialized = false
                updateStatusUi(getString(R.string.status_disconnected), R.color.status_off)
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
        runOnUiThread {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    val name = device?.name ?: device?.address ?: "PC"
                    updateStatusUi(getString(R.string.status_connected, name), R.color.status_ok)
                    binding.btnConnectToggle.text = getString(R.string.btn_disconnect)
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    updateStatusUi(getString(R.string.status_connecting), R.color.status_warn)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    updateStatusUi(getString(R.string.status_disconnected), R.color.status_off)
                    binding.btnConnectToggle.text = getString(R.string.btn_connect)
                }
            }
        }
    }

    override fun onError(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            updateStatusUi(message, R.color.status_off)
        }
    }

    private fun updateStatusUi(text: String, colorResId: Int) {
        binding.tvBluetoothStatus.text = text
        val dotDrawable = binding.statusDot.background as? GradientDrawable
        dotDrawable?.setColor(ContextCompat.getColor(this, colorResId))
    }

    // ---- Ciclo de vida ----

    override fun onResume() {
        super.onResume()
        if (isCameraPermissionGranted) {
            binding.barcodeScannerView.resume()
        }
    }

    override fun onPause() {
        super.onPause()
        binding.barcodeScannerView.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        hidKeyboard.release()
    }
}
