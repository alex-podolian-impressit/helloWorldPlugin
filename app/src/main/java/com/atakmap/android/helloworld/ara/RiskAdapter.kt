package com.atakmap.android.helloworld.ara

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.atakmap.android.helloworld.ara.RiskAdapter.VH
import com.atakmap.android.helloworld.plugin.R

internal class RiskAdapter(private val data: MutableList<Risk>, private val onClick: OnRiskClick) :
    RecyclerView.Adapter<VH?>() {
    interface OnRiskClick {
        fun onRiskClick(risk: Risk)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v =
            LayoutInflater.from(parent.context).inflate(R.layout.item_risk_card, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val risk = data[position]
        h.title.text = risk.title
        h.age.text = risk.age

        val sev = when (risk.severity) {
            Risk.Severity.HIGH -> "High"
            Risk.Severity.MED -> "Med"
            else -> "Low"
        }
        h.severity.text = sev

        var bg = 0x22FF0000 // High = red-ish translucent
        if (risk.severity == Risk.Severity.MED) bg = 0x22FFC107
        if (risk.severity == Risk.Severity.LOW) bg = 0x2232CD32
        h.severity.setBackgroundColor(bg)

        h.itemView.setOnClickListener { v: View? -> onClick.onRiskClick(risk) }
    }

    override fun getItemCount(): Int {
        return data.size
    }

    internal class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.title)
        val age: TextView = v.findViewById(R.id.age)
        val severity: TextView = v.findViewById(R.id.severity)
    }
}
