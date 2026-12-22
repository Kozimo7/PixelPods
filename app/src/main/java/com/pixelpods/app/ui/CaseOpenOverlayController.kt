package com.pixelpods.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.pixelpods.app.MainActivity
import com.pixelpods.app.R
import com.pixelpods.app.data.PodsRepository
import com.pixelpods.app.model.CaseLidState
import com.pixelpods.app.model.ConnectionStatus
import com.pixelpods.app.model.PodsAction
import com.pixelpods.app.model.PodsUiState
import com.pixelpods.app.ui.components.ListeningModeBar
import com.pixelpods.app.ui.components.PodsHeroSection
import com.pixelpods.app.ui.icons.PixelPodsIcons
import com.pixelpods.app.ui.theme.PixelPodsTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Manages the floating Material 3 case-open bottom sheet rendered over the homescreen
 * via [WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY] when the user has granted
 * "Display over other apps".
 */
object CaseOpenOverlayController {

    private const val AUTO_DISMISS_TIMEOUT_MS = 15_000L
    private const val EXIT_ANIMATION_DURATION_MS = 200L

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeSession: OverlaySession? = null

    val isShowing: Boolean
        get() = activeSession?.let { !it.isDismissing } == true

    fun show(context: Context, repository: PodsRepository): Boolean {
        val appContext = context.applicationContext
        if (!Settings.canDrawOverlays(appContext)) return false

        return if (Looper.myLooper() == Looper.getMainLooper()) {
            showOnMain(appContext, repository)
        } else {
            mainHandler.post { showOnMain(appContext, repository) }
            true
        }
    }

