-keep class ru.cbrf.rates.** { *; }
-keepattributes *Annotation*
-dontwarn okhttp3.**
-dontwarn retrofit2.**

# WorkManager 2.9 keeps InputMerger subclasses but not their constructors, which R8 full mode
# strips: then no work runs at all in release, including Glance's widget sessions
-keepclassmembers class * extends androidx.work.InputMerger { public <init>(); }
