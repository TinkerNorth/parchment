# Parchment Layout Compiler Plugin

Optional pure-Java 17 Gradle plugin (`mobi.parchment.layout-compiler`) that compiles Android XML item layouts at build time into deterministic, API 21+ safe `mobi.parchment.widget.adapterview.TypedViewFactory` Java classes — eliminating runtime `LayoutInflater` XML parsing and reflection while keeping 100% normal Android `View` instances.

## Highlights

- **Zero runtime dependencies**: pure Java 17 plugin (`empty=runtimeClasspath`), zero Kotlin stdlib dependency, and zero runtime overhead in consumer apps beyond standard Android views.
- **Gradle 9 Configuration Cache & Build Cache clean**: `@CacheableTask` with relative input sensitivity, zero execution-time `Project` or `Variant` captures, and deterministic bit-for-bit reproducible outputs.
- **Strict by default**: fails the build with exact `file:line` diagnostics on unsupported tags, unsupported attributes, API 23+/26+/29+/33+/35+ constructs that would silently diverge on API 21, `<include>` cycles, or configuration-qualified `res/layout-<qualifiers>/<name>.xml` overrides (direct or transitive) unless `fallbackToLayoutInflater` is explicitly opted in.
- **XXE-hardened XML parsing**: disallows DOCTYPE declarations and external entities/DTDs/schemas across both root layouts and statically included layouts; malformed XML and XXE payloads always fail even when fallback mode is enabled.
- **API 21+ safe codegen**: zero deprecation warnings, zero `NewApi` warnings, zero `@Suppress*` annotations, exact AOSP `defStyleAttr` preservation for styled widgets, API 21–22 `ColorStateList` XML `<selector>` inflation, API 23 `Build.VERSION.SDK_INT` guard on non-`FrameLayout` `View.setForeground`, exact AOSP setter ordering (`inputType` before typeface/line setters, `ProgressBar` `setIndeterminate(false)` -> `setMax` -> `setProgress` -> `setIndeterminate(true)`, `foreground` before `foregroundGravity`, `setMaxEms` -> `setEms` -> `setMinEms`), and `background` always applied before `padding`.

## Usage

### From Maven Central

Ensure `mavenCentral()` is enabled in `pluginManagement.repositories` in `settings.gradle.kts` (the plugin publishes both `mobi.parchment:parchment-layout-compiler` and the Gradle plugin marker `mobi.parchment.layout-compiler:mobi.parchment.layout-compiler.gradle.plugin`):

```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
```

Apply and configure the plugin in an Android application or library module (`build.gradle.kts`):

```kotlin
plugins {
    id("com.android.application") // or "com.android.library"
    id("mobi.parchment.layout-compiler") version "3.1.0"
}

parchmentLayoutCompiler {
    // Optional; defaults to "<android.namespace>.generated"
    packageName.set("com.example.generated")

    // Generates RecyclingCardFactory implementing TypedViewFactory
    layout("recycling_card")

    // Or choose an explicit factory class name
    layout("archive_print_row", "ArchivePrintRowFactory")
    layout("print_selection_tile", "PrintSelectionTileFactory")

    // Optional; defaults to false (strict mode)
    fallbackToLayoutInflater.set(false)
}
```

### From a Source Checkout (Composite Build)

Include the plugin build in `settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("layout-compiler")
}
```

Then apply the plugin without a version in your module's `build.gradle.kts`:

```kotlin
plugins {
    id("com.android.application") // or "com.android.library"
    id("mobi.parchment.layout-compiler")
}
```

### Invoking Generated Factories

Each generated factory exposes a reusable singleton `INSTANCE` and a public no-arg constructor, ready to pass directly to `AsyncPoolWarmer`, `StagedAdapter.createView(...)`, or a `BaseAdapter`:

```java
final View row = ArchivePrintRowFactory.INSTANCE.createView(context, parent, viewType);
```

## Supported Views & Attributes

### Built-in Views (15) & Custom Subclasses

- **Containers**: `LinearLayout`, `FrameLayout`, `RelativeLayout`, `ScrollView` (compile-time max 1 child, `FrameLayout.LayoutParams`, preserves `android.R.attr.scrollViewStyle`), `HorizontalScrollView` (compile-time max 1 child, `FrameLayout.LayoutParams`, preserves `android.R.attr.horizontalScrollViewStyle`).
- **Widgets**: `View`, `Space`, `TextView` (`textViewStyle`), `Button` (`buttonStyle`), `CheckBox` (`checkboxStyle`), `RadioButton` (`radioButtonStyle`), `EditText` (`editTextStyle`), `ProgressBar` (`progressBarStyle`), `ImageView`, `ImageButton` (`imageButtonStyle`).
- **Custom view subclasses**: any fully qualified class name (`pkg.CustomView`, instantiated via `new pkg.CustomView(context, null)`).

