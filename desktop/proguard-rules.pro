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
