# Parchment Compose Native consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-compose-native.

# Preserve retained native Compose lazy host entry points and state savers.
-keepclassmembers,allowshrinking class mobi.parchment.compose.lazy.** {
    public static <methods>;
    public <init>(...);
}

# Keep the cross-AAR package-private Geometry SPI boundary and internal bridges under
# R8 -repackageclasses while still permitting shrinking and optimization of unused members.
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.**
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.CarouselGeometry
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.JustifiedIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.MasonryIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ParallaxProjection
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ParallaxProjection$Plane
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ScrollPhysics
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.SnapAlignment
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.SpatialIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternChapterIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternChapterIndex$*
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternGeometry
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternGeometry$*
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridview.GridLaneSizing
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridview.GridSpanIndex
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.listview.ExtentSumTree
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.listview.ExtentSumTree$*

# Core Parchment treats androidx.annotation as compileOnly.
-dontwarn androidx.annotation.**
