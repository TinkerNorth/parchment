# Parchment consumer ProGuard/R8 rules
# These rules are applied to consumers of this library.

# Keep custom view constructors only for view classes retained by the application.
-keepclassmembers class mobi.parchment.widget.adapterview.** extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Keep Parcelable.Creator fields on retained Parchment saved-state classes.
-keepclassmembers class mobi.parchment.** implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Parchment ships with zero runtime dependencies; androidx.annotation is compileOnly.
-dontwarn androidx.annotation.**