When `style="@style/..."` or `style="?attr/..."` is set on a built-in widget with a default theme style attribute, the generated factory wraps the `Context` with the resolved `defStyleAttr` before invoking the 4-argument constructor so theme defaults remain preserved beneath the explicit style, matching AOSP `LayoutInflater`.

### Theme Attribute Resolution (`?attr/...`)

`?attr/<name>`, `?<name>`, `?android:attr/<name>`, and `?android:<name>` are resolved at runtime via API 1 `TypedValue` + `Resources.Theme.resolveAttribute(...)` on:

- `style` (for example `<Button style="?android:attr/borderlessButtonStyle" />` and `<ProgressBar style="?android:attr/progressBarStyleHorizontal" />`)
- `android:textColor` (color ints and `<selector>` XML color state lists, such as `?android:attr/textColorPrimary`)
- `android:background` (color ints, drawable resources such as `?android:attr/selectableItemBackground`, and `@null`)
- `android:foreground`, `android:src`, `android:button`, `android:drawable*`
- `android:textAppearance`
- `android:tint`
- All dimension attributes (`layout_width`, `layout_height`, `padding*`, `layout_margin*`, `minWidth`, `minHeight`, `maxWidth`, `maxHeight`, `drawablePadding`, `elevation`, `textSize`, `lineSpacingExtra`).

### Attributes by Category

- **Layout parameters**: `android:layout_width`, `android:layout_height` (`match_parent`, `wrap_content`, `@dimen/...`, `?attr/...`, `dp`/`dip`/`sp`/`px`), all 9 `android:layout_margin*` attributes, `android:layout_gravity`, `android:layout_weight`, and `RelativeLayout` anchor/boolean rules. `android:layout_width` and `android:layout_height` must be declared directly on the XML element; when a built-in view uses `style`, `layout_margin*`, `layout_gravity`, and `layout_weight` defined inside the style are applied before explicit XML overrides so XML attributes always take precedence.
- **View attributes**: `style`, `android:id`, `android:background`, `android:foreground`, `android:foregroundGravity` (12 API 21+ flags: `top`, `bottom`, `left`, `right`, `center_vertical`, `fill_vertical`, `center_horizontal`, `fill_horizontal`, `center`, `fill`, `clip_vertical`, `clip_horizontal`; direct API 1 on `FrameLayout`/`ScrollView`/`HorizontalScrollView`, API 23 guarded on other views), all 9 `android:padding*` attributes, `android:visibility`, `android:contentDescription`, `android:importantForAccessibility`, `android:alpha`, `android:elevation`, `android:scaleX`, `android:scaleY`, `android:transformPivotX`, `android:transformPivotY`, `android:stateListAnimator` (`@null` or `@animator/...`), `android:minWidth`, `android:minHeight` (applies both `View` and `TextView` minimum dimensions on the `TextView` family), `android:clickable`, `android:longClickable`, `android:enabled`, `android:focusable` (`true`/`false`/`@bool/...`), `android:focusableInTouchMode`, `android:nextFocusLeft`, `android:nextFocusRight`, `android:nextFocusUp`, `android:nextFocusDown`, `android:nextFocusForward`, `android:duplicateParentState`, `android:tag` (`@null`, `@string/...`, or literal), `android:layoutDirection` (`ltr`, `rtl`, `inherit`, `locale`), `android:textAlignment` (`inherit`, `gravity`, `textStart`, `textEnd`, `center`, `viewStart`, `viewEnd`), `android:labelFor`.
- **Container attributes**: `android:orientation`, `android:gravity`, `android:weightSum`, `android:baselineAligned`, `android:clipToPadding`, `android:clipChildren`, `android:descendantFocusability` (`beforeDescendants`, `afterDescendants`, `blocksDescendants`), `android:addStatesFromChildren`.
- **ImageView & ImageButton attributes**: `android:scaleType`, `android:src`, `android:tint` (`#hex`, `@color/...`, `?attr/...` supporting `<selector>` XML on API 21+), `android:adjustViewBounds`, `android:maxWidth`, `android:maxHeight`.
- **TextView family (`TextView`, `Button`, `CheckBox`, `RadioButton`, `EditText`) attributes**: `android:text`, `android:hint`, `android:textAppearance` (API 23+ `setTextAppearance(resId)` with API 21–22 `TypedArray` fallback), `android:textColor` (API 23+ `getColorStateList` with API 21–22 color-int and XML `<selector>` fallback), `android:textSize`, `android:maxLines`, `android:minLines`, `android:lines`, `android:singleLine`, `android:ellipsize`, `android:textAllCaps`, `android:includeFontPadding`, `android:textStyle`, `android:fontFamily` (string families), `android:lineSpacingExtra`, `android:lineSpacingMultiplier`, `android:letterSpacing`, `android:ems`, `android:minEms`, `android:maxEms`, `android:maxWidth`, `android:maxHeight`, `android:drawableStart`/`drawableEnd`/`drawableTop`/`drawableBottom`/`drawableLeft`/`drawableRight` (preserving style and theme default drawables on omitted slots; mixing relative and physical horizontal drawables on the same element is rejected), `android:drawablePadding` (including negative values).
- **TextView & EditText attributes**: `android:inputType` (32 API 21+ flags, emitted before typeface and line/singleLine setters), `android:imeOptions` (16 API 21+ flags), `android:selectAllOnFocus`.
- **CompoundButton (`CheckBox`, `RadioButton`) attributes**: `android:button`, `android:checked`.
- **ProgressBar attributes**: `android:indeterminate`, `android:max`, `android:progress`.
- **ScrollView & HorizontalScrollView attributes**: `android:fillViewport`.
- **Ignored**: `xmlns:*` and `tools:*`.

