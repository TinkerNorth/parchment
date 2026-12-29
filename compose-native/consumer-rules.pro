# Parchment Compose Native consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-compose-native.

# Preserve retained native Compose lazy host entry points and state savers.
-keepclassmembers,allowshrinking,allowoptimization class mobi.parchment.compose.lazy.** {
    public static <methods>;
    public <init>(...);
}

# Core Parchment treats androidx.annotation as compileOnly.
-dontwarn androidx.annotation.**
