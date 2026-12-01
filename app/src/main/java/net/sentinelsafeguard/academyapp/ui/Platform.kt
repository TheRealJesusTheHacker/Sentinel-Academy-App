package net.sentinelsafeguard.academyapp.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import net.sentinelsafeguard.academyapp.BuildConfig
import net.sentinelsafeguard.academyapp.R
import net.sentinelsafeguard.academyapp.data.BiometricKeyVault
import net.sentinelsafeguard.academyapp.data.BiometricReadiness
import net.sentinelsafeguard.academyapp.data.SecureStore
import net.sentinelsafeguard.academyapp.data.biometricToggleReady
import net.sentinelsafeguard.academyapp.data.shouldAutoPromptBiometric
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainer
import net.sentinelsafeguard.academyapp.ui.theme.SentinelContainerHigh
import net.sentinelsafeguard.academyapp.ui.theme.SentinelGreen
import net.sentinelsafeguard.academyapp.ui.theme.SentinelMuted
import net.sentinelsafeguard.academyapp.ui.theme.SentinelOnGreen
import androidx.activity.compose.BackHandler as AndroidBackHandler
import androidx.compose.ui.res.painterResource as AndroidPainterResource
import androidx.compose.ui.res.stringResource as AndroidStringResource

// ---------------------------------------------------------------------------
// Platform.kt — ANDROID implementations of the desktop-port seams
// (2026-11-13). Every function here has an identical signature in
// the desktop module's Platform.kt; the shared UI sources call
// only these. Android behavior is exactly what the pre-port code
// did inline — these are moves, not changes.
// ---------------------------------------------------------------------------

@Composable
fun stringResource(id: Int): String = AndroidStringResource(id)

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String =
    AndroidStringResource(id, *formatArgs)

@Composable
fun painterResource(id: Int): Painter = AndroidPainterResource(id)

// ---------------------------------------------------------------------------
// Video playback (1.2.0) — THE app's one WebView, and the recorded
// exception to the family's zero-WebView law (justification in
// PROGRAM-RECORD.md's 1.2.0 section and SECURITY.md).
//
// The law existed so no remote page could ever run inside the
// app. This pane is built so that remains true in substance:
// - The ONLY remote URL the pane can ever reach is the exact
//   embed URL inside the wrapper: built by youtubeEmbedUrl()
//   from a server-supplied video id validated against
//   ^[A-Za-z0-9_-]{6,20}$ — https://www.youtube-nocookie.com/
//   embed/<id>, no parameters, no other input reaches the pane.
// - 1.2.1 (Error 153 fix): the pane no longer loadUrl()s the
//   embed directly. A bare top-level load carries no HTTP
//   Referer, and YouTube's player answers that with Error 153
//   ("player configuration error"). Instead the pane loads the
//   minimal local wrapper from youtubeEmbedHtml() — one iframe
//   pointing at the embed URL, referrerpolicy set — via
//   loadDataWithBaseURL with baseUrl VIDEO_WRAPPER_BASE_URL
//   (the Academy origin). The wrapper document IS the embedding
//   page, so the iframe's request carries that origin as its
//   Referer and the player accepts it. The base URL is an
//   origin ASSIGNMENT for the data document, not a fetch: the
//   wrapper contains no reference to it and the pane never
//   navigates to the Academy site.
// - JavaScript is on FOR THE EMBED ONLY (the nocookie player
//   cannot run without it); file access, content access and
//   mixed content are all OFF.
// - 1.2.2 (black-pane fix): DOM storage and cookies are ON
//   for this pane — first-party AND third-party. The 1.2.1
//   posture (DOM storage off; the WebView default cookie
//   policy, which refuses third-party cookies) left the
//   player unable to initialize: on the owner's phone the
//   pane rendered its black box under the video title and
//   nothing ever played, where 1.2.0's top-level load at
//   least reached YouTube's own error page. The player is a
//   third-party iframe by construction, so third-party
//   cookies and DOM storage are what it needs to start.
//   What confines that grant is the navigation law below:
//   this WebView can only ever load the one embed origin,
//   so any cookie or storage it holds exists only inside
//   this WebView and only for YouTube's embed. No app
//   credential can leak into it — the Academy session never
//   enters this WebView (the API client is a separate
//   HttpURLConnection stack with its own cookie handling,
//   and nothing app-side is ever loaded here). A plain
//   WebChromeClient is attached because the player's chrome
//   (fullscreen, JS dialogs) expects one to exist.
// - The WebViewClient applies the pure videoNavigationAllowed()
//   rule to EVERY navigation: anything that is not the exact
//   embed URL shape is refused (returns true = handled/blocked),
//   so links inside the player cannot take the pane anywhere.
//   The rule is unchanged by the wrapper: the data load is not
//   a navigation, and the iframe's embed URL already passes it.
// - No other screen, component or code path creates a WebView;
//   the pre-1.2.0 sweeps now pin exactly this one occurrence.
// The desktop twin has no WebView at all: it hands off to the
// system browser (its Platform.kt), so the exception is
// Android-only by construction.
// ---------------------------------------------------------------------------

