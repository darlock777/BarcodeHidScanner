package com.example.barcodehidscanner

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.barcodehidscanner.databinding.ItemScanHistoryBinding

/**
 * Adaptador para mostrar los códigos escaneados en un RecyclerView.
 */
class ScanHistoryAdapter : RecyclerView.Adapter<ScanHistoryAdapter.HistoryViewHolder>() {

    private val items = mutableListOf<ScanHistoryItem>()

    inner class HistoryViewHolder(
        private val binding: ItemScanHistoryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ScanHistoryItem) {
            binding.tvBarcodeValue.text = item.value
            binding.tvBarcodeMeta.text = "${item.format}  •  ${item.timestamp}"

            val context = binding.root.context
            if (item.sentViaHid) {
                binding.tvSendStatus.text = "ENVIADO"
                binding.tvSendStatus.setTextColor(
                    ContextCompat.getColor(context, R.color.status_ok)
                )
            } else {
                binding.tvSendStatus.text = "SOLO LOCAL"
                binding.tvSendStatus.setTextColor(
                    ContextCompat.getColor(context, R.color.status_warn)
                )
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val binding = ItemScanHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return HistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    /**
     * Inserta un nuevo código al inicio de la lista (el más reciente arriba).
     */
    fun addItem(item: ScanHistoryItem) {
        items.add(0, item)
        notifyItemInserted(0)
    }

    /**
     * Elimina todos los elementos del historial.
     */
    fun clear() {
        val size = items.size
        items.clear()
        notifyItemRangeRemoved(0, size)
    }
}
