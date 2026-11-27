# Keep engine JNI entry points when the AAR is embedded.
-keep class app.devcop.app.engine.** { *; }
-keep class go.** { *; }

# org.json is used at runtime via android.util / org.json (framework classes are kept).
