# kotlinx.serialization: keep generated serializers of the API records.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class watch.katsodi.app.** {
    *** Companion;
}
-keepclasseswithmembers class watch.katsodi.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
