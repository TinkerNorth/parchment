# Parchment Layout Compiler Plugin

Optional pure-Java 17 Gradle plugin (`mobi.parchment.layout-compiler`) that compiles Android XML item layouts at build time into deterministic, API 21+ safe `mobi.parchment.widget.adapterview.TypedViewFactory` Java classes — eliminating runtime `LayoutInflater` XML parsing and reflection while keeping 100% normal Android `View` instances.

## Highlights

- **Zero runtime dependencies**: pure Java 17 plugin (`empty=runtimeClasspath`), zero Kotlin stdlib dependency, and zero runtime overhead in consumer apps beyond standard Android views.
- **Gradle 9 Configuration Cache & Build Cache clean**: `@CacheableTask` with relative input sensitivity, zero execution-time `Project` or `Variant` captures, and deterministic sorted output.
- **Strict by default**: fails the build with exact `file:line` diagnostics on unsupported tags, unsupported attributes, or configuration-qualified `res/layout-<qualifiers>/<name>.xml` overrides unless `fallbackToLayoutInflater` is explicitly opted in.
- **XXE-hardened XML parsing**: disallows DOCTYPE declarations and external entities/DTDs/schemas; malformed XML and XXE payloads always fail even when fallback mode is enabled.
- **API 21+ safe codegen**: zero deprecation warnings, zero `NewApi` warnings, zero `@Suppress*` annotations, theme `textViewStyle` preservation for styled `TextView`s, API 21–22 `ColorStateList` XML selector inflation, API 21–23 margin safety for custom `ViewGroup` subclasses, exact AOSP padding/margin precedence, and `background` always applied before `padding`.

## Usage

Include the plugin build in `settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("layout-compiler")
}
```

Apply and configure the plugin in an Android application or library module (`build.gradle.kts`):

```kotlin
plugins {
    id("com.android.application") // or "com.android.library"
    id("mobi.parchment.layout-compiler")
}

parchmentLayoutCompiler {
    // Optional; defaults to "<android.namespace>.generated"
    packageName.set("com.example.generated")

    // Generates RecyclingCardFactory implementing TypedViewFactory
    layout("recycling_card")

    // Or choose an explicit factory class name
    layout("item_row", "CustomRowFactory")

    // Optional; defaults to false (strict mode)
    fallbackToLayoutInflater.set(false)
}
```

Each generated factory exposes a reusable singleton `INSTANCE` and a public no-arg constructor, ready to pass directly to `AsyncPoolWarmer` or call from `StagedAdapter.createView(...)`:

```java
final View row = RecyclingCardFactory.INSTANCE.createView(context, parent, viewType);
```

## Supported Views & Attributes

- **Views**: `View`, `LinearLayout`, `FrameLayout`, `RelativeLayout`, `TextView`, `ImageView`, `Space`, and custom view subclasses (`pkg.CustomView` using `new pkg.CustomView(context, null)`).
- **Layout parameters**: `android:layout_width`, `android:layout_height` (`match_parent`, `wrap_content`, `@dimen/...`, `dp`/`dip`/`sp`/`px`), all 9 `android:layout_margin*` attributes, `android:layout_gravity`, `android:layout_weight`, and `RelativeLayout` anchor/boolean rules. `android:layout_width` and `android:layout_height` must be declared directly on the XML element; when a built-in view uses `style="@style/..."`, `layout_margin*`, `layout_gravity`, and `layout_weight` defined inside the style are applied before explicit XML overrides so XML attributes always take precedence.
- **View attributes**: `style` (built-in views; `<TextView style="...">` preserves `android.R.attr.textViewStyle` defaults from the host theme), `android:id`, `android:background`, all 9 `android:padding*` attributes, `android:visibility`, `android:contentDescription`, `android:importantForAccessibility`, `android:alpha`, `android:elevation`, `android:minWidth`, `android:minHeight`, `android:clickable`, `android:enabled`, `android:focusable` (`true`/`false`).
- **Container attributes**: `android:orientation`, `android:gravity`, `android:weightSum`, `android:baselineAligned`.
- **ImageView attributes**: `android:scaleType`, `android:src`, `android:adjustViewBounds`, `android:maxWidth`, `android:maxHeight`.
- **TextView attributes**: `android:text`, `android:hint`, `android:textAppearance` (API 23+ `setTextAppearance(resId)` with API 21–22 `TypedArray` fallback), `android:textColor` (API 23+ `getColorStateList` with API 21–22 color-int and XML `<selector>` fallback), `android:textSize`, `android:maxLines`, `android:minLines`, `android:lines`, `android:singleLine`, `android:ellipsize`, `android:textAllCaps`, `android:includeFontPadding`, `android:textStyle`, `android:fontFamily` (string families), `android:lineSpacingExtra`, `android:lineSpacingMultiplier`, `android:maxWidth`, `android:maxHeight`.
- **Ignored**: `xmlns:*` and `tools:*`.

## Configuration-Qualified Layout Overrides

The plugin scans every static resource layer for sibling `res/layout-<qualifiers>/<name>.xml` files (such as `res/layout-land/<name>.xml` or `res/layout-sw600dp/<name>.xml`) matching configured layouts and tracks them as relative task inputs so adding, removing, or modifying a qualified override always invalidates Gradle up-to-date checks and the build cache:

- **Strict mode (`fallbackToLayoutInflater = false`, default)**: fails compilation cleanly with a diagnostic naming the layout and every detected qualified override path.
- **Fallback mode (`fallbackToLayoutInflater = true`)**: validates the base and qualified XML files (malformed XML and XXE still fail) and emits a `LayoutInflater.from(context).inflate(R.layout.<name>, parent, false)` factory so Android selects the right qualified resource at runtime.
