package hu.matepazy.menetrendgo

import android.os.Bundle
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate

/* THESIS: search and recents first; departure discovery gets its own screen.
 * OWN-WORLD: icy blue ground, ink text, royal-blue actions, fully rounded milky panels.
 * STORY: choose stops, search, scan departures, inspect the journey and its vehicle.
 * FIRST VIEWPORT: title, two station rows and swap, departure date, wide search, recents.
 * FORM: user-approved concept A, revised results flow; seed 1b242c78, brief overrides roll.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review,
 * the verdict, DESIGN.md, and every shipping raster carrying its provenance.
 */
class MainActivity : ComponentActivity() {
    private var trackingRequest by mutableIntStateOf(0)
    private var offlineRequest by mutableIntStateOf(0)
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("tracking", false)) trackingRequest++
        if (intent.getStringExtra("tab") == "offline") offlineRequest++
    }
    override fun attachBaseContext(newBase: Context) {
        val configuration=Configuration(newBase.resources.configuration)
        configuration.setLocales(LocaleList.forLanguageTags("hu"))
        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.getStringExtra("tab") == "offline") offlineRequest++
        Locale.setDefault(Locale.forLanguageTag("hu"))
        PassNotifications.saved(this).forEach { PassNotifications.schedule(this,it) }
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.auto(
            android.graphics.Color.TRANSPARENT,android.graphics.Color.TRANSPARENT))
        setContent { val state: AppState = viewModel(); MenetrendTheme(state.theme) {
            // Terms are accepted only as the train departs, so the gate stays up through the animation.
            val ready = state.onboardingDone && state.termsAccepted
            AnimatedContent(ready, transitionSpec = {
                fadeIn(tween(AppMotion.Reveal, easing = AppMotion.Arrival)) togetherWith fadeOut(tween(AppMotion.Dismiss))
            }, label = "Onboarding") { done ->
                if (!done) OnboardingFlow(state.termsAccepted, consentOnly = state.onboardingDone) { state.acceptTerms(); state.finishOnboarding() }
                else StationFocusOverlay { MenetrendApp(state, intent.getStringExtra("tab"), trackingRequest,
                    if (intent.getBooleanExtra("tracking", false)) intent.getStringExtra("trackingSession") else null,
                    onDismissOfflineSchedulesIntro = if (state.showOfflineSchedulesIntro) state::dismissOfflineSchedulesIntro else null,
                    offlineRequest = offlineRequest) }
            }
            if (ready) ShakeToReport(state)
            if (ready && !state.showOfflineSchedulesIntro && !state.showDataSourceIntro) {
                UpdateHost(state.updates)
            }
        } }
    }
}

private val Light = lightColorScheme(primary=Color(0xFF2864D9), onPrimary=Color.White,
    background=Color(0xFFEDF4FA), onBackground=Color(0xFF112D43), surface=Color(0xFFF8FBFF),
    onSurface=Color(0xFF112D43), surfaceVariant=Color(0xFFE3EDFA), onSurfaceVariant=Color(0xFF4E6581),
    primaryContainer=Color(0xFFDCEAFF), onPrimaryContainer=Color(0xFF174FAF), outline=Color(0xFF71849C),
    secondaryContainer=Color(0xFFDCEAFF),onSecondaryContainer=Color(0xFF174FAF),
    surfaceDim=Color(0xFFD7E3EF),surfaceBright=Color(0xFFF8FBFF),
    surfaceContainerLowest=Color.White,surfaceContainerLow=Color(0xFFF1F7FD),
    surfaceContainer=Color(0xFFEAF2FA),surfaceContainerHigh=Color(0xFFE3EDF7),
    surfaceContainerHighest=Color(0xFFDBE7F3),surfaceTint=Color(0xFF2864D9))
