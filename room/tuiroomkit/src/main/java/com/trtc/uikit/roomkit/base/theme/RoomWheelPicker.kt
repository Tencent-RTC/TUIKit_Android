package com.trtc.uikit.roomkit.base.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.trtc.uikit.roomkit.R
import com.trtc.uikit.roomkit.base.popup.RoomPopup
import com.trtc.uikit.roomkit.base.util.dp

class RoomWheelPicker(private val context: Context) {

    data class Item(val value: String, val label: String)

    data class Column(
        val items: List<Item>,
        val selectedValue: String,
        val unit: String = "",
        val flex: Float = 1f,
    )

    var onConfirm: ((List<String>) -> Unit)? = null

    private val popup = RoomPopup(context)
    private var columns: List<Column> = emptyList()
    private val selectedIndices = mutableListOf<Int>()
    private var titleText: TextView? = null
    private var cancelButton: TextView? = null
    private var confirmButton: TextView? = null
    private var selectionView: View? = null
    private val wheelAdapters = mutableListOf<WheelAdapter>()

    fun show(title: String, columns: List<Column>) {
        hashCode()
        require(columns.isNotEmpty())
        require(columns.all { it.items.isNotEmpty() })
        this.columns = columns
        selectedIndices.clear()
        selectedIndices.addAll(columns.map { column ->
            column.items.indexOfFirst { it.value == column.selectedValue }.coerceAtLeast(0)
        })
        wheelAdapters.clear()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(createHeader(title))
            addView(createColumns())
        }
        RoomTheme.bind(content, ::applyTheme)
        popup.setContentView(content, RoomPopup.ContentHeight.AUTO)
        popup.show()
    }

    fun dismiss() {
        popup.dismiss()
    }

    private fun createHeader(title: String): View {
        val context = this@RoomWheelPicker.context
        return FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(44))
            cancelButton = actionView(context.getString(R.string.roomkit_common_cancel), false) {
                popup.dismiss()
            }
            addView(cancelButton, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                context.dp(44),
                Gravity.START,
            ))
            titleText = TextView(context).apply {
                text = title
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
            }
            addView(titleText, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                context.dp(44),
                Gravity.CENTER,
            ).apply {
                marginStart = context.dp(72)
                marginEnd = context.dp(72)
            })
            confirmButton = actionView(context.getString(R.string.roomkit_common_confirm), true) {
                val values = columns.mapIndexed { index, column -> column.items[selectedIndices[index]].value }
                popup.dismiss()
                onConfirm?.invoke(values)
            }
            addView(confirmButton, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                context.dp(44),
                Gravity.END,
            ))
        }
    }

    private fun actionView(label: String, isConfirm: Boolean, action: () -> Unit): TextView {
        val context = this@RoomWheelPicker.context
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setPadding(context.dp(16), 0, context.dp(16), 0)
            setTextColor(ContextCompat.getColor(context, if (isConfirm) R.color.roomkit_accent else R.color.roomkit_fg_secondary))
            textSize = 13f
            typeface = Typeface.create(if (isConfirm) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            setOnClickListener { action() }
        }
    }

    private fun createColumns(): View {
        val context = this@RoomWheelPicker.context
        val container = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(256))
            setPadding(0, context.dp(4), 0, context.dp(12))
        }
        val selection = View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = context.dp(8).toFloat()
                setColor(ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas))
            }
        }
        selectionView = selection
        container.addView(selection, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            context.dp(48),
            Gravity.CENTER_VERTICAL,
        ).apply {
            marginStart = context.dp(12)
            marginEnd = context.dp(12)
        })
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        columns.forEachIndexed { columnIndex, column ->
            row.addView(createColumn(columnIndex, column), LinearLayout.LayoutParams(0, context.dp(240), column.flex))
        }
        container.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(240), Gravity.TOP))
        return container
    }

    private fun applyTheme() {
        titleText?.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_primary))
        cancelButton?.setTextColor(ContextCompat.getColor(context, R.color.roomkit_fg_secondary))
        confirmButton?.setTextColor(ContextCompat.getColor(context, R.color.roomkit_accent))
        selectionView?.background = GradientDrawable().apply {
            cornerRadius = context.dp(8).toFloat()
            setColor(ContextCompat.getColor(context, R.color.roomkit_bg_form_canvas))
        }
        wheelAdapters.forEach { adapter -> adapter.notifyDataSetChanged() }
    }

    private fun createColumn(columnIndex: Int, column: Column): RecyclerView {
        val context = this@RoomWheelPicker.context
        val adapter = WheelAdapter(context, column)
        wheelAdapters.add(adapter)
        val layoutManager = LinearLayoutManager(context)
        val initialIndex = selectedIndices[columnIndex]
        var isInitializing = true
        val recyclerView = RecyclerView(context).apply {
            this.layoutManager = layoutManager
            this.adapter = adapter
            isNestedScrollingEnabled = false
            clipToPadding = false
            setPadding(0, context.dp(96), 0, context.dp(96))
            overScrollMode = View.OVER_SCROLL_NEVER
            itemAnimator = null
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
        LinearSnapHelper().attachToRecyclerView(recyclerView)
        adapter.selectedIndex = initialIndex
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (isInitializing) return
                val center = recyclerView.height / 2
                var closestPosition = 0
                var closestDistance = Int.MAX_VALUE
                for (index in 0 until layoutManager.childCount) {
                    val child = layoutManager.getChildAt(index) ?: continue
                    val childCenter = (child.top + child.bottom) / 2
                    val distance = kotlin.math.abs(childCenter - center)
                    if (distance < closestDistance) {
                        closestDistance = distance
                        closestPosition = layoutManager.getPosition(child)
                    }
                }
                val previousIndex = selectedIndices[columnIndex]
                if (closestPosition in column.items.indices && closestPosition != previousIndex) {
                    selectedIndices[columnIndex] = closestPosition
                    adapter.selectedIndex = closestPosition
                    recyclerView.post {
                        adapter.notifyItemChanged(previousIndex)
                        adapter.notifyItemChanged(closestPosition)
                    }
                }
            }
        })
        layoutManager.scrollToPositionWithOffset(initialIndex, 0)
        recyclerView.post { isInitializing = false }
        return recyclerView
    }

    private class WheelAdapter(
        private val context: Context,
        private val column: Column,
    ) : RecyclerView.Adapter<WheelAdapter.WheelHolder>() {

        var selectedIndex: Int = 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WheelHolder {
            val textView = TextView(context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(48))
                gravity = Gravity.CENTER
                textSize = 15f
                maxLines = 1
            }
            return WheelHolder(textView)
        }

        override fun onBindViewHolder(holder: WheelHolder, position: Int) {
            val item = column.items[position]
            val isSelected = position == selectedIndex
            holder.textView.text = if (isSelected && column.unit.isNotEmpty()) {
                "${item.label} ${column.unit}"
            } else {
                item.label
            }
            holder.textView.setTextColor(ContextCompat.getColor(
                context,
                if (isSelected) R.color.roomkit_fg_primary else R.color.roomkit_wheel_item,
            ))
            holder.textView.typeface = Typeface.create(
                if (isSelected) "sans-serif-medium" else "sans-serif",
                Typeface.NORMAL,
            )
        }

        override fun getItemCount(): Int = column.items.size

        class WheelHolder(val textView: TextView) : RecyclerView.ViewHolder(textView)
    }
}
