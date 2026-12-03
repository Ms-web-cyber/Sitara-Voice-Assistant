package com.sitara.assistant.ui.artex

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.sitara.assistant.R
import com.sitara.assistant.artex.ArtexEngine
import com.sitara.assistant.artex.ArtexEngine.Finding
import com.sitara.assistant.artex.ArtexEngine.Severity

/**
 * ARTEX recon screen — real network tools running on the phone.
 * Findings are bound to the target, exactly like ARTEX binds
 * evidence to assets.
 */
class ArtexActivity : AppCompatActivity() {

    private lateinit var targetInput: EditText
    private lateinit var progressText: TextView
    private lateinit var scanProgress: ProgressBar
    private lateinit var findingsCount: TextView
    private lateinit var findingsList: RecyclerView
    private lateinit var adapter: FindingAdapter

    private val mainHandler = Handler(Looper.getMainLooper())
    private var running = false
    private val findings = mutableListOf<Finding>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_artex)

        targetInput = findViewById(R.id.targetInput)
        progressText = findViewById(R.id.progressText)
        scanProgress = findViewById(R.id.scanProgress)
        findingsCount = findViewById(R.id.findingsCount)
        findingsList = findViewById(R.id.findingsList)

        findViewById<ImageButton>(R.id.backBtn).setOnClickListener { finish() }

        adapter = FindingAdapter(findings)
        findingsList.layoutManager = LinearLayoutManager(this)
        findingsList.adapter = adapter

        findViewById<Button>(R.id.scanBtn).setOnClickListener { runFullScan() }
        findViewById<Button>(R.id.toolPortScan).setOnClickListener { runTool("port") }
        findViewById<Button>(R.id.toolHttp).setOnClickListener { runTool("http") }
        findViewById<Button>(R.id.toolDns).setOnClickListener { runTool("dns") }
        findViewById<Button>(R.id.toolUdp).setOnClickListener { runTool("udp") }
        findViewById<Button>(R.id.clearBtn).setOnClickListener {
            findings.clear()
            adapter.notifyDataSetChanged()
            updateCount()
            progressText.text = "Cleared. Naya target daalo."
            scanProgress.visibility = View.GONE
        }
    }

    private fun target(): String? {
        val t = targetInput.text.toString().trim()
        if (t.isEmpty()) {
            Toast.makeText(this, "Pehle target daalo (domain ya IP)", Toast.LENGTH_SHORT).show()
            return null
        }
        return t.trimEnd('/')
    }

    private fun setRunning(on: Boolean, msg: String) {
        running = on
        progressText.text = msg
        scanProgress.visibility = if (on) View.VISIBLE else View.GONE
        if (on) scanProgress.progress = 0
    }

    private fun runFullScan() {
        if (running) return
        val t = target() ?: return
        setRunning(true, "ARTEX: full recon chal raha hai → $t")
        ArtexEngine.probeHost(t, ::addFinding) {
            ArtexEngine.portScan(t, ArtexEngine.defaultPorts(), 350,
                ::addFinding, { done, total ->
                    mainHandler.post {
                        if (running) {
                            scanProgress.progress = done * 100 / total
                            progressText.text = "port-scan: $done/$total ports → $t"
                        }
                    }
                }, {
                    ArtexEngine.dnsEnum(t, ::addFinding) {
                        ArtexEngine.httpProbe(t, ::addFinding) {
                            mainHandler.post {
                                setRunning(false, "Recon complete — ${findings.size} findings (evidence bound to $t)")
                            }
                        }
                    }
                })
        }
    }

    private fun runTool(tool: String) {
        if (running) return
        val t = target() ?: return
        when (tool) {
            "port" -> {
                setRunning(true, "port-scan → $t")
                ArtexEngine.portScan(t, ArtexEngine.defaultPorts(), 350,
                    ::addFinding, { done, total ->
                        mainHandler.post {
                            if (running) {
                                scanProgress.progress = done * 100 / total
                                progressText.text = "port-scan: $done/$total"
                            }
                        }
                    }, {
                        mainHandler.post { setRunning(false, "port-scan done — ${findings.size} findings") }
                    })
            }
            "http" -> {
                setRunning(true, "http-probe → $t")
                ArtexEngine.httpProbe(t, ::addFinding) {
                    mainHandler.post { setRunning(false, "http-probe done") }
                }
            }
            "dns" -> {
                setRunning(true, "dns-enum → $t")
                ArtexEngine.dnsEnum(t, ::addFinding) {
                    mainHandler.post { setRunning(false, "dns-enum done") }
                }
            }
            "udp" -> {
                setRunning(true, "udp-probe → $t (coarse)")
                val ports = intArrayOf(53, 67, 123, 161, 500, 1900, 5353)
                var i = 0
                fun next() {
                    if (i >= ports.size) {
                        mainHandler.post { setRunning(false, "udp-probe done") }
                        return
                    }
                    val p = ports[i++]
                    ArtexEngine.udpProbe(t, p, ::addFinding) {
                        mainHandler.post {
                            if (running) progressText.text = "udp-probe: ${i}/${ports.size}"
                        }
                        next()
                    }
                }
                next()
            }
        }
    }

    private fun addFinding(f: Finding) {
        mainHandler.post {
            findings.add(0, f)
            adapter.notifyItemInserted(0)
            findingsList.scrollToPosition(0)
            updateCount()
        }
    }

    private fun updateCount() {
        val crit = findings.count { it.severity == Severity.HIGH || it.severity == Severity.CRITICAL }
        findingsCount.text = buildString {
            append(findings.size).append(" findings")
            if (crit > 0) append(" · ").append(crit).append("⚠")
        }
    }
}

// ---------------- Findings list ----------------

class FindingAdapter(private val items: List<Finding>) :
    RecyclerView.Adapter<FindingAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val badge: TextView = v.findViewById(R.id.severityBadge)
        val tool: TextView = v.findViewById(R.id.findingTool)
        val title: TextView = v.findViewById(R.id.findingTitle)
        val detail: TextView = v.findViewById(R.id.findingDetail)
        val evidence: TextView = v.findViewById(R.id.findingEvidence)
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH =
        VH(android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_finding, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val f = items[position]
        holder.badge.text = f.severity.name
        val (bg, fg) = when (f.severity) {
            Severity.CRITICAL -> "#FFFF1744" to "#FFFFFFFF"
            Severity.HIGH -> "#FFFF6B81" to "#FF000000"
            Severity.MEDIUM -> "#FFFFB300" to "#FF000000"
            Severity.LOW -> "#FF40C4FF" to "#FF000000"
            Severity.INFO -> "#FF8B8B9E" to "#FF000000"
        }
        holder.badge.background.mutate().setTint(android.graphics.Color.parseColor(bg))
        holder.badge.setTextColor(android.graphics.Color.parseColor(fg))
        holder.tool.text = f.tool
        holder.title.text = f.title
        holder.detail.text = f.detail
        holder.evidence.text = f.evidence
    }
}
