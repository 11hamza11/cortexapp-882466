# Proprietary & Confidential Software — Copyright (c) @CortX_Team
# Unauthorized reverse engineering, decompilation, or redistribution is strictly prohibited.

-optimizationpasses 5
-allowaccessmodification
-repackageclasses 'x'
-overloadaggressively
-dontusemixedcaseclassnames
-renamesourcefileattribute SourceFile
-keepattributes !LineNumberTable,!LocalVariableTable,!LocalVariableTypeTable,!SourceFile

-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
    public static *** w(...);
    public static *** e(...);
}

-keep public class * extends android.app.Activity
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
