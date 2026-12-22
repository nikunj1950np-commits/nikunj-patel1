# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Preserve line numbers for de-obfuscatable release crash stack traces via mapping.txt
# while hiding original source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Moshi / R8 audit note (Moshi 1.15.2 + KSP codegen):
# - All 18 Iifl* wire DTO/request/envelope types use @JsonClass(generateAdapter = true).
#   KSP generates per-class conditional rules in mergeReleaseGeneratedProguardFiles/proguard.txt
#   and Moshi/Retrofit/kotlin-reflect consumer rules already bundle kotlin.Metadata preservation.
# - IiflReadOnlyRepository.defaultMoshi() also registers KotlinJsonAdapterFactory() as a fallback.
#   If any future unannotated DTO is parsed via reflection, prefer adding
#   @JsonClass(generateAdapter = true) rather than adding broad package-wide -keep rules or
#   disabling isMinifyEnabled / isShrinkResources.
# - If a third-party/unannotated DTO must rely on reflection, add a narrow keep rule only for it:
#   -keep class com.example.path.ToExactDto { *; }

