// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.layoutcompiler;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Loads minimal Android API 21+ stub Java sources stored as classpath resources under {@code
 * /android-stubs/} so generated {@code TypedViewFactory} sources can be compiled with {@code javac
 * --release 17 -Xlint:all -Werror} and executed in pure-JVM tests.
 */
final class AndroidStubFixture {
    static final String RESOURCE_PREFIX = "/android-stubs/";

    static final List<String> STUB_PATHS =
            List.of(
                    "android/R.java",
                    "android/animation/AnimatorInflater.java",
                    "android/animation/StateListAnimator.java",
                    "android/content/Context.java",
                    "android/content/res/ColorStateList.java",
                    "android/content/res/Configuration.java",
                    "android/content/res/Resources.java",
                    "android/content/res/TypedArray.java",
                    "android/content/res/XmlResourceParser.java",
                    "android/graphics/Color.java",
                    "android/graphics/PorterDuff.java",
                    "android/graphics/Typeface.java",
                    "android/graphics/drawable/ColorDrawable.java",
                    "android/graphics/drawable/Drawable.java",
                    "android/os/Build.java",
                    "android/text/InputType.java",
                    "android/text/TextUtils.java",
                    "android/util/AttributeSet.java",
                    "android/util/DisplayMetrics.java",
                    "android/util/StateSet.java",
                    "android/util/TypedValue.java",
                    "android/util/Xml.java",
                    "android/view/Gravity.java",
                    "android/view/LayoutInflater.java",
                    "android/view/View.java",
                    "android/view/ViewGroup.java",
                    "android/view/inputmethod/EditorInfo.java",
                    "android/widget/Button.java",
                    "android/widget/CheckBox.java",
                    "android/widget/CompoundButton.java",
                    "android/widget/EditText.java",
                    "android/widget/FrameLayout.java",
                    "android/widget/HorizontalScrollView.java",
                    "android/widget/ImageButton.java",
                    "android/widget/ImageView.java",
                    "android/widget/LinearLayout.java",
                    "android/widget/ProgressBar.java",
                    "android/widget/RadioButton.java",
                    "android/widget/RelativeLayout.java",
                    "android/widget/ScrollView.java",
                    "android/widget/Space.java",
                    "android/widget/TextView.java",
                    "mobi/parchment/CustomEditText.java",
                    "mobi/parchment/CustomTextView.java",
                    "mobi/parchment/sample/R.java",
                    "mobi/parchment/ui/widget/CoastImage.java",
                    "mobi/parchment/ui/widget/TideCard.java",
                    "mobi/parchment/widget/adapterview/TypedViewFactory.java",
                    "org/xmlpull/v1/XmlPullParser.java",
                    "org/xmlpull/v1/XmlPullParserException.java");

    private AndroidStubFixture() {}

    static void writeStubs(final Path targetRoot) throws IOException {
        for (final String relPath : STUB_PATHS) {
            final String resourcePath = RESOURCE_PREFIX + relPath;
            try (InputStream in = AndroidStubFixture.class.getResourceAsStream(resourcePath)) {
                if (in == null) {
                    throw new IOException("Missing Android stub fixture resource: " + resourcePath);
                }
                final Path destination = targetRoot.resolve(relPath);
                Files.createDirectories(destination.getParent());
                Files.copy(in, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