@Composable
fun VideoPlayerPane(videoId: String, modifier: Modifier = Modifier) {
    val embedHtml = net.sentinelsafeguard.academyapp.data.youtubeEmbedHtml(videoId)
    if (embedHtml == null) {
        // A malformed id offers no playback rather than a guess.
        Box(modifier = modifier.background(SentinelContainer))
        return
    }
    // The pane is a 16:9 box by construction (layout fit,
    // 1.2.1): full width, height derived from the ratio —
    // never a fixed height and never unbounded, whatever the
    // call site passes. A caller-supplied aspectRatio in
    // [modifier] states the same ratio and composes harmlessly.
    val paneModifier = modifier
        .fillMaxWidth()
        .aspectRatio(16f / 9f)
    // One wrapper load for [id], shared by factory and update:
    // the view's tag remembers which video it already shows, so
    // recomposition never reloads the player mid-watch (the
    // pre-1.2.1 code compared view.url to the embed URL; a data
    // document's url is its base, so the tag is the honest
    // witness now).
    fun android.webkit.WebView.loadWrapper(id: String, html: String) {
        tag = id
        loadDataWithBaseURL(
            net.sentinelsafeguard.academyapp.data.VIDEO_WRAPPER_BASE_URL,
            html,
            "text/html",
            "utf-8",
            null,
        )
    }
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = paneModifier,
        factory = { context ->
            android.webkit.WebView(context).apply {
                // 1.2.2: the iframed player cannot initialize
                // without cookies — third-party included, the
                // player IS a third-party iframe — and DOM
                // storage. Set before any load; confined to
                // this WebView by the navigation law (see the
                // law comment above).
                val cookieManager = android.webkit.CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportZoom(false)
                settings.mediaPlaybackRequiresUserGesture = false
                settings.mixedContentMode =
                    android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // Plain chrome client (1.2.2): the player
                // expects one for fullscreen and JS dialogs;
                // no overrides — nothing is widened by it.
                webChromeClient = android.webkit.WebChromeClient()
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: android.webkit.WebView?,
                        request: android.webkit.WebResourceRequest?,
                    ): Boolean =
                        !net.sentinelsafeguard.academyapp.data.videoNavigationAllowed(
                            request?.url?.toString(),
                        )

                    @Deprecated("legacy overload, same rule")
                    override fun shouldOverrideUrlLoading(
                        view: android.webkit.WebView?,
                        url: String?,
                    ): Boolean =
                        !net.sentinelsafeguard.academyapp.data.videoNavigationAllowed(url)
                }
                loadWrapper(videoId, embedHtml)
            }
        },
        update = { view ->
            if (view.tag != videoId) view.loadWrapper(videoId, embedHtml)
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        },
    )
}

/** Edge-to-edge safe area (layout fit, 1.2.1), Android side:
 *  on Android 15+ the window draws edge-to-edge by default, so
 *  without this the top screen content slides under the status
 *  bar and the bottom bar under the gesture bar. The root
 *  surface pads its CONTENT by the system-bar insets (its
 *  background still paints full-bleed). The desktop twin is an
 *  identity: a desktop window's chrome is the window frame,
 *  and there are no system bars to dodge. */
@Composable
fun Modifier.platformSafeAreaPadding(): Modifier =
    windowInsetsPadding(WindowInsets.systemBars)

/** True when the system asks for no animation (animator scale 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val scale = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }
    return reducedMotion(scale)
}

@Composable
fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    AndroidBackHandler(enabled = enabled, onBack = onBack)
}

/** Lifecycle law: ON_STOP during a live exam paper increments the
 *  honest backgrounding count; return from background with the
 *  lock armed re-locks. */
