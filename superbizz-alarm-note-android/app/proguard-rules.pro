# Keep Room & Serialization classes
-keepclassmembers class * {
    @androidx.room.Entity <fields>;
}
-keepattributes *Annotation*, InnerClasses
-dontwarn kotlinx.serialization.**
