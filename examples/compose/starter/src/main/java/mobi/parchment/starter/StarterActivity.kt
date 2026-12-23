// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.starter

import android.content.res.Resources
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.doOnLayout
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.rememberShelfStateStore

private const val PRINT_SHELF_ID = 1L
private const val PRINT_COUNT = 40

class StarterActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.starter_screen)
        findViewById<View>(R.id.print_panel).doOnLayout { panel ->
            panel.isFocusable = panel.canScrollVertically(1) || panel.canScrollVertically(-1)
        }
        ViewCompat.setAccessibilityHeading(findViewById(R.id.print_title), true)
        findViewById<ComposeView>(R.id.print_shelf).setContent {
            val prints = remember { PrintAdapter(resources) }
            val state = rememberShelfStateStore()
            ParchmentShelf(shelfId = PRINT_SHELF_ID, adapter = prints, state = state)
        }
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
        (1..PRINT_COUNT).map { number ->
            Print(
                id = number.toLong(),
                label = resources.getString(R.string.print_label, number),
                color = inks[(number - 1) % inks.size],
                illustration = plates[(number - 1) % plates.size],
            )
        }

    override fun getCount() = prints.size

    override fun getItem(position: Int) = prints[position]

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