@Composable
fun PlatformLifecycleEffects(vm: AcademyViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, vm) {
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    stopped = true
                    vm.noteBackgrounded()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (stopped) {
                        stopped = false
                        vm.relockIfArmed()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    PlatformBiometricAutoPrompt(vm)
}

// ---------------------------------------------------------------------------
// Fingerprint unlock (1.1.4) — the estate's automatic biometric
// sign-in standard (owner-ruled 2026-11-20), Android side. The
// decision rules are pure (data/BiometricLogic.kt, unit-tested);
// this layer only maps the platform onto them. The desktop twin
// has no biometric surface: its lock stays PIN-only and no copy
// claims otherwise.
// ---------------------------------------------------------------------------

/** The device's strong-fingerprint answer, in the logic layer's
 *  terms. STRONG only — a weak face match does not open a
 *  session lock in this app. */
fun biometricReadiness(context: Context): BiometricReadiness =
    when (BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> BiometricReadiness.READY
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricReadiness.NO_HARDWARE
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricReadiness.NOT_ENROLLED
        else -> BiometricReadiness.UNAVAILABLE
    }

/** Show the system fingerprint prompt. Success is the ONLY
 *  outcome reported: every error (dismissed, negative button,
 *  lockout, hardware) simply closes the prompt and leaves
 *  whatever the user was doing — the PIN field — fully usable.
 *  The negative button is the PIN path, named as such.
 *
 *  Since 1.2.1 the prompt can carry a [BiometricKeyVault]
 *  cipher as its CryptoObject: the caller receives the
 *  authenticated result and completes the cryptographic step
 *  (verify the unwrap, or seal the enrolment) — a bare
 *  success callback no longer opens anything by itself. */
private fun showBiometricPrompt(
    context: Context,
    title: String,
    subtitle: String,
    negativeButtonText: String,
    cryptoObject: BiometricPrompt.CryptoObject? = null,
    onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit,
) {
    val activity = context as? FragmentActivity ?: return
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(context),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess(result)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Deliberately silent: a dismissal is not an
                // error state for the app — the PIN is right
                // there, and the lock screen says so.
            }
        },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText(negativeButtonText)
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            }
        }
        .build()
    if (cryptoObject != null) prompt.authenticate(info, cryptoObject)
    else prompt.authenticate(info)
}

/** The automatic prompt: when the app lands on its lock screen
 *  with fingerprint unlock on, ready, and ENROLLED (a wrapped
 *  lock secret exists — 1.2.1), the prompt is simply THERE —
 *  no button press (the owner's standard). Fires once per lock
 *  cycle; a dismissal never re-fires until the app locks
 *  again. The app unlocks only when the authenticated unwrap
 *  verifies against the stored check hash. */
@Composable
private fun PlatformBiometricAutoPrompt(vm: AcademyViewModel) {
    val context = LocalContext.current
    var promptedThisLock by remember { mutableStateOf(false) }
    val title = stringResource(R.string.lock_title)
    val subtitle = stringResource(R.string.lock_biometric_subtitle)
    val usePin = stringResource(R.string.lock_biometric_use_pin)
    LaunchedEffect(vm.phase) {
        if (vm.phase != AppPhase.LOCKED) {
            promptedThisLock = false
            return@LaunchedEffect
        }
        val store = vm.store as? SecureStore ?: return@LaunchedEffect
        val vault = BiometricKeyVault(context, store)
        if (!shouldAutoPromptBiometric(
                locked = true,
                hasPin = store.hasPin(),
                enabled = store.biometricEnabled(),
                wrapReady = vault.wrapReady(),
                readiness = biometricReadiness(context),
                alreadyPrompted = promptedThisLock,
            )
        ) {
            return@LaunchedEffect
        }
        promptedThisLock = true
        val cipher = vault.unlockCipher() ?: return@LaunchedEffect
        showBiometricPrompt(
            context, title, subtitle, usePin,
            BiometricPrompt.CryptoObject(cipher),
        ) { result ->
            val authed = result.cryptoObject?.cipher
            if (authed != null && vault.verifyUnlock(authed)) {
                vm.unlock()
            }
        }
    }
}

/** Retained holder so the plain AcademyViewModel survives
 *  configuration changes exactly as the old AndroidViewModel did. */
class AcademyViewModelHolder(app: Application) : AndroidViewModel(app) {
    val vm: AcademyViewModel = AcademyViewModel(
        store = SecureStore(app),
        catalogCacheDir = File(app.filesDir, "catalog_cache"),
        userAgent = "SentinelAcademyApp/" + BuildConfig.VERSION_NAME + " (Android)",
    )

    override fun onCleared() {
        vm.close()
    }
}

@Composable
fun rememberAcademyViewModel(): AcademyViewModel {
    val holder: AcademyViewModelHolder = viewModel()
    return holder.vm
}

