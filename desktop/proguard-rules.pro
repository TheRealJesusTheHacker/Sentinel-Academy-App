# ProGuard rules for the Windows release build (Compose Desktop / CMP 1.7.3 runs
# ProGuard on the release jars). The warnings this rule silences are references
# from kotlinx-datetime's serializer classes to the kotlinx-serialization runtime,
# which is not part of this app's dependency graph — the same graph ships and runs
# in the Linux .deb build. Taken from the CI build log of 2026-11-14 (886 warnings,
# all in this one family).
-dontwarn kotlinx.serialization.**

# ---------------------------------------------------------------------
# kotlinx-coroutines Main dispatcher — ServiceLoader keep (Desktop 1.0.2).
#
# Convicted 2026-11-15 from the 1.0.1 release output itself: ProGuard
# shrinking removed EVERY class of kotlinx-coroutines-swing (output jar:
# 0 classes, input: 7) while keeping its resource file
# META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory,
# which names kotlinx.coroutines.swing.SwingDispatcherFactory. The
# factory is reachable ONLY through ServiceLoader, which static
# reachability cannot see; the Compose default rules and the rules
# kotlinx-coroutines itself ships only -keepnames the factory
# INTERFACE (prevents renaming — and this build is -dontobfuscate
# anyway — but does not prevent shrinking). At startup
# MainDispatcherLoader therefore failed to load the Main dispatcher
# and the app died before its first window with the dialog "Module
# with the Main dispatcher had failed to initialize" (WITHOUT-ME R-1
# proof runs 43695933770 / 43696270539 / 43696637083, 3x on clean
# windows-latest runners). The Linux .deb never showed it: it is built
# with packageDeb (non-release, unprocessed jars).
#
# The keeps below are the targeted fix: the Swing factory by name,
# plus the generic ServiceLoader contract (any MainDispatcherFactory
# implementation, with the no-arg constructor ServiceLoader calls).
# Keeping the factory keeps its createDispatcher() graph reachable
# (SwingDispatcher / ImmediateSwingDispatcher). The services resource
# file itself is a resource, not a class: ProGuard already copies it
# (proven in the 1.0.1 output), so no rule is needed for it.
# ---------------------------------------------------------------------
-keep class kotlinx.coroutines.swing.SwingDispatcherFactory { <init>(); }
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory { <init>(); }

# ---------------------------------------------------------------------
# JNA — native-bridge keeps (Desktop 1.0.3).
#
# Convicted 2026-11-15 from the 1.0.2 release output itself (the
# catalog-fetch diagnostic): ProGuard shrinking gutted the JNA core
# jar (125 -> 88 classes) and, worse, removed MEMBERS of the classes
# it kept — including com.sun.jna.Native members that JNA's own
# native dispatch library looks up by name during Native.<clinit>
# (initIDs). Reproduced on this machine with the shipped-config
# output jar: Native.load dies with
#   java.lang.UnsatisfiedLinkError: Can't obtain static method
#   dispose from class com.sun.jna.Native
# while the input jar loads and invokes cleanly. The same pass
# renamed the app's own WinDpapi$Crypt32 interface methods to
# synthetic names (CryptProtectData$481a84d3) — JNA maps interface
# methods to native exports BY NAME, so DPAPI could never resolve —
# and removed WinDpapi$Kernel32.LocalFree entirely.
#
# Why this presented as a SILENT catalog failure on Windows only:
# the first network call (the anonymous catalog fetch at boot)
# builds its sa-bid Cookie header from DesktopStore.deviceId();
# on a fresh Windows install that write runs through the DPAPI
# backend (EncryptedFileBackend useDpapi=true -> WinDpapi.protect
# -> Native.load("crypt32")), so the UnsatisfiedLinkError — an
# Error, not an Exception — escapes AcademyApi's catch (Exception)
# transport handling and kills the ViewModel's catalog coroutine
# before it can set either `catalog` or `catalogFailed`: the
# sign-up screen kept its hardcoded fallback track labels forever
# with no failure notice (WITHOUT-ME proof runs 43700372077 /
# 43700803639). On Linux the same jars fail HONESTLY: the store's
# libsecret probe wraps Native.load in runCatching (Throwable), so
# the store falls back to the AES-GCM file backend and the fetch
# proceeds to its real result. Android never ships this code (its
# store is not JNA-backed) and is unaffected.
#
# JNA is a reflective/JNI bridge by design: its classes are reached
# from native code and by name, which static reachability cannot
# see — the same failure family as the coroutines factory above.
# The keeps below are JNA's documented contract, scoped to the JNA
# CORE artifact's own packages (com.sun.jna.platform.** belongs to
# the separate jna-platform artifact, which no app code references;
# it stays unkept). The app-side rules keep the JNA types the app
# itself declares: Structure subclasses (DesktopStore's DataBlob)
# and Library interfaces (WinDpapi's Crypt32/Kernel32), whose
# method names ARE the native export names.
# ---------------------------------------------------------------------
-keep class com.sun.jna.* { *; }
-keep class com.sun.jna.internal.** { *; }
-keep class com.sun.jna.ptr.** { *; }
-keep class com.sun.jna.win32.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep interface * extends com.sun.jna.Library { *; }
-keep class * extends com.sun.jna.Callback { *; }
