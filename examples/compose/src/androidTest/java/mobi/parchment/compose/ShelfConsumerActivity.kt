// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.AbstractComposeView
import androidx.core.view.allViews
import androidx.core.view.children
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.listview.ListView
import java.util.Locale
import java.util.concurrent.CountDownLatch

class ShelfConsumerActivity : ComponentActivity() {
    private val shelfId = mutableLongStateOf(1L)
    private val visible = mutableStateOf(true)
    private val active = mutableStateOf(true)
    val hidden = CountDownLatch(1)
    private val first = Cards(1000L)
    private val second = Cards(2000L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = ShelfScreen(this)
        host.id = android.R.id.widget_frame
        setContentView(host)
    }

    fun selectFirstShelf() {
        shelfId.longValue = 1L
    }

    fun selectSecondShelf() {
        shelfId.longValue = 2L
    }

    fun deactivateShelf() {
        active.value = false
    }

    fun activateShelf() {
        active.value = true
    }

    fun hideShelf() {
        visible.value = false
    }

    fun showShelf() {
        visible.value = true
    }

    @Suppress("UNCHECKED_CAST")
    fun shelf(): ListView<Adapter> =
        requireNotNull(findViewById<View>(android.R.id.content).allViews.filterIsInstance<ListView<*>>().firstOrNull())
            as ListView<Adapter>

    private inner class ShelfScreen(
        context: Context,
    ) : AbstractComposeView(context) {
        @Composable
        override fun Content() {
            val state = rememberShelfStateStore()
            val key = shelfId.longValue
            if (visible.value) {
                ReusableContentHost(active.value) {
                    ParchmentShelf(key, if (key == 1L) first else second, state)
                }
            } else {
                SideEffect(hidden::countDown)
            }
        }
    }

    internal class Cards(
        private val start: Long,
        private val focusable: Boolean = false,
    ) : BaseAdapter() {
        override fun getCount() = 40

        override fun hasStableIds() = true

        override fun getItemId(position: Int) = start + position

        override fun getItem(position: Int) = getItemId(position)

        override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val card = convertView as? TextView ?: TextView(parent.context)
            card.layoutParams = ViewGroup.LayoutParams(160, ViewGroup.LayoutParams.MATCH_PARENT)
            if (focusable) {
                card.id = android.R.id.text1
                card.isFocusableInTouchMode = true
            }
            card.text = String.format(Locale.getDefault(), "%d", getItemId(position))
            return card
        }
    }
}

internal inline fun <reified T : View> View.findFirstHostView(): T? = allViews.filterIsInstance<T>().firstOrNull()

internal inline fun <reified T : View> ComponentActivity.findFirstHostView(): T? =
    findViewById<View>(android.R.id.content)?.findFirstHostView()

internal fun ParallaxView.backgroundPlane(): ListView<*> = children.filterIsInstance<ListView<*>>().elementAt(0)

internal fun ParallaxView.foregroundPlane(): ListView<*> = children.filterIsInstance<ListView<*>>().elementAt(1)
