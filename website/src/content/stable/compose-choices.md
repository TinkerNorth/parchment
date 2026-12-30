## Choose between Views and Compose

- **Kotlin with Views.** Call Parchment’s Java API directly from Kotlin. [Install the core](/guides/start/#add-the-dependency) to [build a grid](/guides/grid/#kotlin). To keep an existing RecyclerView adapter, [use the optional bridge](/guides/bridge/).
- **Compose interop.** Keep your `android.widget.Adapter` and let `AndroidView` host the scrolling list. The `ParchmentShelf` wrapper below is example code. Parchment {{stable}} has no published Compose artifact.

## Embed a shelf with AndroidView
