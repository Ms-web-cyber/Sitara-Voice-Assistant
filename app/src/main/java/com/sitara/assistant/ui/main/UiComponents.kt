package com.sitara.assistant.ui.main

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.sitara.assistant.R
import kotlin.math.abs

/**
 * 20-bar vertical waveform. Bar heights lerp toward the target:
 *   barHeights[i] += (target - current) * 0.3f
 * Amplitude comes from AudioEngine.onAmplitudeChanged (RMS, normalized 0..1).
 */
class WaveformView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : View(context, attrs, defStyle) {

    private val barCount = 20
    private val heights = FloatArray(barCount)
    private val targets = FloatArray(barCount)
    private var running = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#FF1744")
        style = Paint.Style.FILL
    }

    fun startAnimation() {
        running = true
        postInvalidateOnAnimation()
    }

    fun stopAnimation() {
        running = false
        targets.fill(0f)
        postInvalidateOnAnimation()
    }

    fun setAmplitude(rms: Float) {
        val a = rms.coerceIn(0f, 1f)
        // Spread amplitude across bars with slight variation
        for (i in 0 until barCount) {
            val variation = 0.5f + 0.5f * abs(kotlin.math.sin(i * 0.7f + a * 6))
            targets[i] = a * variation
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val barW = w / barCount * 0.6f
        val gap = w / barCount

        for (i in 0 until barCount) {
            // Lerp toward target
            heights[i] += (targets[i] - heights[i]) * 0.3f
            val bh = maxOf(4f, heights[i] * h)
            val left = i * gap + (gap - barW) / 2f
            val top = (h - bh) / 2f
            paint.alpha = (150 + heights[i] * 105).toInt().coerceIn(150, 255)
            canvas.drawRoundRect(left, top, left + barW, top + bh,
                barW / 2f, barW / 2f, paint)
        }

        val animating = heights.any { abs(it) > 0.01f } || targets.any { it > 0.01f }
        if (running || animating) postInvalidateOnAnimation()
    }
}

// ---------------- Chat ----------------

data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

class ChatAdapter : RecyclerView.Adapter<ChatAdapter.VH>() {

    private val items = mutableListOf<ChatMessage>()

    inner class VH(val view: android.view.View) : RecyclerView.ViewHolder(view) {
        val text: android.widget.TextView = view.findViewById(R.id.chatText)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val layout = if (viewType == 0) R.layout.item_chat_user else R.layout.item_chat_sitara
        val v = android.view.LayoutInflater.from(parent.context)
            .inflate(layout, parent, false)
        return VH(v)
    }

    override fun getItemViewType(position: Int): Int =
        if (items[position].isUser) 0 else 1

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.text.text = items[position].text
    }

    /** Dedup: skip if last SITARA message is identical to the new one. */
    fun addMessage(msg: ChatMessage) {
        if (!msg.isUser && lastSitaraText() == msg.text) return
        items.add(msg)
        notifyItemInserted(items.size - 1)
    }

    fun lastSitaraText(): String? =
        items.lastOrNull { !it.isUser }?.text

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }
}
