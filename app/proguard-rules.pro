# Keep Kotlin metadata and standard runtime classes intact while allowing R8 to strip unused code.
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn java.lang.invoke.StringConcatFactory

# sync17-d7：jsoup 的可选依赖（re2j 正则后端、JSpecify 注解）不在包里。
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.annotations.**

# d17：TVBox jar 爬虫插件按类名链接宿主提供的库，这些类名 / 方法签名不能被 R8 改名或删掉。
-keep class com.github.catvod.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class com.google.gson.** { *; }
-keep class org.jsoup.** { *; }
-keep class androidx.collection.** { *; }
-dontwarn com.github.catvod.**
