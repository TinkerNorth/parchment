# Parchment Compose consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-compose.

# Preserve retained Compose host entry points and configuration value types.
-keepclassmembers,allowshrinking,allowoptimization class mobi.parchment.compose.** {
    public static <methods>;
    public <init>(...);
}

# Core Parchment treats androidx.annotation as compileOnly.
-dontwarn androidx.annotation.**
