# R8 rules for the release build.
#
# Most of what the app depends on ships its own consumer rules — okhttp, Play services
# and Compose all do — so this file only covers what reflection-driven code in *our*
# modules needs, plus the belt-and-braces rules for kotlinx.serialization.

# ---- kotlinx.serialization ----------------------------------------------------------
#
# The library has shipped consumer rules since 1.5, but they are cheap to restate and
# the failure mode without them is nasty: the ADS-B parse throws on the first poll and
# the app looks like it has simply lost the network. Verified against a live feed after
# shrinking, not assumed.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,InnerClasses

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# Our own wire types and the hand-written AltBaro serializer. alt_baro arrives as either
# a number or the string "ground", so this one is not generated and R8 cannot infer that
# it is reachable from the generated descriptor alone.
-keep,includedescriptorclasses class io.github.itsniklas.transit.core.Adsb* { *; }
-keep,includedescriptorclasses class io.github.itsniklas.transit.core.AltBaro* { *; }
-keep,includedescriptorclasses class io.github.itsniklas.transit.engine.CaptureEntry { *; }
-keepclassmembers class io.github.itsniklas.transit.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# ---- Ktor ---------------------------------------------------------------------------
#
# Ktor references several engines and optional integrations that are not on this
# classpath; without these the build fails on warnings for classes we deliberately do
# not ship.
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn kotlinx.atomicfu.**

# ---- Keep line numbers in stack traces ----------------------------------------------
#
# Obfuscated frames are worthless for a bug reported from the field, and this costs a
# few kilobytes. SourceFile is renamed so it does not leak the original paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
