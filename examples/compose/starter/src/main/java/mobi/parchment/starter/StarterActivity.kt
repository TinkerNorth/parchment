// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.starter

import android.content.res.Resources
import android.graphics.Rect
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.widget.adapterview.ShelfStateStore

private const val PRINT_SHELF_ID = 1L
private const val PRINT_COUNT = 40

class StarterActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.starter_screen)
        ViewCompat.setAccessibilityHeading(findViewById(R.id.print_title), true)
        findViewById<ComposeView>(R.id.print_shelf).setContent { PrintShelf() }
    }

    @Composable
    private fun PrintShelf() {
        val state = rememberShelfStateStore()
        val mode = rememberSaveable { mutableStateOf(ShelfMode.VISIBLE) }
        val added = rememberSaveable { mutableStateOf(false) }
        val prints = if (mode.value == ShelfMode.REMOVED) null else remember { PrintAdapter(resources, added.value) }
        val controls = remember { ShelfControls(this, state, mode, added) }
        DisposableEffect(prints, mode.value, added.value) {
            controls.bind(prints)
            onDispose(controls::clear)
        }
        if (mode.value == ShelfMode.VISIBLE && prints != null) {
            ParchmentShelf(shelfId = PRINT_SHELF_ID, adapter = prints, state = state)
        }
    }
}

private enum class ShelfMode { VISIBLE, HIDDEN, REMOVED }

private class ShelfControls(
    screen: StarterActivity,
    private val state: ShelfStateStore,
    private val mode: MutableState<ShelfMode>,
    private val added: MutableState<Boolean>,
) : View.OnClickListener {
    private val panel = screen.findViewById<ScrollView>(R.id.print_panel)
    private val shelf = screen.findViewById<ComposeView>(R.id.print_shelf)
    private val hint = screen.findViewById<TextView>(R.id.print_hint)
    private val count = screen.findViewById<TextView>(R.id.print_count)
    private val edit = screen.findViewById<Button>(R.id.print_edit)
    private val toggle = screen.findViewById<Button>(R.id.print_toggle)

    fun bind(prints: PrintAdapter?) {
        shelf.isVisible = mode.value == ShelfMode.VISIBLE
        edit.isVisible = prints != null
        edit.isEnabled = mode.value == ShelfMode.HIDDEN || !added.value
        when (mode.value) {
            ShelfMode.VISIBLE -> showPrints(requireNotNull(prints))
            ShelfMode.HIDDEN -> {
                hint.setText(R.string.show_hint)
                count.setText(R.string.shelf_hidden)
                edit.setText(R.string.remove_shelf)
                edit.setOnClickListener(this)
                toggle.setText(R.string.show_shelf)
            }
            ShelfMode.REMOVED -> {
                hint.text = hint.resources.getQuantityString(R.plurals.new_hint, PRINT_COUNT, PRINT_COUNT)
                count.setText(R.string.shelf_removed)
                toggle.setText(R.string.new_shelf)
            }
        }
        toggle.setOnClickListener(this)
        panel.isSmoothScrollingEnabled = false
        panel.doOnPreDraw(::updateFocus)
    }

    private fun showPrints(prints: PrintAdapter) {
        if (added.value) {
            val first = hint.resources.getString(R.string.print_label, 0)
            hint.text = hint.resources.getString(R.string.added_hint, first)
        } else {
            hint.setText(R.string.print_hint)
        }
        count.text = count.resources.getQuantityString(R.plurals.print_count, prints.count, prints.count)
        edit.setText(R.string.add_print)
        edit.setOnClickListener(AddPrint(prints, added))
        toggle.setText(R.string.hide_shelf)
    }

    private fun updateFocus(instructions: View) {
        panel.isSmoothScrollingEnabled = true
        instructions.isFocusable = instructions.canScrollVertically(1) || instructions.canScrollVertically(-1)
        val button = instructions.findFocus() as? Button ?: return
        val bounds = Rect()
        button.getDrawingRect(bounds)
        button.requestRectangleOnScreen(bounds, true)
    }

    override fun onClick(button: View) {
        clear()
        if (button === toggle) toggleShelf() else removeShelf()
    }

    private fun toggleShelf() {
        mode.value = if (mode.value == ShelfMode.VISIBLE) ShelfMode.HIDDEN else ShelfMode.VISIBLE
    }

    private fun removeShelf() {
        state.forget(PRINT_SHELF_ID)
        added.value = false
        mode.value = ShelfMode.REMOVED
    }

    fun clear() {
        clear(edit)
        clear(toggle)
    }

    private fun clear(button: Button) {
        button.setOnClickListener(null)
        button.cancelPendingInputEvents()
        button.isPressed = false
    }
}

private class AddPrint(
    private val prints: PrintAdapter,
    private val added: MutableState<Boolean>,
) : View.OnClickListener {
    override fun onClick(button: View) {
        button.isEnabled = false
        added.value = true
        prints.prepend()
    }
}

private data class Print(
    val id: Long,
    val label: String,
    val color: Int,
    val illustration: Int,
)

private class PrintAdapter(
    resources: Resources,
    added: Boolean,
) : BaseAdapter() {
    private val inks =
        listOf(
            R.color.teal,
            R.color.rust,
            R.color.indigo,
            R.color.ochre,
            R.color.blue,
            R.color.plum,
            R.color.moss,
        )
    private val plates = listOf(R.drawable.daybreak, R.drawable.archways, R.drawable.night_garden)
    private val prints =
        (0..PRINT_COUNT).map { number ->
            val plate = if (number == 0) PRINT_COUNT else number - 1
            Print(
                id = number.toLong(),
                label = resources.getString(R.string.print_label, number),
                color = inks[plate % inks.size],
                illustration = plates[plate % plates.size],
            )
        }

    private var start = if (added) 0 else 1

    fun prepend() {
        start = 0
        notifyDataSetChanged()
    }

    override fun getCount() = prints.size - start

    override fun getItem(position: Int) = prints[start + position]

    override fun getItemId(position: Int) = getItem(position).id

    override fun hasStableIds() = true

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val card =
            convertView as? TextView
                ?: LayoutInflater.from(parent.context).inflate(R.layout.print_card, parent, false) as TextView
        val print = getItem(position)
        card.text = print.label
        card.setCompoundDrawablesRelativeWithIntrinsicBounds(0, print.illustration, 0, 0)
        card.backgroundTintList = card.context.getColorStateList(print.color)
        return card
    }
}