// Cool charcoal keeps the blue reserved for actions and selection.
internal val Dark = darkColorScheme(
    primary=Color(0xFF9FC2FF), onPrimary=Color(0xFF082F65),
    primaryContainer=Color(0xFF203F68), onPrimaryContainer=Color(0xFFD8E7FF),
    secondary=Color(0xFFB8C7DE), onSecondary=Color(0xFF243247),
    secondaryContainer=Color(0xFF2B394C), onSecondaryContainer=Color(0xFFDCE6F5),
    tertiary=Color(0xFF8FD3CD), onTertiary=Color(0xFF003735),
    tertiaryContainer=Color(0xFF174E4B), onTertiaryContainer=Color(0xFFB0F0E9),
    background=Color(0xFF111317), onBackground=Color(0xFFE7E9EF),
    surface=Color(0xFF1B1E24), onSurface=Color(0xFFE7E9EF),
    surfaceVariant=Color(0xFF303640), onSurfaceVariant=Color(0xFFBEC6D2),
    outline=Color(0xFF8792A2), outlineVariant=Color(0xFF424A57),
    error=Color(0xFFFFB4AB), onError=Color(0xFF690005),
    errorContainer=Color(0xFF6F2424), onErrorContainer=Color(0xFFFFDAD6),
    inverseSurface=Color(0xFFE7E9EF), inverseOnSurface=Color(0xFF2C3038),
    inversePrimary=Color(0xFF2864D9), scrim=Color.Black,
    surfaceDim=Color(0xFF111317), surfaceBright=Color(0xFF373C46),
    surfaceContainerLowest=Color(0xFF0C0E12), surfaceContainerLow=Color(0xFF171A20),
    surfaceContainer=Color(0xFF1B1E24), surfaceContainerHigh=Color(0xFF252A32),
    surfaceContainerHighest=Color(0xFF303640), surfaceTint=Color(0xFF9FC2FF))

// Keep the canvas black while charcoal panels remain distinct from it.
internal val Oled = Dark.copy(
    background=Color.Black, surface=Color(0xFF111317), surfaceDim=Color.Black,
    surfaceBright=Color(0xFF292E36), surfaceContainerLowest=Color.Black,
    surfaceContainerLow=Color(0xFF0C0E12), surfaceContainer=Color(0xFF111317),
    surfaceContainerHigh=Color(0xFF1B1E24), surfaceContainerHighest=Color(0xFF252A32),
    surfaceVariant=Color(0xFF252A32), surfaceTint=Color.Transparent)

internal val LocalAppDarkTheme = staticCompositionLocalOf { false }

@Composable fun MenetrendTheme(choice: String, content: @Composable () -> Unit) {
    val dark = choice == "dark" || choice == "oled" || (choice == "system" && isSystemInDarkTheme())
    val scheme=when { choice == "oled" -> Oled; dark -> Dark; else -> Light }
    val view=LocalView.current
    SideEffect {
        (view.context as? ComponentActivity)?.window?.let {window ->
            WindowCompat.getInsetsController(window,view).apply {
                isAppearanceLightStatusBars=!dark
                isAppearanceLightNavigationBars=!dark
            }
        }
    }
    MaterialTheme(colorScheme=scheme,
        shapes=Shapes(extraSmall=RoundedCornerShape(16.dp),small=RoundedCornerShape(24.dp),medium=RoundedCornerShape(28.dp),large=RoundedCornerShape(32.dp),extraLarge=RoundedCornerShape(36.dp)),
        content={CompositionLocalProvider(LocalContentColor provides scheme.onBackground,
            LocalAppDarkTheme provides dark, content=content)})
}

// The rounded bar floats above content; list padding keeps final actions reachable.
val LocalBottomOverlayInset = staticCompositionLocalOf { 0.dp }

// Smootherstep has zero slope and curvature at both ends, so the fade has no visible knee.
private fun smootherstep(u: Float)=u*u*u*(u*(u*6f-15f)+10f)
private const val FeatherSteps=16
/** Strength runs 1→0 away from the screen edge; [hold] keeps the system-bar side fully covered. */
private fun featherStops(top: Boolean, hold: Float, color: (Float) -> Color): Array<Pair<Float,Color>> {
    val ramp=(0..FeatherSteps).map { i -> val u=i/FeatherSteps.toFloat(); val d=hold+(1f-hold)*u
        (if(top) d else 1f-d) to color(1f-smootherstep(u)) }
    return (if(hold>0f) ramp+((if(top) 0f else 1f) to color(1f)) else ramp).sortedBy { it.first }.toTypedArray()
}
private fun featherMask(top: Boolean, endY: Float=Float.POSITIVE_INFINITY)=
    Brush.verticalGradient(*featherStops(top,.25f) { Color.Black.copy(alpha=it) },endY=endY)

