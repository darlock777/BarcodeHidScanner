package com.example.barcodehidscanner

/**
 * Representa un código de barras registrado en el historial de la pantalla.
 */
data class ScanHistoryItem(
    val value: String,
    val format: String,
    val timestamp: String,
    val sentViaHid: Boolean
)
