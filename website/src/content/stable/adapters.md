# Update and recycle adapter rows

If your app already uses an Android `BaseAdapter`, you can attach it directly to a Parchment list or grid. For a task list, use `IncrementalAdapter` when a tap changes one task. Use `AsyncListAdapter` when a database or server sends a new list. If you already have a `RecyclerView.Adapter`, [keep it with the RecyclerView bridge](/guides/bridge/).

## Bind every row from its current item

If you followed [Build your first list](/guides/start/), change `coast.xml` to use `p:parchment_orientation="vertical"` and `android:layout_height="match_parent"`. Remove the snap attribute for free scrolling. In your activity, replace the original `ArrayAdapter` setup with `val list = findViewById<ListView<Adapter>>(R.id.coast)`, importing `android.widget.Adapter`.

Put these Kotlin snippets together in a task file in your app’s package. The two adapter options share a model and a full bind. Each task needs a unique, persistent ID, such as its database key. A position changes when you insert a task above it.

```kotlin
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.CheckedTextView
import java.util.concurrent.Executor
import mobi.parchment.widget.adapterview.AsyncListAdapter
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.listview.ListView

data class Task(val id: Long, val title: String, val done: Boolean)

private fun bindTask(task: Task, recycled: View?, parent: ViewGroup): View {
    val row = recycled as? CheckedTextView
        ?: LayoutInflater.from(parent.context).inflate(
            android.R.layout.simple_list_item_checked, parent, false
        ) as CheckedTextView
    row.text = task.title
    row.isChecked = task.done
    return row
}
```

The same view can display a completed task and then an open one. Assigning `isChecked` on every bind clears the previous check mark. Apply the same rule to images, listeners, visibility and accessibility labels in your own layout.

## Apply one edit immediately

Call `installTasks(list, tasks)` once when the screen opens. To try one row, use `installTasks(list, listOf(Task(7L, "Check the tide", false)))`. Tapping a task copies its new state into the adapter’s private list and then reports the changed position. The example keeps edits in memory. Persist the change by ID in your app if it must survive recreation.

```kotlin
class EditableTasks(initial: List<Task>) : IncrementalAdapter() {
    private val items = initial.toMutableList()
    private object CheckChanged

    override fun getCount() = items.size
    override fun getItem(position: Int) = items[position]
    override fun hasStableIds() = true
    override fun getItemId(position: Int) = getItem(position).id

    override fun getView(position: Int, recycled: View?, parent: ViewGroup) =
        bindTask(getItem(position), recycled, parent)

    override fun getView(
        position: Int, view: View, parent: ViewGroup, payload: Any?
    ): View {
        if (payload !== CheckChanged || view !is CheckedTextView) {
            return getView(position, view, parent)
        }
        view.isChecked = getItem(position).done
        return view
    }

    fun toggle(position: Int) {
        val task = getItem(position)
        items[position] = task.copy(done = !task.done)
        notifyItemRangeChanged(position, 1, CheckChanged)
    }
}

fun installTasks(list: ListView<Adapter>, tasks: List<Task>) {
    val adapter = EditableTasks(tasks)
    list.setAdapter(adapter)
    list.setOnItemClickListener { _, _, position, _ -> adapter.toggle(position) }
}
```

The payload updates only the check mark on a compatible visible row. A newly visible row can go straight through the full bind. Keep the current value in your data so either path gives the same result.

## Report inserts, removals and moves

Make each edit on the main thread, then report that edit before changing the list again. All positions are zero-based.

| Edit                                         | Call after updating the data         |
| -------------------------------------------- | ------------------------------------ |
| Insert two tasks at the start                | `notifyItemRangeInserted(0, 2)`      |
| Remove the task previously at index 3        | `notifyItemRangeRemoved(3, 1)`       |
| Move two tasks from index 1 to final index 3 | `notifyItemRangeMoved(1, 3, 2)`      |
| Rebind the first task in full                | `notifyItemRangeChanged(0, 1, null)` |

The move turns `[A, B, C, D, E]` into `[A, D, E, B, C]`. If the only information you have is the complete replacement list, the next option can calculate the changes for you.

## Submit snapshots from a repository

Use this adapter in place of `EditableTasks` for a screen driven by immutable snapshots. Pass it a background executor owned by your application. Attach the adapter once, then call `adapter.submitList(tasks)` on the main thread whenever your repository supplies a new snapshot.

```kotlin
class SnapshotTasks(worker: Executor) : AsyncListAdapter<Task>(worker) {
    override fun getStableId(item: Task) = item.id

    override fun areContentsTheSame(previous: Task, next: Task) =
        previous == next

    override fun getView(position: Int, recycled: View?, parent: ViewGroup) =
        bindTask(getItem(position), recycled, parent)
}

fun installSnapshots(list: ListView<Adapter>, worker: Executor): SnapshotTasks {
    val adapter = SnapshotTasks(worker)
    list.setAdapter(adapter)
    return adapter
}
```

Use `val adapter = installSnapshots(list, worker)` when creating the view. Send edits to your repository by task ID and let the next snapshot update the screen. The adapter sends its own notifications.

[AsyncListAdapter](/api/AsyncListAdapter/) copies the list container. Keep its items immutable so the worker can compare old and new values. Comparison runs off the UI thread, and only the newest submission can publish on the main thread. Avoid reading the adapter count immediately after submission to infer that loading has finished.

## Check reuse and restoration

1. Check a task, scroll until its view can be reused, then scroll back. Only the original task should be checked.
2. Insert a task above the visible rows. Stable IDs help Parchment retain the visible anchor and selection. Give the list and any focusable controls stable view IDs for restoration.
3. If rows load images or hold other resources, implement `RowLifecycle` on the row view. Cancel item-specific work in `onRowUnbound()`. A detached row cached for the same item can stay bound. Release view-owned resources in `onRowReleased()` when Parchment finishes using the row.
