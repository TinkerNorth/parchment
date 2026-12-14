# Parchment RecyclerView bridge consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-recyclerview.

# Keep XML inflation constructors only for bridge view classes retained by the application.
-keepclassmembers class mobi.parchment.recyclerview.PooledRowLayout {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
}
-keepclassmembers class mobi.parchment.widget.adapterview.RecyclerParallaxView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
