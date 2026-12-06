plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// Release signing — the owner's custodied key only, never the debug key
// (the family Sphinx pattern; secret names match the release-environment
// secrets sealed into this repo, identical to the Command App repo's).
//
// Signing material comes ONLY from the environment; nothing secret is
// stored in this repo:
//   SENTINEL_APP_KEYSTORE           path to the owner's PKCS12 keystore file
//   SENTINEL_APP_KEYSTORE_PASSWORD  keystore password
//   SENTINEL_APP_KEY_ALIAS          key alias inside the keystore
//   SENTINEL_APP_KEY_PASSWORD       key password
//
// All four set  -> release builds sign with the owner's key.
// Some set      -> configuration fails: a half-set signing setup is a
//                  mistake, not a mode. No fallback key exists.
// None set      -> release builds stay UNSIGNED (compile proof only);
//                  the signed* task below refuses to run.
// ---------------------------------------------------------------------------
val signingEnvNames = listOf(
    "SENTINEL_APP_KEYSTORE",
    "SENTINEL_APP_KEYSTORE_PASSWORD",
    "SENTINEL_APP_KEY_ALIAS",
    "SENTINEL_APP_KEY_PASSWORD",
)
val signingEnv = signingEnvNames.associateWith { System.getenv(it) }
val presentSigningEnv = signingEnv.filterValues { !it.isNullOrBlank() }
val releaseSigningReady = presentSigningEnv.size == signingEnvNames.size

if (presentSigningEnv.isNotEmpty() && !releaseSigningReady) {
    throw GradleException(
        "Sentinel Academy App release signing is only partly configured. Set all four of " +
            signingEnvNames.joinToString(", ") + " — or none of them. " +
            "A signed build needs the owner's custodied keystore; there is no fallback key."
    )
}