/** Reuses the page's display list, so the backdrop never composes a second interactive UI. */
@Composable private fun FeatheredContent(enabled: Boolean, bottomHeight: Dp, content: @Composable () -> Unit) {
    val backdrop=rememberGraphicsLayer()
    val blurredBackdrop=rememberGraphicsLayer()
    val ground=MaterialTheme.colorScheme.background
    val topInset=WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val topHeight=if(topInset>0.dp) topInset+24.dp else 0.dp
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()
            .graphicsLayer { compositingStrategy=if(enabled) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
            .drawWithContent {
            if(enabled) {
                backdrop.record { this@drawWithContent.drawContent() }
                drawLayer(backdrop)
                if(android.os.Build.VERSION.SDK_INT>=31) {
                    // Blur the complete page before cropping either edge. Blurring a small
                    // strip with Clamp stretches its boundary pixels into a visible band.
                    blurredBackdrop.renderEffect=BlurEffect(18.dp.toPx(),18.dp.toPx(),TileMode.Decal)
                    blurredBackdrop.record { drawLayer(backdrop) }
                    // Crossfade the sharp and blurred page rather than stacking them.
                    // Otherwise dark badges show twice and leave a shadow-like band.
                    if(topHeight>0.dp) {
                        val height=topHeight.toPx().coerceAtMost(size.height)
                        drawRect(featherMask(true,height),
                            size=androidx.compose.ui.geometry.Size(size.width,height),blendMode=BlendMode.DstOut)
                    }
                    if(bottomHeight>0.dp) {
                        val height=bottomHeight.toPx().coerceAtMost(size.height)
                        translate(top=size.height-height) {
                            drawRect(featherMask(false,height),
                                size=androidx.compose.ui.geometry.Size(size.width,height),blendMode=BlendMode.DstOut)
                        }
                    }
                }
            } else drawContent()
        },contentAlignment=Alignment.TopCenter) { content() }
        if(enabled) {
            // Both system-bar edges share one effect, mirrored vertically at the top.
            listOf(true to topHeight,false to bottomHeight).forEach { (top,height) ->
            if(height>0.dp) Box(Modifier.align(if(top) Alignment.TopCenter else Alignment.BottomCenter).fillMaxWidth().height(height)
                .graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen;clip=true }
                .drawWithContent {
                    drawContent()
                    drawRect(featherMask(top),blendMode=BlendMode.DstIn)
                }
                .drawWithContent {
                    if(android.os.Build.VERSION.SDK_INT>=31) translate(top=if(top) 0f else -(backdrop.size.height-size.height)) { drawLayer(blurredBackdrop) }
                    drawRect(Brush.verticalGradient(*featherStops(top,0f) { ground.copy(alpha=.82f*it) }))
                })
            }
        }
    }
}