### Strict API 21+ Rejections

To prevent silent visual or layout divergence between API 21–28 and newer Android versions, strict mode explicitly rejects:

- `android:breakStrategy` (requires API 23+)
- `android:defaultFocusHighlightEnabled` (requires API 26+)
- `android:focusable="auto"` (requires API 26+)
- `android:imeOptions="flagNoPersonalizedLearning"` (requires API 26+)
- `android:minWidth` / `android:minHeight` on `ProgressBar` (requires API 29+)
- `android:inputType="textEnableTextConversionSuggestions"` (requires API 33+)
- `android:inputType="textEnableTextSuggestionSelected"` (requires API 35+)

## Static `<include>` & `<merge>` Inlining

Static `<include layout="@layout/<name>" />` tags inside any `ViewGroup` are recursively inlined at compile time (up to depth 16 with cycle detection reporting the exact cycle chain even in fallback mode):

- **Included `<merge>` roots**: all children (including nested `<include>` tags) are inlined directly into the enclosing `ViewGroup`. `<merge>` may carry only `xmlns:*` and `tools:*`, and `<include>` targeting `<merge>` cannot specify `android:id`, `android:visibility`, or `android:layout_*`. Top-level `<merge>` roots remain unsupported because `TypedViewFactory.createView` returns a single `View` and supports `parent == null`.
- **Included single-view roots**: `<include>` supports `layout`, `tools:*`, `android:id`, `android:visibility`, and `android:layout_*`. When any `android:layout_*` attribute is placed on `<include>`, both `android:layout_width` and `android:layout_height` are required; they replace all `android:layout_*` attributes of the included root and suppress the included root's `style` from `applyStyleLayoutParams` while keeping its constructor style, matching AOSP `LayoutInflater.parseInclude`.
- **`android:theme` on `<include>`**, `@android:layout/...`, and child elements inside `<include>` are rejected in strict mode.

## Configuration-Qualified Layout Overrides

The plugin scans every static resource layer for sibling `res/layout-<qualifiers>/<name>.xml` files (such as `res/layout-land/<name>.xml` or `res/layout-sw600dp/<name>.xml`) matching configured layouts AND any transitively `<include>`d layouts, tracking them as relative task inputs so adding, removing, or modifying a qualified override always invalidates Gradle up-to-date checks and the build cache:

- **Strict mode (`fallbackToLayoutInflater = false`, default)**: fails compilation cleanly with a diagnostic naming the top-level layout, any transitively included layout, and every detected qualified override path.
- **Fallback mode (`fallbackToLayoutInflater = true`)**: validates all base and qualified XML files (malformed XML, XXE payloads, and `<include>` cycles still fail) and emits a `LayoutInflater.from(context).inflate(R.layout.<name>, parent, false)` factory so Android selects the right qualified resource at runtime.