android {
    namespace = "net.sentinelsafeguard.academyapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "net.sentinelsafeguard.academyapp"
        minSdk = 26
        targetSdk = 35
        // 1.0.0 (2026-11-10, owner order): the FOUNDATION — theme,
        // motion, icon package, start screen, lock scaffolding.
        // 1.1.0 (2026-11-10, phase 2): the FULL app against the
        // LIVE Academy App API (contract BUILD RECORD 2026-11-10).
        // Signup/login/logout on the sessions-row token model
        // (SecureStore, 7-day fixed TTL, clean re-login path;
        // armed pending-confirmation shape handled); the PIN lock
        // wired onto the stored session; catalog + enroll + promo
        // entitlement; the road in the server's own order with
        // server-computed states; lessons rendered natively from
        // the six-type block vocabulary with /api/app/check
        // server-side grading (payloads carry no answer/explain —
        // there is no field here for one to land in); quizzes and
        // finals on the paper/score protocol with the honest
        // blurs count and the stable per-install sa-bid device id;
        // certificate issue (morph/tick — trust-adjacent) with the
        // ruled confetti celebration on the certificates screen
        // only; streaks card ("a guide, not a requirement");
        // verify via /api/app/verify ONLY (never the employer
        // API), malformed refused client-side and presented
        // identically to never-issued. access:"free" is display
        // data only — NO commerce surface exists in this build;
        // the paywall is a later phase by the owner's sequencing.
        // 1.1.4 (2026-11-20, owner order): fingerprint unlock to
        // the estate's automatic biometric sign-in standard. When
        // the user turns it on in Settings (a PIN must be set
        // first — the PIN is the fallback), the system prompt
        // appears AUTOMATICALLY on the lock screen, on cold start
        // and on every re-lock; there is no fingerprint button.
        // Dismissing the prompt leaves the PIN entry fully
        // usable. Android-only: the decision rules are pure
        // (data/BiometricLogic.kt), the prompt + switch live in
        // the Android Platform.kt seam, the enabled flag lives in
        // SecureStore, and removing the PIN removes the flag with
        // it. The desktop edition's sign-in flow is untouched
        // (no shared source changes; its lock stays PIN-only).
        // 1.2.0 (2026-12-01, Academy Improvement Program):
        // course + lesson videos (the one locked youtube-nocookie
        // WebView — see ui/Platform.kt and SECURITY.md for the
        // recorded exception), hands-on labs with server-confirmed
        // completion, the /api/me resume "Continue learning" card,
        // and guest browsing with the server-gated first-lesson
        // preview. All four ride the shared API the web ships on
        // (mirror rule); every new field is additive-tolerant.
        // 1.2.1 (2026-12-01): the unlock hardening the estate
        //     audit ordered (E4) — the PIN verifier is Argon2id
        //     now (Bouncy Castle, RFC 9106 second profile; old
        //     salted-SHA-256 verifiers migrate on the next
        //     successful unlock), PIN attempts are throttled
        //     with escalating persisted lockouts, fingerprint
        //     unlock is cryptographic (the Settings switch's
        //     confirmation prompt seals a BIOMETRIC_STRONG
        //     Keystore wrap whose unwrap is verified before the
        //     app opens), and PINs run 6–12 digits. Plus the
        //     owner's update standard: an in-app update check
        //     against the site versions feed with a products
        //     hand-off, in Settings → About. Desktop twin: 1.0.4.
        // 1.2.2 (2026-12-01): video player fix — the 1.2.1
        //     wrapper pane rendered black and never played on
        //     the owner's phone (the iframed player cannot
        //     initialize with third-party cookies refused and
        //     DOM storage off). The pane now enables cookies
        //     (incl. third-party) and DOM storage for its one
        //     WebView only, confined by the unchanged navigation
        //     law, and attaches a plain WebChromeClient; the
        //     shared player screen gains the "Open on YouTube"
        //     escape under the pane on both surfaces (Android
        //     had none). Desktop twin: 1.0.5.
        // 1.3.0 (2026-12-01, owner directive): video plays
        //     INSIDE the app WITHOUT YouTube. The WebView is
        //     deleted outright — the zero-WebView law is fully
        //     restored — and the pane is a native Media3
        //     ExoPlayer over first-party streams (the overlay's
        //     `stream` HLS, falling back once to `stream_mp4`;
        //     only https URLs on sentinelsafeguard.net survive
        //     parsing). YouTube remains only as the "Open on
        //     YouTube" external handoff under the player. Plus
        //     the PIN warm-return grace: returning within
        //     120 s of backgrounding no longer re-demands the
        //     PIN — except during a live exam paper, which
        //     re-locks immediately as always. Desktop twin:
        //     1.0.6 (its pane hands off the MP4 stream).
        // 1.5.0 (2026-12-04, Academy Premium Program wave 4):
        //     offline study. Course and lesson videos download
        //     into the app (Media3 DownloadManager +
        //     DownloadService over the same first-party streams,
        //     validated by the same streamUrlAllowed rule at
        //     parse AND at enqueue), playback prefers the
        //     downloaded copy through the shared cache, and
        //     fetched lesson bodies are cached so a downloaded
        //     course can be studied — not just watched — with
        //     no connection (grading still needs the network and
        //     says so). A Downloads surface in Settings lists
        //     downloaded courses, storage used, and per-course /
        //     delete-all removal. Entitlement is honest: Best
        //     Practice (free) downloads are unrestricted; Expert
        //     downloads require the account's entitlement, and
        //     when an authenticated catalog refresh reports the
        //     track locked, its downloaded videos and cached
        //     lessons are DELETED (documented in AcademyLogic).
        //     Android-only by nature (Media3 has no desktop
        //     twin in the pinned graph): the desktop edition
        //     renders the honest note at the same seams and its
        //     build is re-proven. No new dependencies — the
        //     download machinery rides the Media3 1.5.1 modules
        //     already pinned (exoplayer / datasource /
        //     database); verification metadata untouched.
        // 1.6.0 (2026-12-06, Academy Wave 6 app surface +
        //     Wave 1 follow-up): listen mode, flashcards, and
        //     the owned-state Expert welcome.
        //     - LISTEN MODE: lessons whose payload carries the
        //       Wave 6 `audio` object (the narration MP3 + its
        //       indexed length, gated server-side exactly like
        //       the video overlay) gain an audio card with a
        //       native Media3 player — the app's own Compose
        //       controls (play/pause, seek, position/length).
        //       The URL survives parsing only through the same
        //       streamUrlAllowed rule as every stream (https
        //       on exactly sentinelsafeguard.net). Foreground
        //       playback only — this codebase has no
        //       media-session service, so there are no
        //       background/lock-screen controls; the player
        //       pauses on background and releases with the
        //       lesson, the video pane's discipline. Audio is
        //       STREAMED: the 1.5.0 download machinery keys on
        //       course videos and does not fit audio lessons,
        //       so they do not ride it (recorded limit).
        //     - FLASHCARDS: the glossary decks, the daily
        //       review queue and the mark rule are the
        //       server's (Wave 6 endpoints); the app renders
        //       the confirmed state and never computes
        //       due-ness, streaks or retirement. Home carries
        //       the due-count card; Expert decks route a 402
        //       to the paywall like every other Expert gate.
        //     - WELCOME: an entitled Expert road opens with
        //       the member welcome — gratitude, the Expert
        //       Member marker, and the inventory counted live
        //       from the catalog payload (the web unlock
        //       page's standard, Wave 1 item 2's app-side
        //       follow-up). No money-back language anywhere.
        //     Desktop twin compiles (its audio seam is the
        //     system-player handoff, like its video pane).
        //     No new dependencies; verification metadata
        //     untouched; manifest unchanged.
        // 1.6.1 (2026-12-06): the fullscreen rotation glitch
        //     fix (owner's phone report on 1.6.0: lesson video
        //     fine inline, glitchy turning to fullscreen).
        //     Diagnosis (code-level; the app is FLAG_SECURE so
        //     no screenshots exist): the PlayerView was never
        //     re-parented or recreated (1.5.1's shape-stable
        //     composition holds), and the fullscreen state
        //     machine's logic is sound — the defects were the
        //     SURFACE and the TIMING. (1) Media3's PlayerView
        //     defaults to a SurfaceView, whose picture lives in
        //     a separate window layer that lags the layout and
        //     is torn down/recreated at the new size across
        //     the rotation. (2) Orientation reports were
        //     applied from a LaunchedEffect, one frame after
        //     the rotation's own composition, so a full frame
        //     of the inline pane inside the landscape window
        //     composed first and the fullscreen shape landed
        //     as a second relayout, with the immersive bar
        //     hide resizing the window a third time.
        //     Fixes: the pane's PlayerView is inflated from
        //     res/layout/player_view.xml with
        //     surface_type="texture_view" (Media3 1.5.1 has
        //     no programmatic setter; a TextureView renders
        //     in the view hierarchy and rescales smoothly),
        //     still ONE view instance for the pane's life; and
        //     orientation settles SYNCHRONOUSLY during
        //     composition via the new pure
        //     playerFullscreenSettle, so rotation + shape
        //     change land as one layout. Everything 1.5.1 got
        //     right is preserved (no activity recreation, no
        //     playback restart or position loss, Back exits
        //     fullscreen, downloaded playback on the same
        //     path) and everything 1.6.0 added is untouched.
        //     No new dependencies; verification metadata
        //     untouched; manifest unchanged.
        versionCode = 15
        versionName = "1.6.1"
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(signingEnv.getValue("SENTINEL_APP_KEYSTORE")!!)
                storePassword = signingEnv.getValue("SENTINEL_APP_KEYSTORE_PASSWORD")
                keyAlias = signingEnv.getValue("SENTINEL_APP_KEY_ALIAS")
                keyPassword = signingEnv.getValue("SENTINEL_APP_KEY_PASSWORD")
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            // Obfuscation + shrinking for every release build. The
            // keep rules in proguard-rules.pro are deliberate and
            // enumerated; the mapping file R8 emits is archived by
            // CI as a build artifact and is NEVER committed (it is
            // the deobfuscation key for release crash reports).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/NOTICE.md",
                "META-INF/LICENSE.md",
                "META-INF/INDEX.LIST",
            )
        }
    }
}