    fun dismiss() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            activeSession?.let(::animateDismiss)
        } else {
            mainHandler.post { activeSession?.let(::animateDismiss) }
        }
    }

    internal fun dismissImmediate() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            activeSession?.let(::tearDownSession)
        } else {
            mainHandler.post { activeSession?.let(::tearDownSession) }
        }
    }

    private fun showOnMain(appContext: Context, repository: PodsRepository): Boolean {
        if (!Settings.canDrawOverlays(appContext)) return false

        val existing = activeSession
        if (existing != null) {
            if (existing.repository === repository) {
                existing.exitTearDownJob?.cancel()
                existing.exitTearDownJob = null
                existing.isDismissing = false
                existing.visibleState.value = true
                resetAutoDismissTimer(existing)
                return true
            }
            tearDownSession(existing)
        }

        val lifecycleOwner = OverlayLifecycleOwner()
        lifecycleOwner.onCreate()

        val windowContext = runCatching {
            val display = appContext.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                appContext.createWindowContext(
                    display,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null,
                )
            } else {
                appContext
            }
        }.getOrElse { appContext }

        val themedContext = ContextThemeWrapper(windowContext, R.style.Theme_PixelPods)
        val windowManager = themedContext.getSystemService(WindowManager::class.java)
            ?: appContext.getSystemService(WindowManager::class.java)
            ?: run {
                lifecycleOwner.onDestroy()
                return false
            }

        var sessionRef: OverlaySession? = null
        val rootView = OverlayRootLayout(
            context = themedContext,
            onBackPressed = { sessionRef?.let(::animateDismiss) },
            onTouchActivity = { sessionRef?.let(::resetAutoDismissTimer) },
        )
        val composeView = ComposeView(themedContext).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        }
        rootView.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        rootView.setViewTreeLifecycleOwner(lifecycleOwner)
        rootView.setViewTreeSavedStateRegistryOwner(lifecycleOwner)

        val session = OverlaySession(
            windowManager = windowManager,
            rootView = rootView,
            composeView = composeView,
            lifecycleOwner = lifecycleOwner,
            repository = repository,
        )
        sessionRef = session

        composeView.setContent {
            PixelPodsTheme(darkTheme = isSystemInDarkTheme()) {
                val uiState by repository.uiState.collectAsStateWithLifecycle()
                val isVisible by session.visibleState.collectAsStateWithLifecycle()

                LaunchedEffect(Unit) {
                    if (!session.isDismissing) {
                        session.visibleState.value = true
                    }
                }

                CaseOpenSheetBackdrop(
                    visible = isVisible,
                    uiState = uiState,
                    onAction = { action ->
                        resetAutoDismissTimer(session)
                        repository.dispatch(action)
                    },
                    onOpenApp = {
                        val launchIntent = Intent(appContext, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        runCatching { appContext.startActivity(launchIntent) }
                        animateDismiss(session)
                    },
                    onDismiss = { animateDismiss(session) },
                    onUserInteraction = { resetAutoDismissTimer(session) },
                )
            }
        }

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }

        try {
            windowManager.addView(rootView, layoutParams)
            session.viewAdded = true
        } catch (_: RuntimeException) {
            composeView.disposeComposition()
            rootView.setViewTreeLifecycleOwner(null)
            rootView.setViewTreeSavedStateRegistryOwner(null)
            lifecycleOwner.onDestroy()
            session.scope.cancel()
            return false
        }

        lifecycleOwner.onResume()
        activeSession = session

        session.scope.launch {
            repository.caseCloseEvents.collect {
                animateDismiss(session)
            }
        }
        resetAutoDismissTimer(session)
        return true
    }

    private fun resetAutoDismissTimer(session: OverlaySession) {
        if (activeSession !== session || session.isDismissing) return
        session.autoDismissJob?.cancel()
        session.autoDismissJob = session.scope.launch {
            delay(AUTO_DISMISS_TIMEOUT_MS)
            animateDismiss(session)
        }
    }

    private fun animateDismiss(session: OverlaySession) {
        if (activeSession !== session || session.isDismissing) return
        session.isDismissing = true
        session.autoDismissJob?.cancel()
        session.autoDismissJob = null
        session.visibleState.value = false
        session.exitTearDownJob?.cancel()
        session.exitTearDownJob = session.scope.launch {
            delay(EXIT_ANIMATION_DURATION_MS)
            tearDownSession(session)
        }
    }

    private fun tearDownSession(session: OverlaySession) {
        if (activeSession === session) {
            activeSession = null
        }
        session.isDismissing = true
        session.autoDismissJob?.cancel()
        session.autoDismissJob = null
        session.exitTearDownJob?.cancel()
        session.exitTearDownJob = null
        session.scope.cancel()
        session.composeView.disposeComposition()
        if (session.viewAdded) {
            session.viewAdded = false
            runCatching { session.windowManager.removeViewImmediate(session.rootView) }
        }
        session.rootView.setViewTreeLifecycleOwner(null)
        session.rootView.setViewTreeSavedStateRegistryOwner(null)
        session.lifecycleOwner.onDestroy()
    }

    private class OverlaySession(
        val windowManager: WindowManager,
        val rootView: OverlayRootLayout,
        val composeView: ComposeView,
        val lifecycleOwner: OverlayLifecycleOwner,
        val repository: PodsRepository,
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val visibleState = MutableStateFlow(false)

        @Volatile
        var isDismissing: Boolean = false
        var viewAdded: Boolean = false
        var autoDismissJob: Job? = null
        var exitTearDownJob: Job? = null
    }

    private class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateRegistryController.savedStateRegistry

        fun onCreate() {
            savedStateRegistryController.performAttach()
            savedStateRegistryController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }

        fun onResume() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun onDestroy() {
            if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
            }
        }
    }

    private class OverlayRootLayout(
        context: Context,
        private val onBackPressed: () -> Unit,
        private val onTouchActivity: () -> Unit,
    ) : FrameLayout(context) {

        private val backInvokedCallback = OnBackInvokedCallback {
            onBackPressed()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                backInvokedCallback,
            )
        }

        override fun onDetachedFromWindow() {
            findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(backInvokedCallback)
            super.onDetachedFromWindow()
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_UP) {
                onTouchActivity()
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                onBackPressed()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }
}

