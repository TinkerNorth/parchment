# Parchment Compose consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-compose.

# Preserve retained Compose host entry points and configuration value types.
-keepclassmembers,allowshrinking class mobi.parchment.compose.** {
    public static <methods>;
    public <init>(...);
}

# Keep the cross-AAR Geometry SPI package boundary under R8 -repackageclasses
# while still permitting shrinking and optimization of unused members.
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.CarouselGeometry
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.JustifiedIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.MasonryIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ParallaxProjection
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ParallaxProjection$Plane
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternChapterIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternChapterIndex$*
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternGeometry

# Core Parchment treats androidx.annotation as compileOnly.
-dontwarn androidx.annotation.**
