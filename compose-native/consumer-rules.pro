# Parchment Compose Native consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-compose-native.

# Preserve retained native Compose lazy host entry points and state savers.
-keepclassmembers,allowshrinking class mobi.parchment.compose.lazy.** {
    public static <methods>;
    public <init>(...);
}

# Keep only the compose-native internal bridges and the package-private :library Geometry SPI
# classes they access under R8 -repackageclasses while permitting shrinking and optimization.
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.CarouselSurface
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.CarouselSurfaceKt
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.LegacyCarouselEngine
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ParallaxPlaneStrip
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ParallaxSurface
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ScrollPhysicsSurface
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.ScrollPhysicsSurface$*
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.SpatialIndexSurface
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.SpatialIndexSurface$*
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternGroupSpec
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridpatternview.PatternViewportSurface
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.gridview.GridSpanSurface
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.listview.ExtentRunParams
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.listview.ExtentRunParamsKt
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.listview.ListExtentSurface
-keep,allowshrinking,allowoptimization class mobi.parchment.widget.adapterview.listview.ListExtentSurface$*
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