@Composable fun Glass(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GlassSurface(modifier=modifier,shape=MaterialTheme.shapes.medium) {
        Column(Modifier.padding(AppLayout.PanelPadding),content=content)
    }
}
@Composable fun PageTitle(title: String, subtitle: String? = null, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(AppLayout.CompactGap)) {
        if(back != null) IconButton(onClick=back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,"Vissza") }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(AppLayout.LabelGap)) {
            Text(title,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            if(subtitle != null) DirectionText(subtitle,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

@Composable fun MainButton(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick=onClick,enabled=enabled,shape=CircleShape,modifier=Modifier.fillMaxWidth().heightIn(min=58.dp), border = glassBorder(buttonGlassTone(enabled))) {
        Icon(icon,null,Modifier.size(22.dp)); Spacer(Modifier.width(10.dp)); Text(label,style=MaterialTheme.typography.titleMedium)
    }
}
@Composable fun InfoPanel(title: String, message: String, retry: (() -> Unit)? = null) {
    Glass(Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Info,null,tint=MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp)); Text(title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
        Spacer(Modifier.height(AppLayout.CompactGap)); Text(message,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(retry != null) TextButton(onClick=retry) { Text("Újrapróbálás") }
    }
}
@Composable fun LoadingRows() {
    Column(verticalArrangement=Arrangement.spacedBy(AppLayout.ItemGap)) {
        VehicleProgress(Modifier.fillMaxWidth().clip(CircleShape))
        repeat(3) { Surface(Modifier.fillMaxWidth().height(100.dp),shape=RoundedCornerShape(28.dp),color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.5f)) {} }
    }
}

private val moreTabs = setOf(AppTab.Passes, AppTab.Settings, AppTab.Saved, AppTab.About, AppTab.Schedules)

@Composable fun MenetrendApp(
    vm: AppState,
    initialTab: String?,
    trackingRequest: Int = 0,
    trackingSession: String? = null,
    onDismissOfflineSchedulesIntro: (() -> Unit)? = null,
    offlineRequest: Int = 0,
) {
    var tab by rememberSaveable { mutableIntStateOf(if(initialTab == "passes") AppTab.Passes else AppTab.Plan) }
    var page by rememberSaveable { mutableStateOf("search") }
    var wrappedOpen by rememberSaveable { mutableStateOf(false) }
    var selected by vm::selectedJourney
    var journeyReturnPage by rememberSaveable { mutableStateOf("results") }
    LaunchedEffect(trackingRequest, trackingSession) {
        if (vm.journeyTrackingBetaEnabled && trackingSession != null) {
            val journey = JourneyTracking.state.value.session?.journey ?: runCatching {
                TrackingSession.parse(org.json.JSONObject(trackingSession)).journey
            }.getOrNull()
            if (journey != null) { selected = journey; tab = 0; journeyReturnPage = "search"; page = "journey" }
        }
    }
    var returning by remember { mutableStateOf(false) }
    // The live destination and predictive preview share the retained scroll anchor.
    val resultsNavigation = key(vm.searchGeneration) {
        val listState = rememberLazyListState()
        remember(listState) { ResultsNavigationState(listState) }
    }
    LaunchedEffect(page,selected) {
        if(page=="routeMap" && selected==null) page="search"
    }
    var tripId by rememberSaveable { mutableStateOf("") }
    var tripDay by rememberSaveable { mutableStateOf(LocalDate.now(Budapest).toString()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, tab, page, tripId, tripDay, vm.mapRefreshSeconds) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Maps own their polling in TransportMap, including embedded map views.
            if(page == "trip" || (tab == 0 || tab == 4) && page == "journey") {
                while(true) {
                    vm.refreshVehicles()
                    if(page == "trip" && tripId.isNotEmpty()) vm.loadTrip(tripId,tripDay)
                    delay(vm.mapRefreshSeconds * 1_000L)
                }
            }
        }
    }
    fun back() {
        returning=true
        when {
            page == "vehicleMap" -> page="trip"
            page == "routeMap" -> page="journey"
            page == "trip" -> page = if(selected != null) "journey" else "search"
            page == "journey" -> { selected=null; page=journeyReturnPage }
            page == "results" -> page="search"
            tab in moreTabs && tab != vm.navPinned.tab -> { tab=AppTab.More; page="search" }
            tab != 0 -> { tab=0; page="search" }
        }
    }
    val mapScreen=page=="routeMap" || page=="vehicleMap"
    var navInMotion by remember { mutableStateOf(false) }
    // Stable destination ids (AppTab); the third slot holds the pinned Több destination, if any.
    val destinations = listOf(AppTab.Plan to "Tervezés", AppTab.Map to "Térkép") +
        listOfNotNull(vm.navPinned.tab?.let { it to vm.navPinned.label }) + (AppTab.More to "Több")
    val icons = listOf(Icons.Outlined.Search,Icons.Outlined.Map,Icons.Outlined.CreditCard,Icons.Outlined.Settings,Icons.Outlined.BookmarkBorder,Icons.Outlined.Menu)
    val navItems=destinations.map { (index,label) -> label to icons[index] }
    // A destination opened from Több keeps Több selected in the bar.
    val navTab = if (destinations.any { it.first == tab }) tab else AppTab.More
    fun openExtras() { returning=false; vm.settingsRequest="Extras"; tab=AppTab.Settings; page="search"; selected=null }
    fun openDeveloper() { returning=false; vm.settingsRequest=if(DevTools.settings.active) "DevSimulation" else "DevNetwork"; tab=AppTab.Settings; page="search"; selected=null }
    // The offline timetable expiry notification opens Több › Menetrendek.
    LaunchedEffect(offlineRequest) { if(offlineRequest>0) { returning=false; tab=AppTab.Schedules; page="search"; selected=null } }
    var offlineDrawer by rememberSaveable { mutableStateOf(false) }
    var offlineRoutes by rememberSaveable { mutableStateOf(false) }
    if(offlineDrawer) OfflineModeDrawer(onDismiss={offlineDrawer=false},
        openRoutes={offlineDrawer=false;offlineRoutes=true},
        openDownloads={offlineDrawer=false;returning=false;tab=AppTab.Schedules;page="search";selected=null})
    if(offlineRoutes) OfflineRoutesSheet(onDismiss={offlineRoutes=false})
    // status.matepazy.com: checked on resume and every 5 minutes while visible; never while offline.
    val statusLifecycle=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(statusLifecycle) {
        statusLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while(true) { delay(ServiceStatus.dueIn()); ServiceStatus.refresh(); delay(ServiceStatus.INTERVAL_MILLIS) } }
    }
    val statusIssues=ServiceStatus.issues
    var statusDrawer by rememberSaveable { mutableStateOf(false) }
    if(statusDrawer && statusIssues.isNotEmpty() && !OfflineStatus.active) ServiceStatusDrawer(statusIssues,onDismiss={statusDrawer=false})
    // Map Back previews need the destination's navigation and measured insets too.
    @Composable fun NavigationFrame(mapScreen: Boolean, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val wide = maxWidth >= 700.dp
        val largeFont=LocalDensity.current.fontScale>1.15f
        Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(if(wide || mapScreen) WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom else WindowInsetsSides.Horizontal))) {
            if(wide && !mapScreen) NavigationLongPressHost(vm,navItems,::openExtras) {
              NavigationRail(modifier=Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),containerColor=MaterialTheme.colorScheme.surface) {
                Spacer(Modifier.height(30.dp))
                @OptIn(ExperimentalMaterial3Api::class)
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    destinations.forEach { (index,label) -> NavigationRailItem(selected=navTab==index,onClick={returning=false;tab=index;page="search";selected=null},
                        icon={if(vm.navLabels) Icon(icons[index],null) else HeavyIcon(icons[index],label,28.dp,LocalContentColor.current)},label=if(vm.navLabels) {{Text(label)}} else null) }
                }
              }
            }
            Scaffold(containerColor=Color.Transparent,contentWindowInsets=WindowInsets(0),
                bottomBar={ if(!mapScreen) {
                    // The live-map vehicle sheet takes the bottom edge; the bar returns when it closes.
                    AnimatedVisibility(!(tab==1 && vm.mapVehicle!=null),
                        enter=slideInVertically(tween(AppMotion.Reveal,easing=AppMotion.Arrival)) {it}+fadeIn(tween(AppMotion.Reveal)),
                        exit=slideOutVertically(tween(AppMotion.Dismiss)) {it}+fadeOut(tween(AppMotion.Dismiss))) {
                    Column(Modifier.then(if(wide) Modifier.navigationBarsPadding() else Modifier)) {
                    AnimatedVisibility(OfflineStatus.active,
                        enter=expandVertically(tween(AppMotion.Reveal,easing=AppMotion.Arrival))+fadeIn(tween(AppMotion.Reveal)),
                        exit=shrinkVertically(tween(AppMotion.Dismiss))+fadeOut(tween(AppMotion.Dismiss))) {
                        Box(Modifier.fillMaxWidth().padding(horizontal=AppLayout.PageGutter).padding(top=6.dp,bottom=if(wide) 6.dp else 0.dp),contentAlignment=Alignment.Center) {
                            OfflineModeBar(onClick={offlineDrawer=true},modifier=Modifier.widthIn(max=560.dp))
                        }
                    }
                    // Offline mód wins: while it shows, the status check does not run anyway.
                    AnimatedVisibility(statusIssues.isNotEmpty() && !OfflineStatus.active,
                        enter=expandVertically(tween(AppMotion.Reveal,easing=AppMotion.Arrival))+fadeIn(tween(AppMotion.Reveal)),
                        exit=shrinkVertically(tween(AppMotion.Dismiss))+fadeOut(tween(AppMotion.Dismiss))) {
                        Box(Modifier.fillMaxWidth().padding(horizontal=AppLayout.PageGutter).padding(top=6.dp,bottom=if(wide) 6.dp else 0.dp),contentAlignment=Alignment.Center) {
                            ServiceStatusBar(statusIssues.ifEmpty{ServiceStatus.lastShown},onClick={statusDrawer=true},modifier=Modifier.widthIn(max=560.dp))
                        }
                    }
                    // Fejlesztői beállítások: a running simulation is always announced; Hibakereső rétegek adds live request data.
                    AnimatedVisibility(DevTools.settings.active || (DevTools.overlays && vm.developerSettingsUnlocked),
                        enter=expandVertically(tween(AppMotion.Reveal,easing=AppMotion.Arrival))+fadeIn(tween(AppMotion.Reveal)),
                        exit=shrinkVertically(tween(AppMotion.Dismiss))+fadeOut(tween(AppMotion.Dismiss))) {
                        Box(Modifier.fillMaxWidth().padding(horizontal=AppLayout.PageGutter).padding(top=6.dp,bottom=if(wide) 6.dp else 0.dp),contentAlignment=Alignment.Center) {
                            DevStatusBar(onClick=::openDeveloper,modifier=Modifier.widthIn(max=560.dp))
                        }
                    }
                    if(!wide) GlassSurface(Modifier.navigationBarsPadding().padding(horizontal=AppLayout.PageGutter,vertical=6.dp),shape=MaterialTheme.shapes.large,
                        level=GlassLevel.Floating) {
                        NavigationLongPressHost(vm,navItems,::openExtras) {
                        LiquidNavigationBar(navItems,
                            selected=destinations.indexOfFirst { it.first==navTab },largeFont=largeFont,
                            onSelect={ pos -> returning=false;tab=destinations[pos].first;page="search";selected=null },
                            onMotion={ navInMotion=it },liquid=vm.navLiquid,labels=vm.navLabels)
                        }
                    }
                    }
                    }
                } }
            ) { inset ->
                Box(Modifier.fillMaxSize().padding(top=inset.calculateTopPadding()).imePadding(),contentAlignment=Alignment.TopCenter) {
                    CompositionLocalProvider(LocalBottomOverlayInset provides inset.calculateBottomPadding()) {
                    // The bar has a 6dp outer top margin; keep the feather below its surface edge.
                    FeatheredContent(enabled=tab!=1 && !mapScreen,bottomHeight=if(wide) 0.dp else (inset.calculateBottomPadding()-6.dp).coerceAtLeast(0.dp)) {
                    Box(Modifier.widthIn(max=if(mapScreen) Dp.Infinity else if(tab==1) 1600.dp else 760.dp).fillMaxSize()) {
                        content()
                    }
                    }
                    }
                }
            }
        }
    }
    }
    @Composable fun BackPreview() {
                            when {
                                page=="vehicleMap" -> TripScreen(vm,tripId,tripDay,{},{})
                                page=="routeMap" && selected!=null -> JourneyScreen(vm,selected!!,{},onTrip={},onMap={},refreshTransfers=false)
                                page=="trip" && selected!=null -> JourneyScreen(vm,selected!!,{},onTrip={},onMap={},refreshTransfers=false)
                                page=="trip" && tab==1 -> NearbyScreen(vm)
                                page=="journey" && journeyReturnPage=="results" -> ResultsScreen(vm,resultsNavigation,{},refreshDepartures=false) {}
                                page=="journey" && tab==4 -> SavedScreen(vm,{},onJourney={})
                                tab in moreTabs && tab != vm.navPinned.tab -> MoreScreen(vm) {}
                                else -> SearchScreen(vm, onTracking = {}, onWrapped = { wrappedOpen = true }) {}
                            }
    }
    // Destinations opened from Több show a back arrow to it; pinned ones are top-level and have none.
    val moreBack: (() -> Unit)? = if (tab != vm.navPinned.tab) ({ returning=true; tab=AppTab.More; page="search" }) else null
    CompositionLocalProvider(LocalNavigationInMotion provides { navInMotion }) {
    PredictiveBackPane(enabled=mapScreen && vm.mapVehicle==null,onBack=::back,
        preview={ NavigationFrame(mapScreen=false) { BackPreview() } }) {
        NavigationFrame(mapScreen) {
                        PredictiveBackPane(enabled=!mapScreen && (page!="search" || tab!=0) && vm.mapVehicle==null,onBack=::back,preview={
                            BackPreview()
                        }) {
                        ScreenArrival("$tab:$page",animate=!returning) {
                        when {
                            page=="vehicleMap" -> VehicleMapScreen(vm,tripId,::back)
                            page=="routeMap" && selected!=null -> JourneyMapScreen(vm,selected!!,::back)
                            page == "trip" -> TripScreen(vm, tripId, tripDay, ::back) { returning=false;vm.mapVehicle=null;page="vehicleMap" }
                            tab==0 && page=="results" -> ResultsScreen(vm,resultsNavigation,::back) { returning=false;selected=it;journeyReturnPage="results";page="journey" }
                            (tab==0 || tab==4) && page=="journey" && selected!=null -> JourneyScreen(vm,selected!!,::back,
                                onTrip={ leg -> returning=false;tripId=leg.tripId; tripDay=Instant.ofEpochMilli(leg.start).atZone(Budapest).toLocalDate().toString(); vm.loadTrip(tripId,tripDay); page="trip" },
                                onMap={ returning=false;vm.mapVehicle=null;page="routeMap" })
                            tab==0 -> SearchScreen(vm,onTracking={selected=it;tab=0;journeyReturnPage="search";page="journey"},
                                onWrapped={wrappedOpen=true}) { returning=false;vm.search();page="results" }
                            tab==AppTab.Saved -> SavedScreen(vm,onSearch={ returning=false;tab=0;vm.search();page="results" },onPlan={ returning=false;tab=0;page="search" },onBack=moreBack) {
                                returning=false;selected=it;journeyReturnPage="search";page="journey" }
                            tab==1 -> NearbyScreen(vm)
                            tab==AppTab.Passes -> PassesScreen(vm,onBack=moreBack)
                            tab==AppTab.More -> MoreScreen(vm) { returning=false;tab=it;page="search";selected=null }
                            tab==AppTab.About -> SettingsScreen(vm, root="About", onBack=moreBack)
                            tab==AppTab.Schedules -> SettingsScreen(vm, root="Schedules", onBack=moreBack)
                            else -> SettingsScreen(vm, onWrapped = { wrappedOpen = true }, onBack=moreBack)
                        }
                        }
                        }
        }
    }
    }
    if (wrappedOpen) MavWrappedScreen { wrappedOpen = false }
    if (onDismissOfflineSchedulesIntro != null) {
        OfflineSchedulesIntro(onDismissOfflineSchedulesIntro)
        LaunchedEffect(vm) { vm.markOfflineSchedulesIntroPresented() }
    } else if (vm.showDataSourceIntro) {
        DataSourceIntroSheet(vm::dismissDataSourceIntro)
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun DataSourceIntroSheet(onDismiss: () -> Unit) {
    AppBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * .85f)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = AppLayout.SheetPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.ItemGap)) {
                PageTitle("Több élő jármű a térképen")
                Text("A térképen mostantól a MÁVPlusz és az utas.hu egyesített élő járműadatai jelennek meg: több járművet látsz, a kétszer szereplőket összevonjuk.",
                    style = MaterialTheme.typography.bodyLarge)
                Text("Az útvonaltervezés és a menetrendek továbbra is a MÁVPlusz adatait használják.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.fillMaxWidth().padding(AppLayout.SheetPadding), verticalArrangement = Arrangement.spacedBy(AppLayout.CompactGap)) {
                MainButton("Rendben", Icons.Outlined.Check, onClick = onDismiss)
            }
        }
    }
}

