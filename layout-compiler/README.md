# Parchment Layout Compiler Plugin

Use `mobi.parchment.layout-compiler` for an XML row your adapter creates
frequently. The plugin generates a Java
[`TypedViewFactory`](../library/src/main/java/mobi/parchment/widget/adapterview/TypedViewFactory.java)
at build time. The factory constructs Android views directly. Your adapter
still binds the data and recycles rows.

## Highlights

- The Java 17 plugin runs in Gradle. The app needs Parchment core for the
  factory interface. The plugin adds no runtime dependency.
- Compiled layouts use direct constructor and setter calls. R8 can trace
  these references without extra ProGuard keep rules. The optional
  `LayoutInflater` fallback uses normal Android XML inflation.
- Gradle tracks the layout, its static includes and qualified overrides as
  build cache inputs. Each Android variant gets its own generated sources.
- Strict mode reports unsupported XML at build time. Fallback keeps the
  same factory API for layouts that require runtime inflation.

## Usage

### From Maven Central

For the **published 3.1.0 release**, add `mavenCentral()` to the existing
`pluginManagement.repositories` in `settings.gradle.kts`. Keep `google()`
for the Android Gradle plugin.

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
```

Start with a row in `res/layout/archive_print_row.xml`. This example works
on API 21 and later.

```xml
<TextView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:focusable="true"
    android:padding="16dp" />
```

Apply the plugin in the Android module's `build.gradle.kts`. Register the
resource name without its extension. The app also needs `mavenCentral()`
in its dependency repositories and `compileSdk` 37 or later for core.

```kotlin
plugins {
    id("com.android.application") // or "com.android.library"
    id("mobi.parchment.layout-compiler") version "3.1.0"
}

dependencies {
    implementation("mobi.parchment:parchment:3.1.0")
}

parchmentLayoutCompiler {
    packageName.set("com.example.generated")
    layout("archive_print_row")
}
```

The plugin generates `com.example.generated.ArchivePrintRowFactory`. Omit
`packageName` to use `<android.namespace>.generated`. To choose a different
class name, use `layout("archive_print_row", "PrintFactory")` instead.
See the [sample module](../sample/build.gradle.kts) for multiple layouts.

### From a Source Checkout (Composite Build)

To try the **3.2.0 source preview**, include the plugin build in the
existing `pluginManagement` block of `settings.gradle.kts`. The path below is
relative to the Parchment root. Adjust it for an external app.

```kotlin
pluginManagement {
    includeBuild("layout-compiler")
}
```

In the Android module, apply the plugin without a version. Keep the same
`parchmentLayoutCompiler` configuration. Use `implementation(project(":library"))`
inside the Parchment build or [stage the matching core](../docs/guides/jetpack.md#try-the-preview-in-another-app)
for a separate app.

```kotlin
plugins {
    id("com.android.application")
    id("mobi.parchment.layout-compiler")
}
```

### Invoking Generated Factories

Use the singleton `INSTANCE` or the public no-argument constructor. In an
adapter, create a row only when there is no recycled view to bind.

```java
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.example.generated.ArchivePrintRowFactory;

