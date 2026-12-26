# JEBML uses reflection
-keepclassmembers class * extends org.ebml.Element {
    <init>(...);
}

# Glance finds the widgets to update by the class name of their GlanceAppWidget. If R8 merges
# NowPlayingWidget and ShelfWidget into one class, updating one turns the other into it.
-keep class * extends androidx.glance.appwidget.GlanceAppWidget

# The Claude summaries use the Anthropic Java SDK, which reads and writes its models with Jackson through reflection.
-keep class com.anthropic.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-dontwarn com.google.auto.value.AutoValue
-dontwarn java.beans.**
-dontwarn java.lang.reflect.**
-keep class com.github.victools.** { *; }
-dontwarn com.github.victools.**
-dontwarn io.opentelemetry.**
-dontwarn org.slf4j.**
