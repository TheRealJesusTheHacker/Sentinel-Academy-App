package net.sentinelsafeguard.academyapp

import android.app.Application
import android.content.Context

// Process root. Phase 1 (foundation) has nothing to initialise:
// no API client exists until the phase-2 contract lands, and no
// background work runs. The class exists so the manifest names a
// stable application entry point the later phases extend — the
// phase-2 seam is here and in docs/API-CONTRACT.md, not scattered
// through the UI.
//
// 1.5.0: the class additionally holds the application Context
// for the one consumer that cannot be handed one — the offline
// download engine's entitlement purge, driven by the (context-
// free) ViewModel. Holding the reference is all that happens
// here: the engine itself still builds lazily on first use, so
// cold start pays nothing for downloads until they are touched.
class AcademyApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
    }

    companion object {
        @Volatile
        private var appContext: Context? = null

        /** The application context, or null before onCreate
         *  (never in practice — every component runs after it). */
        fun appContextOrNull(): Context? = appContext
    }
}