@Composable
fun appVersionName(): String {
    val context = LocalContext.current
    return remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: ""
    }
}

/** This build's versionCode for the update check (1.2.1) —
 *  the Android feed comparison is by code, never by name.
 *  The desktop twin returns null: its edition is not in the
 *  feed, and the checker honestly reports no signal there. */
@Composable
fun appVersionCode(): Long? {
    val context = LocalContext.current
    return remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrNull()
    }
}

@Composable
fun rememberUrlOpener(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { url: String ->
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            Unit
        }
    }
}

/** Android's extra platform settings section is the fingerprint
 *  unlock control (1.1.4): reduced motion is the system's
 *  animator scale (above) and the credential store is the
 *  Android Keystore, but fingerprint unlock is an Android-only
 *  surface, so its switch lives behind this seam. The desktop
 *  edition renders its own section here (its storage posture);
 *  its lock is PIN-only.
 *
 *  The switch reads the same Keystore-backed store the
 *  ViewModel holds (a second wrapper over the same encrypted
 *  file — the underlying preferences are one per file per
 *  process). Turning ON first proves the fingerprint with a
 *  real prompt: the flag is written only on success, so the
 *  app can never be left "on" behind a fingerprint that does
 *  not work. Turning OFF is immediate and needs no prompt. */
@Composable
fun PlatformExtraSettings() {
    val context = LocalContext.current
    val store = remember { SecureStore(context) }
    // Read on every composition: the PIN section above this one
    // can set or remove the PIN during the same Settings visit,
    // and this section's state must follow it (removing the PIN
    // also removes the stored flag — see SecureStore.clearPin).
    val hasPin = store.hasPin()
    var enabled by remember { mutableStateOf(store.biometricEnabled()) }
    val effectiveEnabled = enabled && hasPin
    val readiness = biometricReadiness(context)
    val ready = biometricToggleReady(hasPin, readiness)
    val promptTitle = stringResource(R.string.settings_biometric_prompt_title)
    val promptSubtitle = stringResource(R.string.lock_biometric_subtitle)
    val usePin = stringResource(R.string.lock_biometric_use_pin)

    Spacer(Modifier.height(24.dp))
    SectionLabel(stringResource(R.string.settings_biometric_title))
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.settings_biometric_body),
        style = MaterialTheme.typography.bodyMedium,
        color = SentinelMuted,
    )
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                stringResource(
                    if (effectiveEnabled) R.string.settings_biometric_on
                    else R.string.settings_biometric_off,
                ),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                stringResource(
                    when {
                        !hasPin -> R.string.settings_biometric_requires_pin
                        readiness != BiometricReadiness.READY ->
                            R.string.settings_biometric_unavailable
                        else -> R.string.lock_biometric_subtitle
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = SentinelMuted,
            )
        }
        Switch(
            checked = effectiveEnabled,
            // On is offered only when it can actually work (PIN +
            // ready fingerprint); off is always available.
            enabled = effectiveEnabled || ready,
            onCheckedChange = { wantOn ->
                if (!wantOn) {
                    store.setBiometricEnabled(false)
                    enabled = false
                    // The wrap dies with the switch: blob,
                    // check hash, and Keystore key.
                    BiometricKeyVault(context, store).disable()
                } else if (ready) {
                    // Turning ON is the enrolment (1.2.1): the
                    // confirmation prompt carries the wrap's
                    // encrypt cipher, and the flag is written
                    // only after the wrap is actually sealed —
                    // the app can never be left "on" behind a
                    // fingerprint that does not work, and the
                    // prompt is cryptographic, not a UI flip.
                    val vault = BiometricKeyVault(context, store)
                    val cipher = try {
                        vault.enrollmentCipher()
                    } catch (e: Exception) {
                        null
                    }
                    if (cipher != null) {
                        showBiometricPrompt(
                            context, promptTitle, promptSubtitle, usePin,
                            BiometricPrompt.CryptoObject(cipher),
                        ) { result ->
                            val authed = result.cryptoObject?.cipher
                            if (authed != null && vault.completeEnrollment(authed)) {
                                store.setBiometricEnabled(true)
                                enabled = true
                            }
                        }
                    }
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = SentinelOnGreen,
                checkedTrackColor = SentinelGreen,
                checkedBorderColor = SentinelGreen,
                uncheckedThumbColor = SentinelMuted,
                uncheckedTrackColor = SentinelContainer,
                uncheckedBorderColor = SentinelContainerHigh,
            ),
        )
    }
}