val verifyReleaseSigning by tasks.registering {
    group = "verification"
    description = "Fails unless the owner's release signing is fully configured in the environment."
    doLast {
        if (!releaseSigningReady) {
            throw GradleException(
                "No signed Sentinel Academy App build can be made here: the signing environment is not set. " +
                    "Set SENTINEL_APP_KEYSTORE, SENTINEL_APP_KEYSTORE_PASSWORD, " +
                    "SENTINEL_APP_KEY_ALIAS and SENTINEL_APP_KEY_PASSWORD from the owner's " +
                    "custodied keystore secrets, then run the signed task again. Unsigned and " +
                    "debug-signed builds are compile proofs only — never releases."
            )
        }
    }
}

tasks.register("signedRelease") {
    group = "build"
    description = "Builds the signed release APK with the owner's keystore (refuses without it)."
    dependsOn(verifyReleaseSigning, "assembleRelease")
}

tasks.configureEach {
    if (name == "assembleRelease") {
        mustRunAfter(verifyReleaseSigning)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Lifecycle anchors at the family's pinned 2.8.7 (the Mail App's
    // pattern). The code genuinely uses both: viewModel() from
    // lifecycle-viewmodel-compose (AppRoot) and the lifecycle runtime
    // the Compose lifecycle owner stands on (AndroidViewModel /
    // viewModelScope in AcademyViewModel). Without these anchors the
    // graph settles on the raw transitive requests (lifecycle 2.6.x,
    // arch.core 2.1.0) — versions that are neither pinned in
    // gradle/verification-metadata.xml nor carried by the family
    // seed repo, which is exactly how the first Linode release build
    // failed at dependency resolution (2026-11-10).
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    constraints {
        // Pin the rest of the drift to the versions already pinned
        // in gradle/verification-metadata.xml (lifecycle 2.8.7
        // family, arch.core 2.2.0). Constraints only — no new
        // dependencies, no pin changes, no downgrades: every module
        // named here is already requested transitively at an older
        // version (savedstate -> arch.core 2.1.0; the 2.6.x lifecycle
        // requests from activity-compose / activity-ktx / emoji2 and
        // the 2.6.x family's own alignment constraints).
        implementation("androidx.lifecycle:lifecycle-common:2.8.7")
        implementation("androidx.lifecycle:lifecycle-common-java8:2.8.7")
        implementation("androidx.lifecycle:lifecycle-process:2.8.7")
        implementation("androidx.lifecycle:lifecycle-runtime:2.8.7")
        implementation("androidx.arch.core:core-common:2.2.0")
        implementation("androidx.arch.core:core-runtime:2.2.0")
    }

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // On-device security: Keystore-backed encrypted storage for the
    // app-lock scaffolding (phase 2 wires the lock itself).
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Fingerprint unlock (1.1.4): androidx.biometric at the
    // family's pinned 1.1.0 — the same version the Mail App ships
    // and the version already pinned in
    // gradle/verification-metadata.xml. Used ONLY for the
    // automatic lock-screen prompt and the Settings enable
    // confirmation; no fingerprint material ever reaches the app.
    implementation("androidx.biometric:biometric:1.1.0")
    // The PIN verifier's Argon2id (1.2.1): the Aegis-proven
    // Bouncy Castle provider. Pinned in
    // gradle/verification-metadata.xml like every dependency.
    implementation("org.bouncycastle:bcprov-jdk18on:1.77")

    // Native video playback (1.3.0): Media3 ExoPlayer — the
    // WebView embed is deleted and course videos play from
    // first-party HLS/MP4 streams on our own host. media3-ui
    // supplies the PlayerView (controller: play/pause/seek);
    // media3-exoplayer-hls supplies the HLS source factory the
    // default media-source factory picks up for .m3u8. Every
    // module (and its transitives) is pinned in
    // gradle/verification-metadata.xml like every dependency.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
