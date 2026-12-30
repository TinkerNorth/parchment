# Parchment Coroutines consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-coroutines.

# Preserve Kotlin suspend continuation attributes and extension entry points when retained.
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepclassmembers,allowshrinking,allowoptimization class mobi.parchment.coroutines.** {
    public static <methods>;
}

# Core Parchment treats androidx.annotation as compileOnly.
-dontwarn androidx.annotation.**
