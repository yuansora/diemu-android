# Keep Kotlin metadata and standard runtime classes intact while allowing R8 to strip unused code.
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn java.lang.invoke.StringConcatFactory

# sync17-d7：jsoup 的可选依赖（re2j 正则后端、JSpecify 注解）不在包里。
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.annotations.**
