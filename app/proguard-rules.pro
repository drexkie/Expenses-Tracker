# Keep generic signatures & annotations for Gson / Kotlin reflection
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# Keep data models & WorkManager worker
-keep class com.andrex.expensetracker.ExpenseLog { *; }
-keep class com.andrex.expensetracker.ExpenseEntry { *; }
-keep class com.andrex.expensetracker.TransactionType { *; }
-keep class com.andrex.expensetracker.ReleaseInfo { *; }
-keep class com.andrex.expensetracker.DailyReviewWorker { *; }

# Gson TypeToken subclasses
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Suppress optional JVM warnings from OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