@Composable
internal fun CaseOpenSheetBackdrop(
    visible: Boolean,
    uiState: PodsUiState,
    onAction: (PodsAction) -> Unit,
    onOpenApp: () -> Unit,
    onDismiss: () -> Unit,
    onUserInteraction: () -> Unit = {},
) {
    val dismissThresholdPx = with(LocalDensity.current) { 96.dp.toPx() }
    var isDragging by remember { mutableStateOf(false) }
    var dismissedByDrag by remember { mutableStateOf(false) }
    var rawDragOffsetPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(visible) {
        if (visible) {
            isDragging = false
            dismissedByDrag = false
            rawDragOffsetPx = 0f
        }
    }

    val settledOffsetPx by animateFloatAsState(
        targetValue = if (isDragging || dismissedByDrag) rawDragOffsetPx else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "caseSheetDragOffset",
    )
    val effectiveOffsetPx = if (isDragging || dismissedByDrag) rawDragOffsetPx else settledOffsetPx

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(durationMillis = 200)),
            exit = fadeOut(animationSpec = tween(durationMillis = 180)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f))
                    .pointerInput(onDismiss) {
                        detectTapGestures { onDismiss() }
                    }
                    .semantics {
                        contentDescription = "Dismiss case popup"
                        onClick {
                            onDismiss()
                            true
                        }
                    },
            )
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp),
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = 0.85f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                initialOffsetY = { it },
            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = slideOutVertically(
                animationSpec = tween(durationMillis = 180),
                targetOffsetY = { it },
            ) + fadeOut(animationSpec = tween(durationMillis = 150)),
        ) {
            CaseOpenSheetCard(
                uiState = uiState,
                onAction = onAction,
                onOpenApp = onOpenApp,
                onDismiss = onDismiss,
                modifier = Modifier
                    .offset { IntOffset(0, effectiveOffsetPx.roundToInt()) }
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            rawDragOffsetPx = (rawDragOffsetPx + delta).coerceAtLeast(0f)
                        },
                        onDragStarted = {
                            isDragging = true
                            onUserInteraction()
                        },
                        onDragStopped = { velocity ->
                            isDragging = false
                            onUserInteraction()
                            if (rawDragOffsetPx > dismissThresholdPx || velocity > 900f) {
                                dismissedByDrag = true
                                onDismiss()
                            } else {
                                rawDragOffsetPx = 0f
                            }
                        },
                    ),
            )
        }
    }
}

@Composable
fun CaseOpenSheetCard(
    uiState: PodsUiState,
    onAction: (PodsAction) -> Unit,
    onOpenApp: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val telemetry = uiState.telemetry

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(32.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = uiState.displayDeviceName,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = telemetry.status.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = caseSheetStatusColor(telemetry.status),
                        )
                        if (telemetry.lidState == CaseLidState.OPEN) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = CaseLidState.OPEN.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = PixelPodsIcons.Close,
                        contentDescription = "Dismiss",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            PodsHeroSection(telemetry = telemetry)

            AnimatedVisibility(
                visible = telemetry.isAapConnected,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                ListeningModeBar(
                    selectedMode = telemetry.listeningMode,
                    capabilities = telemetry.model.capabilities,
                    enabled = true,
                    onSelectMode = { onAction(PodsAction.SetListeningMode(it)) },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "Dismiss",
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = 11.sp,
                            maxFontSize = 14.sp,
                            stepSize = 0.5.sp,
                        ),
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (telemetry.isAapConnected || uiState.preferences.associatedAddress == null) {
                    Button(
                        onClick = onOpenApp,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "Open PixelPods",
                            maxLines = 1,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 11.sp,
                                maxFontSize = 14.sp,
                                stepSize = 0.5.sp,
                            ),
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    val isConnecting = telemetry.status == ConnectionStatus.CONNECTING_L2CAP
                    Button(
                        onClick = { onAction(PodsAction.ConnectAssociated) },
                        enabled = !isConnecting,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = if (isConnecting) "Connecting…" else "Connect",
                            maxLines = 1,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 11.sp,
                                maxFontSize = 14.sp,
                                stepSize = 0.5.sp,
                            ),
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun caseSheetStatusColor(status: ConnectionStatus): Color = when (status) {
    ConnectionStatus.CONNECTED_AAP -> MaterialTheme.colorScheme.tertiary
    ConnectionStatus.ERROR -> MaterialTheme.colorScheme.error
    ConnectionStatus.BLE_NEARBY,
    ConnectionStatus.CONNECTING_L2CAP,
    -> MaterialTheme.colorScheme.primary
    ConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
}
