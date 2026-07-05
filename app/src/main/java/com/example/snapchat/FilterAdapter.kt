package com.example.snapchat

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class FilterAdapter(
    private val filters: List<FilterItem>,
    private val onFilterClick: (FilterType) -> Unit
) : RecyclerView.Adapter<FilterAdapter.FilterViewHolder>() {

    private var selectedPosition = 0

    inner class FilterViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val filterCircle: View = itemView.findViewById(R.id.filterCircle)
        val filterName: TextView = itemView.findViewById(R.id.filterName)

        fun bind(filterItem: FilterItem, position: Int) {
            filterName.text = filterItem.name

            if (position == selectedPosition) {
                filterCircle.setBackgroundResource(R.drawable.filter_circle_selected)
                filterName.setTextColor(Color.WHITE)
            } else {
                filterCircle.setBackgroundResource(R.drawable.filter_circle)
                filterName.setTextColor(Color.LTGRAY)
            }

            itemView.setOnClickListener {
                val oldPosition = selectedPosition
                selectedPosition = position
                notifyItemChanged(oldPosition)
                notifyItemChanged(selectedPosition)
                onFilterClick(filterItem.filterType)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FilterViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_filter, parent, false)
        return FilterViewHolder(view)
    }

    override fun onBindViewHolder(holder: FilterViewHolder, position: Int) {
        holder.bind(filters[position], position)
    }

    override fun getItemCount() = filters.size
}