final class PrintRows {
    static View bind(View recycled, ViewGroup parent, String title) {
        View row = recycled;
        if (row == null) {
            row = ArchivePrintRowFactory.INSTANCE.createView(parent.getContext(), parent, 0);
        }
        ((TextView) row).setText(title);
        return row;
    }
}
```

Here every row has view type `0`. For multiple types, choose the factory
that matches each type. A staged adapter can delegate `createView` to the
factory. Pass it to `AsyncPoolWarmer` only when every view in the row can be
constructed off the main thread with a null parent. See [generated factories](../docs/architecture/recycling.md#generated-factories).

## Supported Views & Attributes

### Built-in Views (15) & Custom Subclasses

- Containers include `LinearLayout`, `FrameLayout`, `RelativeLayout`,
  `ScrollView` and `HorizontalScrollView`. Scroll containers take at most
  one direct child and use `FrameLayout.LayoutParams`.
- Widgets include `View`, `Space`, `TextView`, `Button`, `CheckBox`,
  `RadioButton`, `EditText`, `ProgressBar`, `ImageView` and `ImageButton`.
- A fully qualified custom class such as `com.example.PrintView` must
  support `new com.example.PrintView(context, null)`. Strict mode rejects
  `style` on custom views.

A built-in widget with a default theme style keeps its `defStyleAttr` when
you supply an explicit style. The factory applies the background before
padding and sets the input type before typeface and line options.

### Theme Attribute Resolution (`?attr/...`)

The factory resolves `?attr/name`, `?name`, `?android:attr/name` and
`?android:name` against the runtime theme. Use them for `style`,
`android:textColor`, `android:background`, `android:foreground`, `android:src`,
`android:button`, compound drawables, `android:textAppearance`, `android:tint`
and dimensions. Color state lists support XML selectors on API 21+.

### Attributes by Category

Both the published plugin and the preview understand the following attributes.
Write the width and height directly on the element. Explicit XML values take
precedence over margins, gravity and weight supplied by a built-in view's style.
The compiler ignores `xmlns:*` and `tools:*`.

| Category | XML attributes and values |
| --- | --- |
| Layout | `android:layout_width`, `android:layout_height` (`match_parent`, `wrap_content`, `@dimen/...`, `?attr/...`, `dp`, `dip`, `sp`, `px`), all 9 `android:layout_margin*` attributes, `android:layout_gravity`, `android:layout_weight`, and `RelativeLayout` anchor and boolean rules |
| Appearance | `style`, `android:id`, `android:background`, `android:foreground`, `android:foregroundGravity` (12 API 21+ flags), all 9 `android:padding*` attributes, `android:visibility`, `android:alpha`, `android:elevation`, `android:minWidth`, `android:minHeight` |
| Interaction | `android:clickable`, `android:enabled`, `android:focusable` (`true` or `false`), `android:duplicateParentState`, `android:tag`, `android:layoutDirection`, `android:textAlignment`, `android:contentDescription`, `android:importantForAccessibility`, `android:labelFor` |
| Containers | `android:orientation`, `android:gravity`, `android:weightSum`, `android:baselineAligned`, `android:clipToPadding`, `android:clipChildren`, and `android:fillViewport` on scroll containers |
| Images | `android:scaleType`, `android:src`, `android:tint`, `android:adjustViewBounds`, `android:maxWidth`, `android:maxHeight` |
| Text | `android:text`, `android:hint`, `android:textAppearance`, `android:textColor`, `android:textSize`, `android:textAllCaps`, `android:includeFontPadding`, `android:textStyle`, `android:fontFamily` (string names), `android:letterSpacing` |
| Text sizing | `android:maxLines`, `android:minLines`, `android:lines`, `android:singleLine`, `android:ellipsize`, `android:lineSpacingExtra`, `android:lineSpacingMultiplier`, `android:ems`, `android:minEms`, `android:maxEms`, `android:maxWidth`, `android:maxHeight` |
| Text drawables | `android:drawableStart`, `android:drawableEnd`, `android:drawableTop`, `android:drawableBottom`, `android:drawableLeft`, `android:drawableRight`, `android:drawablePadding` |
| Text input | `android:inputType` (32 API 21+ flags), `android:imeOptions` (16 API 21+ flags), `android:selectAllOnFocus` |
| Check boxes and radio buttons | `android:button`, `android:checked` |
| Progress bars | `android:indeterminate`, `android:max`, `android:progress` |

Foreground handling works on API 21 for `FrameLayout` and the two scroll
containers. Other views need API 23 for the foreground setter. For text
drawables, choose either start/end or left/right per element. Unspecified
slots keep their theme or style values.

### TV focus and motion in the 3.2.0 source preview

The following XML support requires the plugin built from this checkout.
For example, a TV row can take focus with the D-pad and opt out of touch-mode
focus while keeping the same factory and binding code.

```xml
<TextView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:focusable="true"
    android:focusableInTouchMode="false"
    android:padding="16dp" />
```

| Purpose | Preview additions |
| --- | --- |
| Interaction | `android:focusableInTouchMode`, `android:longClickable`, and `@bool/...` references such as `android:focusable="@bool/tile_focusable"` |
| Focus targets | `android:nextFocusLeft`, `android:nextFocusRight`, `android:nextFocusUp`, `android:nextFocusDown`, `android:nextFocusForward` with view IDs |
| Containers | `android:addStatesFromChildren` and `android:descendantFocusability` (`beforeDescendants`, `afterDescendants`, `blocksDescendants`) |
| Motion | `android:stateListAnimator` (`@animator/...` or `@null`), `android:scaleX` and `android:scaleY` as floats, `android:transformPivotX` and `android:transformPivotY` as dimensions |

Keep the path to focusable tiles open. The
[TV lint check](../lint/README.md#parchmenttvblocksdescendants) explains
which containers must allow descendant focus.

### Strict API 21+ Rejections

Strict mode rejects the following constructs to keep generated code compatible
with API 21.

- `android:breakStrategy` (requires API 23+)
- `android:defaultFocusHighlightEnabled` (requires API 26+)
- `android:focusable="auto"` (requires API 26+)
- `android:imeOptions="flagNoPersonalizedLearning"` (requires API 26+)
- `android:minWidth` / `android:minHeight` on `ProgressBar` (requires API 29+)
- `android:inputType="textEnableTextConversionSuggestions"` (requires API 33+)
- `android:inputType="textEnableTextSuggestionSelected"` (requires API 35+)

## Static `<include>` & `<merge>` Inlining

The compiler expands static `<include layout="@layout/row" />` tags inside a
view group up to depth 16. An include cycle fails even in fallback mode.

- An included `<merge>` contributes its children directly. Its attributes
  are limited to `xmlns:*` and `tools:*`. The include cannot override ID,
  visibility or layout parameters. A factory returns a single view, so the
  top-level layout cannot be a `<merge>`.
- For a single included view, `<include>` accepts `layout`, `tools:*`,
  `android:id`, `android:visibility` and `android:layout_*`. Any layout
  override requires both width and height. The overrides replace the included
  root's layout parameters. The root keeps its constructor style.
- Strict mode rejects `android:theme` on `<include>`, platform layouts
  (`@android:layout/...`) and child elements inside `<include>`.

## Configuration-Qualified Layout Overrides

The plugin tracks qualified layouts such as `res/layout-land/archive_print_row.xml`
for each registered layout and its transitive includes. Adding, changing or
removing a variant invalidates the Gradle task's cached output.

By default, strict mode fails with the affected layout and override paths.
Set `fallbackToLayoutInflater.set(true)` in `parchmentLayoutCompiler` to let
Android select the resource at runtime. The generated factory then calls
`LayoutInflater.from(context).inflate(R.layout.archive_print_row, parent, false)`.
Malformed XML, DOCTYPE declarations, external entities and include cycles still
fail the build.
