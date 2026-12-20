# Parchment ADPF consumer ProGuard/R8 rules
# These rules are applied to consumers of parchment-adpf.

# Preserve JNI native method names and declaring class name expected by libparchment_adpf.so.
-keepclasseswithmembernames,includedescriptorclasses class mobi.parchment.adpf.AdpfNativeBridge {
    native <methods>;
}

# androidx.annotation is compileOnly.
-dontwarn androidx.annotation.**
