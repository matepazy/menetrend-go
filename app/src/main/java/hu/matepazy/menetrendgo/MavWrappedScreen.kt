package hu.matepazy.menetrendgo

import android.animation.ValueAnimator
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.roundToInt

internal val WrappedInk = Color(0xFF131C38)
internal val WrappedIce = Color(0xFFF9F5EB)
internal val WrappedBlue = Color(0xFFB7C7FF)
internal val WrappedYellow = Color(0xFFF0F77E)
private val WrappedDisplay = FontFamily(Font(R.font.wrapped_display))

internal data class WrappedPalette(val ground: Color, val ink: Color, val accent: Color, val onAccent: Color = WrappedInk)

internal enum class WrappedChapter(
    val title: String,
    val palette: WrappedPalette,
    val shareable: Boolean = false,
    val requiresSales: Boolean = false,
) {
    Opening(WrappedTitle, WrappedPalette(Color(0xFF2142D4), WrappedIce, WrappedYellow)),
    Rail("vonat indult útnak", WrappedPalette(WrappedInk, WrappedIce, WrappedBlue), true),
    Calendar("A vasút hangulatingadozásai", WrappedPalette(Color(0xFFF0E76D), WrappedInk, Color(0xFF322289), WrappedIce)),
    Delays("Mennyi az a „kis” késés?", WrappedPalette(Color(0xFFFFBED8), Color(0xFF40142D), Color(0xFF96184F), WrappedIce)),
    DelayYears("évnyi késés gyűlt össze a mért végállomásokon", WrappedPalette(Color(0xFFFF865C), Color(0xFF311A25), Color(0xFF3F1D2D), WrappedIce), true),
    LineAwards("Vonalak: a dobogó két vége", WrappedPalette(Color(0xFF2142D4), WrappedIce, WrappedYellow), true),
    TrainAwards("Éltanuló és évismétlő", WrappedPalette(Color(0xFFCDD7FF), WrappedInk, Color(0xFF2836A9), WrappedIce), true),
    Archive("Közben, az év végén…", WrappedPalette(Color(0xFF262346), WrappedIce, Color(0xFFFAAB8B)), true),
    Hev("pontos HÉV-menet", WrappedPalette(Color(0xFFC9F48B), Color(0xFF173420), Color(0xFF24562F), WrappedIce), true),
    Coach("millió VOLÁN-buszjárat", WrappedPalette(Color(0xFFFFCD60), Color(0xFF352519), Color(0xFF352519), WrappedIce), true),
    CoachSplit("Vidéken busz, Pest körül dugó", WrappedPalette(Color(0xFF9DEADD), Color(0xFF133831), Color(0xFF175A4B), WrappedIce), true),
    CoachLate("buszjárat késett 20 percnél többet", WrappedPalette(Color(0xFF752164), WrappedIce, Color(0xFFFFD1B9)), true),
    Passes("ország- és megyebérlet fogyott", WrappedPalette(Color(0xFFF3CBF9), Color(0xFF2C183D), Color(0xFF522888), WrappedIce), true, true),
    Tickets("Ülőhelyvadászat, hivatalosan", WrappedPalette(Color(0xFF153D34), WrappedIce, Color(0xFFD8F6B1)), true, true),
    FareValue("És ez mennyi forintban?", WrappedPalette(Color(0xFF2B193D), WrappedIce, Color(0xFFFFE58D)), true, true),
    Finale("Végállomás", WrappedPalette(WrappedInk, WrappedIce, WrappedYellow), true),
}

private val LocalWrappedPalette = staticCompositionLocalOf { WrappedChapter.Opening.palette }
/** The app's own colours, so drawers opened from the story look like every other drawer. */
internal val LocalAppColorScheme = staticCompositionLocalOf<ColorScheme?> { null }

@Composable
internal fun rememberWrappedBannerDismissal(): Pair<Boolean, () -> Unit> {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("mav_wrapped", Context.MODE_PRIVATE) }
    var dismissed by rememberSaveable { mutableStateOf(preferences.getBoolean("hide_2026_banner", false)) }
    val visible = !dismissed && wrappedBannerInSeason(LocalDate.now(Budapest))
    return visible to {
        preferences.edit { putBoolean("hide_2026_banner", true) }
        dismissed = true
    }
}

@Composable
internal fun MavWrappedBanner(onOpen: () -> Unit, onDismiss: () -> Unit) {
    val palette = WrappedChapter.Opening.palette
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(palette.ground),
        verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpen)
                .padding(start = 18.dp, top = 14.dp, bottom = 14.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(WrappedTitle, style = MaterialTheme.typography.titleMedium,
                    color = palette.ink, fontWeight = FontWeight.Bold)
                Text("Így utazott (és várt) az ország", style = MaterialTheme.typography.bodyMedium, color = palette.ink)
            }
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = palette.accent)
        }
        IconButton(onClick = onDismiss, modifier = Modifier.padding(end = 4.dp)) {
            Icon(Icons.Outlined.Close, "MÁV Wrapped banner elrejtése", tint = palette.ink)
        }
    }
}

@Composable
internal fun MavWrappedScreen(onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val offline = OfflineStatus.forced || OfflineStatus.deviceOffline
    var reload by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<MavWrappedSnapshot?>(null) }
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(context, reload, offline) {
        if (snapshot == null) snapshot = MavWrappedStore.local(context)
        ready = true
        if (!offline) {
            MavWrappedStore.refresh(context, snapshot)
            if (snapshot == null || !started) snapshot = MavWrappedStore.local(context) ?: snapshot
        }
    }
    val appColors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalAppColorScheme provides appColors) {
    MaterialTheme(colorScheme = Dark.copy(
        background = WrappedInk, surface = WrappedInk, onBackground = WrappedIce,
        onSurface = WrappedIce, primary = WrappedBlue, onPrimary = WrappedInk,
        surfaceContainer = Color(0xFF253455), onSurfaceVariant = Color(0xFFD8E1FC),
    ), shapes = MaterialTheme.shapes) {
        IntroWindow(onClose) {
            val current = snapshot
            if (current != null) {
                MavWrappedStory(current, onClose, onStarted = { started = true })
            } else {
                Box(Modifier.fillMaxSize().background(WrappedInk).safeDrawingPadding(),
                    contentAlignment = Alignment.Center) {
                    IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd)) {
                        Icon(Icons.Outlined.Close, "MÁV Wrapped bezárása", tint = WrappedIce)
                    }
                    if (!ready) {
                        CircularProgressIndicator(Modifier.semantics { contentDescription = "Az adatok betöltése" })
                    } else {
                        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("A visszatekintés adatai nem tölthetők be.", color = WrappedIce)
                            TextButton(onClick = { ready = false; reload++ }) { Text("Újrapróbálás") }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun MavWrappedStory(snapshot: MavWrappedSnapshot, onClose: () -> Unit, onStarted: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pages = remember(snapshot) {
        WrappedChapter.entries.filter { chapter ->
            when (chapter) {
                WrappedChapter.Archive -> snapshot.archive != null
                else -> !chapter.requiresSales || snapshot.storyFareSales != null
            }
        }
    }
    val pager = rememberPagerState { pages.size }
    val reducedMotion = !ValueAnimator.areAnimatorsEnabled()
    var sources by rememberSaveable { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf(false) }
    val chapter = pages[pager.settledPage.coerceIn(pages.indices)]
    val palette = pages[pager.currentPage.coerceIn(pages.indices)].palette
    val view = LocalView.current
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                val light = palette.ground.luminance() > .5f
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
    }
    LaunchedEffect(pager.currentPage) { if (pager.currentPage > 0) onStarted() }

    fun move(index: Int) {
        if (index !in pages.indices || pager.isScrollInProgress) return
        if (index > 0) onStarted()
        scope.launch {
            if (reducedMotion) pager.scrollToPage(index)
            else pager.animateScrollToPage(index, animationSpec = tween(360, easing = AppMotion.Arrival))
        }
    }

    fun share() {
        if (sharing || pager.isScrollInProgress) return
        sharing = true
        scope.launch {
            try {
                shareWrappedImage(context, snapshot, chapter)
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                shareError = true
            } finally {
                sharing = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(palette.ground), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxWidth().safeDrawingPadding()) {
            WrappedProgress(pager.currentPage, pages.size, palette.ink, onClose)
            HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), key = { pages[it].name }) { index ->
                val item = pages[index]
                val reveal = remember(item, reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
                LaunchedEffect(pager.settledPage, reducedMotion) {
                    if (reducedMotion) reveal.snapTo(1f)
                    else if (pager.settledPage == index) {
                        reveal.animateTo(1f, tween(if (item == WrappedChapter.Opening) 1250 else 820,
                            easing = AppMotion.Arrival))
                    } else reveal.snapTo(0f)
                }
                CompositionLocalProvider(LocalWrappedPalette provides item.palette) {
                    WrappedPage(item, snapshot, { reveal.value }, sway = {
                        if (reducedMotion) 0f else (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                    })
                }
            }
            WrappedControls(
                chapter, enabled = !pager.isScrollInProgress, sharing = sharing,
                onPrevious = { move(pager.settledPage - 1) },
                onNext = { if (chapter == WrappedChapter.Finale) share() else move(pager.settledPage + 1) },
                onShare = ::share, onSources = { sources = true }, onReplay = { move(0) },
            )
        }
        if (shareError) {
            Snackbar(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp),
                dismissAction = { TextButton(onClick = { shareError = false }) { Text("Bezárás") } }) {
                Text("A kép megosztása nem sikerült.")
            }
        }
    }
    if (sources) WrappedSources(snapshot, chapter) { sources = false }
}

@Composable
private fun WrappedProgress(index: Int, count: Int, ink: Color, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 630.dp).fillMaxWidth().padding(start = 18.dp, end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).semantics {
                    contentDescription = "${index + 1}. rész, összesen $count"
                    progressBarRangeInfo = ProgressBarRangeInfo(index + 1f, 0f..count.toFloat())
                },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                repeat(count) { step ->
                    val opacity = when {
                        step == index -> 1f
                        step < index -> .58f
                        else -> .24f
                    }
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(ink.copy(alpha = opacity)))
                }
            }
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "MÁV Wrapped bezárása", tint = ink) }
        }
    }
}

@Composable
private fun WrappedControls(
    chapter: WrappedChapter,
    enabled: Boolean,
    sharing: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShare: () -> Unit,
    onSources: () -> Unit,
    onReplay: () -> Unit,
) {
    val palette = chapter.palette
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.widthIn(max = 630.dp).fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (chapter != WrappedChapter.Opening) {
                IconButton(enabled = enabled, onClick = onPrevious) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Előző rész", tint = palette.ink)
                }
            }
            IconButton(enabled = enabled, onClick = onSources) {
                Icon(Icons.Outlined.Info, "Adatok és források", tint = palette.ink)
            }
            if (chapter == WrappedChapter.Finale) {
                IconButton(enabled = enabled, onClick = onReplay) {
                    Icon(Icons.Outlined.Replay, "Újra az elejétől", tint = palette.ink)
                }
            } else if (chapter.shareable) {
                IconButton(enabled = enabled && !sharing, onClick = onShare) {
                    Icon(Icons.Outlined.Share, "Rész megosztása képként", tint = palette.ink)
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onNext, enabled = enabled && (chapter != WrappedChapter.Finale || !sharing),
                modifier = Modifier.heightIn(min = 50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent,
                    disabledContainerColor = palette.accent, disabledContentColor = palette.onAccent),
            ) {
                Text(when (chapter) {
                    WrappedChapter.Opening -> "Beszállás"
                    WrappedChapter.Finale -> "Megosztás"
                    else -> "Tovább"
                }, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Icon(if (chapter == WrappedChapter.Finale) Icons.Outlined.Share else Icons.AutoMirrored.Outlined.ArrowForward,
                    null, Modifier.size(19.dp))
            }
        }
    }
}

@Composable
private fun WrappedPage(chapter: WrappedChapter, snapshot: MavWrappedSnapshot, reveal: () -> Float, sway: () -> Float) {
    val palette = LocalWrappedPalette.current
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.ground), contentAlignment = Alignment.TopCenter) {
        val pageHeight = maxHeight
        val short = pageHeight < 515.dp
        Column(
            Modifier.widthIn(max = 590.dp).fillMaxWidth().graphicsLayer {
                val distance = sway()
                scaleX = 1f - .04f * abs(distance)
                scaleY = scaleX
                translationX = 29.dp.toPx() * distance
            }.verticalScroll(rememberScrollState())
                .heightIn(min = pageHeight).padding(horizontal = 23.dp, vertical = if (short) 10.dp else 22.dp),
            verticalArrangement = Arrangement.spacedBy(if (short) 10.dp else 19.dp, Alignment.CenterVertically),
        ) {
            when (chapter) {
                WrappedChapter.Opening -> WrappedOpening(snapshot, reveal, pageHeight)
                WrappedChapter.Rail -> WrappedRail(snapshot, reveal)
                WrappedChapter.Calendar -> WrappedCalendar(snapshot, reveal)
                WrappedChapter.Delays -> WrappedDelays(snapshot, reveal)
                WrappedChapter.DelayYears -> WrappedDelayYears(snapshot, reveal)
                WrappedChapter.LineAwards -> WrappedLineAwards(snapshot, reveal)
                WrappedChapter.TrainAwards -> WrappedTrainAwards(snapshot, reveal)
                WrappedChapter.Archive -> snapshot.archive?.let { WrappedArchivePage(it, reveal) }
                WrappedChapter.Hev -> WrappedHev(snapshot, reveal)
                WrappedChapter.Coach -> WrappedCoach(snapshot, reveal)
                WrappedChapter.CoachSplit -> WrappedCoachSplit(snapshot, reveal)
                WrappedChapter.CoachLate -> WrappedCoachLate(snapshot, reveal)
                WrappedChapter.Passes -> snapshot.storyFareSales?.let {
                    WrappedPasses(it, snapshot.salesEstimated, reveal)
                    WrappedLine(WrappedQuips.passes(snapshot, it))
                    WrappedPeriod(snapshot.salesPeriod)
                }
                WrappedChapter.Tickets -> snapshot.storyFareSales?.let {
                    WrappedTickets(it, snapshot.salesEstimated, reveal)
                    WrappedLine(WrappedQuips.reservations(it))
                    WrappedPeriod(snapshot.salesPeriod)
                }
                WrappedChapter.FareValue -> snapshot.storyFareSales?.let {
                    WrappedFareValue(it, reveal)
                    WrappedPeriod(snapshot.salesPeriod)
                }
                WrappedChapter.Finale -> WrappedFinale(snapshot, reveal)
            }
        }
    }
}

@Composable
private fun WrappedHeadline(text: String) {
    Text(text, Modifier.semantics { heading() }, color = LocalWrappedPalette.current.ink,
        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
}

@Composable
private fun WrappedLine(text: String, color: Color = LocalWrappedPalette.current.ink) {
    Text(text, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun WrappedPeriod(text: String) {
    Text(text, color = LocalWrappedPalette.current.ink, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun WrappedDisplayText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalWrappedPalette.current.ink,
    ceiling: Int = 132,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val length = text.count { !it.isWhitespace() }.coerceAtLeast(4)
        val maxSize = (maxWidth.value / (length * .53f + .12f)).coerceIn(38f, ceiling.toFloat())
        // Display inscriptions fit their canvas. Explanations and controls use the system text scale.
        val inscription = with(LocalDensity.current) { maxSize.dp.toSp() }
        Text(text, modifier, style = MaterialTheme.typography.displayLarge,
            fontFamily = WrappedDisplay, fontSize = inscription, lineHeight = inscription * .94f,
            letterSpacing = (-1).sp, color = color)
    }
}

@Composable
private fun WrappedOpening(snapshot: MavWrappedSnapshot, reveal: () -> Float, pageHeight: Dp) {
    val palette = LocalWrappedPalette.current
    Column(Modifier.clearAndSetSemantics { heading(); contentDescription = WrappedTitle }) {
        WrappedDisplayText("MÁV", Modifier.graphicsLayer {
            translationX = -28.dp.toPx() * (1f - reveal())
            rotationZ = -4f * (1f - reveal())
        }, color = palette.accent)
        WrappedDisplayText("Wrapped", Modifier.graphicsLayer {
            translationX = 24.dp.toPx() * (1f - reveal())
            rotationZ = 3f * (1f - reveal())
        }, ceiling = 112)
    }
    WrappedVehicleScene(R.drawable.footer_flirt,
        Modifier.fillMaxWidth().height((pageHeight * .36f).coerceIn(128.dp, 280.dp)), reveal, train = true)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            WrappedLine("Így utazott (és várt) az ország")
            if (snapshot.archive?.estimated == true || snapshot.salesEstimated) WrappedPeriod("2026 · év végi becsléssel")
            else WrappedPeriod(snapshot.period)
        }
        Text("2026", color = palette.accent, style = MaterialTheme.typography.displaySmall,
            fontFamily = WrappedDisplay, modifier = Modifier.clearAndSetSemantics {})
    }
}

@Composable
private fun WrappedVehicleScene(resource: Int, modifier: Modifier, reveal: () -> Float, train: Boolean) {
    val palette = LocalWrappedPalette.current
    BoxWithConstraints(modifier.clipToBounds()) {
        val width = maxWidth
        val height = maxHeight
        val vehicleWidth = width * if (train) .98f else .62f
        val slope = if (train) .53f else .29f
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val start = Offset(-w * .10f, h * (.91f + slope * .10f))
            val finish = Offset(w * 1.10f, h * (.91f - slope * 1.10f))
            drawLine(palette.accent, start, finish, h * .11f)
            if (train) {
                drawLine(palette.ink, start - Offset(0f, h * .17f), finish - Offset(0f, h * .17f), 1.5.dp.toPx())
                drawLine(palette.ink.copy(alpha = .46f), start + Offset(0f, h * .18f),
                    finish + Offset(0f, h * .18f), 1.5.dp.toPx())
            } else {
                repeat(6) { index ->
                    val point = start + (finish - start) * ((index + .2f) / 6f)
                    drawLine(palette.ground, point, point + Offset(w * .045f, -h * .013f), 2.dp.toPx())
                }
            }
        }
        Image(
            painterResource(resource), null,
            Modifier.width(vehicleWidth).align(Alignment.TopStart).graphicsLayer {
                val rise = height.toPx() * slope / width.toPx()
                val end = width.toPx() * if (train) .015f else .34f
                val start = -vehicleWidth.toPx()
                val x = start + (end - start) * (.17f + .83f * reveal())
                translationX = x
                translationY = height.toPx() * .86f - (x + size.width * .5f) * rise - size.height
                rotationZ = -atan2(rise, 1f) * (180f / Math.PI.toFloat())
            },
            contentScale = ContentScale.FillWidth,
        )
    }
}

@Composable
private fun WrappedRail(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    Column {
        val count = (snapshot.railTrips * (.70f + .30f * reveal())).roundToInt()
        WrappedDisplayText(wrappedNumber(count), Modifier.clearAndSetSemantics {
            heading(); contentDescription = "${wrappedNumber(snapshot.railTrips)} vonat közlekedett"
        }, color = palette.accent)
        WrappedLine(WrappedChapter.Rail.title)
    }
    val onTime = snapshot.railRate.roundToInt()
    val late = Color(0xFFFFA18E)
    Canvas(Modifier.fillMaxWidth().height(170.dp).clearAndSetSemantics {
        contentDescription = "Kerekítve 100 vonatból $onTime pontos és ${100 - onTime} késik"
    }) {
        val dx = size.width / 10f
        val dy = size.height / 10f
        repeat(100) { index ->
            val stage = (reveal() * 1.45f - index * .004f).coerceIn(0f, 1f)
            val color = if (index < onTime) palette.accent else late
            drawRect(color.copy(alpha = .28f + .72f * stage),
                Offset(index % 10 * dx + dx * .20f * (1f - stage), index / 10 * dy),
                Size(dx * (.35f + .44f * stage), dy * .64f))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("${wrappedPercent(snapshot.railRate)} pontos", Modifier.weight(1f), color = palette.accent,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("${wrappedPercent(100 - snapshot.railRate)} késett", Modifier.weight(1f), color = late,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
    WrappedPeriod(WrappedQuips.railPerDay(snapshot))
}

@Composable
private fun WrappedCalendar(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    WrappedHeadline(WrappedChapter.Calendar.title)
    val best = snapshot.railBestMonth
    val worst = snapshot.railWorstMonth
    Canvas(Modifier.fillMaxWidth().height(185.dp).clearAndSetSemantics {
        contentDescription = snapshot.months.joinToString { "${it.name} ${wrappedPercent(it.railRate)}" }
    }) {
        val gap = size.width / snapshot.months.size
        val axis = size.height * .95f
        snapshot.months.forEachIndexed { index, month ->
            val barHeight = axis * (month.railRate / 100).toFloat() *
                (.32f + .68f * (reveal() * 1.33f - index * .034f).coerceIn(0f, 1f))
            val tone = when (month) {
                best -> palette.accent
                worst -> palette.ink
                else -> palette.ink.copy(alpha = .25f)
            }
            drawRect(tone, Offset(gap * index, axis - barHeight), Size(gap * .76f, barHeight))
        }
        drawLine(palette.ink, Offset(0f, axis), Offset(size.width, axis), 1.5.dp.toPx())
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        WrappedCalendarExtreme(best, "Csúcsforma", palette.accent, Modifier.weight(1f), reveal)
        WrappedCalendarExtreme(worst, "Mélypont", palette.ink, Modifier.weight(1f), reveal)
    }
}

@Composable
private fun WrappedCalendarExtreme(month: WrappedMonth, label: String, color: Color, modifier: Modifier, reveal: () -> Float) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("$label · ${month.name}", style = MaterialTheme.typography.bodyMedium, color = color)
        Text(wrappedPercent(month.railRate), Modifier.graphicsLayer {
            val stage = ((reveal() - .28f) / .72f).coerceIn(0f, 1f)
            scaleX = .85f + .15f * stage
            scaleY = scaleX
        }, fontFamily = WrappedDisplay,
            style = MaterialTheme.typography.displaySmall, color = color)
    }
}

@Composable
private fun WrappedDelays(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    WrappedHeadline(WrappedChapter.Delays.title)
    val lateBands = snapshot.railBands.drop(1)
    val maximum = lateBands.max().coerceAtLeast(1)
    lateBands.forEachIndexed { index, count ->
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(wrappedDelayBands[index + 1], color = palette.ink, style = MaterialTheme.typography.bodyLarge)
                Text(wrappedNumber(count), color = palette.ink, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black)
            }
            Canvas(Modifier.fillMaxWidth().height(if (index == 0) 27.dp else 13.dp)) {
                val stage = (reveal() * 1.25f - index * .06f).coerceIn(0f, 1f)
                drawRect(palette.accent.copy(alpha = if (index == 0) 1f else .73f),
                    size = Size(size.width * count / maximum * (.20f + .80f * stage), size.height))
            }
        }
    }
    WrappedPeriod(WrappedQuips.overTwoHours(snapshot))
}

@Composable
private fun WrappedDelayYears(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    val observations = snapshot.observations
    Column {
        WrappedDisplayText(wrappedNumber(observations.delayYears * (.45 + .55 * reveal()), 2),
            Modifier.clearAndSetSemantics {
                heading(); contentDescription = "${wrappedNumber(observations.delayYears, 2)} év késés"
            }, ceiling = 160)
        WrappedLine(WrappedChapter.DelayYears.title)
    }
    val totalYears = maxOf(7, kotlin.math.ceil(observations.delayYears).toInt())
    Box(Modifier.fillMaxWidth().height(128.dp).clipToBounds()) {
        Canvas(Modifier.matchParentSize()) {
            val x = size.width / totalYears
            val fill = (observations.delayYears / totalYears * reveal()).toFloat().coerceIn(0f, 1f)
            drawRect(palette.ink.copy(alpha = .18f), Offset(0f, size.height * .22f),
                Size(size.width, size.height * .56f))
            clipRect(right = size.width * fill) {
                drawRect(palette.ink, Offset(0f, size.height * .22f), Size(size.width, size.height * .56f))
            }
            for (step in 1 until totalYears) {
                drawLine(palette.ground, Offset(x * step, size.height * .22f),
                    Offset(x * step, size.height * .78f), 2.dp.toPx())
            }
            drawLine(palette.ink, Offset(0f, size.height * .13f), Offset(0f, size.height * .87f), 2.dp.toPx())
        }
        Text("0", Modifier.align(Alignment.BottomStart), color = palette.ink, style = MaterialTheme.typography.bodySmall)
        Text("$totalYears év", Modifier.align(Alignment.BottomEnd), color = palette.ink, style = MaterialTheme.typography.bodySmall)
    }
    WrappedLine("${wrappedNumber(observations.delayMinutes)} perc. A csatlakozás már elment.")
    WrappedPeriod(WrappedQuips.balaton(snapshot))
    WrappedPeriod("Utolsó mért nap · ${wrappedDate(observations.observedThrough)}")
}

@Composable
private fun WrappedArchivePage(archive: WrappedArchive, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    WrappedHeadline(WrappedChapter.Archive.title)
    Column {
        WrappedDisplayText("≈ ${wrappedPercent(archive.late15Rate, 1)}", Modifier.graphicsLayer {
            translationX = 28.dp.toPx() * (1f - reveal())
        }, color = palette.accent)
        WrappedLine("legalább 15 perc késés a vasúti megállásoknál")
    }
    Canvas(Modifier.fillMaxWidth().height(100.dp)) {
        val columnWidth = size.width / 25
        val rowHeight = size.height / 4
        val highlighted = (archive.late15Rate * reveal()).roundToInt()
        repeat(100) { index ->
            drawRect(
                if (index < highlighted) palette.accent else palette.ink.copy(alpha = .17f),
                Offset(columnWidth * (index % 25), rowHeight * (index / 25)),
                Size(columnWidth * .72f, rowHeight * .74f),
            )
        }
    }
    WrappedLine(WrappedQuips.archive(archive))
    WrappedPeriod("Kb. ${wrappedNumber(archive.late15Stops / 1_000.0)} ezer ilyen megállás")
    WrappedPeriod(if (archive.estimated) "${archive.period} · becslés" else archive.period)
}

@Composable
private fun WrappedLineAwards(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    WrappedHeadline(WrappedChapter.LineAwards.title)
    WrappedAward("A dobogó teteje", "${snapshot.bestLine.code} · ${snapshot.bestLine.name}", snapshot.bestLine.rate, reveal)
    WrappedAward("A dobogó alja", "${snapshot.worstLine.code} · ${snapshot.worstLine.name}", snapshot.worstLine.rate, reveal, second = true)
    WrappedPeriod(WrappedQuips.worstLine(snapshot))
}

@Composable
private fun WrappedTrainAwards(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    WrappedHeadline(WrappedChapter.TrainAwards.title)
    val stats = snapshot.observations
    listOf("Az év éltanulója" to stats.bestTrain, "Az év évismétlője" to stats.worstTrain).forEachIndexed { index, (rank, train) ->
        WrappedAward(rank, train.label, train.rate, reveal, detail = "${train.punctual}/${train.arrivals} pontos érkezés", second = index == 1)
    }
    WrappedPeriod(WrappedQuips.worstTrain(snapshot))
}

@Composable
private fun WrappedAward(
    rank: String, label: String, percent: Double, reveal: () -> Float,
    detail: String? = null, second: Boolean = false,
) {
    val palette = LocalWrappedPalette.current
    Column(
        Modifier.fillMaxWidth().graphicsLayer {
            val stage = if (second) ((reveal() - .22f) / .78f).coerceIn(0f, 1f) else reveal()
            translationX = (if (second) -26.dp else 26.dp).toPx() * (1f - stage)
        }
            .clip(MaterialTheme.shapes.extraSmall).background(palette.accent).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(rank, color = palette.onAccent, style = MaterialTheme.typography.labelLarge)
        Text(wrappedPercent(percent, if (detail == null) 2 else 1), color = palette.onAccent,
            style = MaterialTheme.typography.displayMedium, fontFamily = WrappedDisplay)
        Text(label, color = palette.onAccent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
        if (detail != null) Text(detail, color = palette.onAccent, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun WrappedHev(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    Column {
        WrappedDisplayText(wrappedPercent(snapshot.hevRate), Modifier.semantics { heading() })
        WrappedLine(WrappedChapter.Hev.title)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(107.dp)) {
        val width = maxWidth
        Canvas(Modifier.matchParentSize()) {
            val start = Offset(size.width * .125f, size.height * .88f)
            val end = Offset(size.width * .875f, start.y)
            drawLine(palette.accent.copy(alpha = .36f), start, end, 3.dp.toPx())
            drawLine(palette.accent, start, start + (end - start) * reveal(), 3.dp.toPx())
            repeat(4) { stop ->
                val point = start + (end - start) * (stop / 3f)
                drawCircle(palette.accent, 7.dp.toPx(), point)
                drawCircle(palette.ground, 3.dp.toPx(), point)
            }
        }
        Icon(painterResource(R.drawable.ic_mode_hev), null,
            Modifier.size(57.dp).align(Alignment.TopStart).graphicsLayer {
                translationX = width.toPx() * (.125f + .75f * reveal()) - size.width / 2f
                translationY = 22.dp.toPx()
            }, tint = palette.ink)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        snapshot.hevLines.forEachIndexed { index, (line, rate) ->
            Column(Modifier.weight(1f).graphicsLayer {
                val stage = (reveal() * 1.28f - index * .065f).coerceIn(0f, 1f)
                alpha = .60f + .40f * stage
                translationY = 18.dp.toPx() * (1f - stage)
            }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(line, color = palette.ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                Text(wrappedPercent(rate), color = palette.ink, style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold)
            }
        }
    }
    WrappedLine("${wrappedNumber(snapshot.hevTrips)} menet")
    WrappedPeriod(WrappedQuips.hev(snapshot))
}

@Composable
private fun WrappedCoach(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    Column {
        WrappedDisplayText(wrappedNumber(snapshot.coachTrips / 1_000_000.0, 1),
            Modifier.clearAndSetSemantics { heading(); contentDescription = "${wrappedNumber(snapshot.coachTrips)} buszjárat" })
        WrappedLine(WrappedChapter.Coach.title)
    }
    WrappedVehicleScene(R.drawable.footer_inovell, Modifier.fillMaxWidth().height(162.dp), reveal, train = false)
    WrappedLine("${wrappedPercent(snapshot.coachRate)} pontos járat")
    WrappedPeriod(WrappedQuips.coachPerMinute(snapshot))
}

@Composable
private fun WrappedCoachSplit(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    WrappedHeadline(WrappedChapter.CoachSplit.title)
    WrappedLine("Pontos járatok aránya")
    WrappedCoachLane("Regionális és országos", snapshot.coachRegionalRate, reveal)
    WrappedCoachLane("Agglomerációs", snapshot.coachSuburbanRate, { (reveal() * 1.2f - .20f).coerceIn(0f, 1f) })
}

@Composable
private fun WrappedCoachLane(label: String, rate: Double, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = palette.ink, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            Text(wrappedPercent(rate), color = palette.accent, style = MaterialTheme.typography.displaySmall,
                fontFamily = WrappedDisplay)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(58.dp)) {
            val width = maxWidth
            val fraction = (rate / 100).toFloat().coerceIn(0f, 1f)
            Canvas(Modifier.matchParentSize()) {
                val y = size.height * .84f
                drawLine(palette.ink.copy(alpha = .22f), Offset(0f, y), Offset(size.width, y), 5.dp.toPx())
                drawLine(palette.accent, Offset(0f, y), Offset(size.width * fraction * reveal(), y), 5.dp.toPx())
            }
            Image(painterResource(R.drawable.footer_econell), null,
                Modifier.width(102.dp).height(37.dp).align(Alignment.TopStart).graphicsLayer {
                    translationX = (width.toPx() * fraction * reveal() - size.width).coerceAtLeast(0f)
                    translationY = 12.dp.toPx()
                }, contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun WrappedCoachLate(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    val peak = snapshot.coachWorstMonth
    val maximum = peak.coachLateRate.coerceAtLeast(.01)
    Column {
        WrappedDisplayText(wrappedNumber(snapshot.coachLate20), Modifier.semantics { heading() }, color = palette.accent)
        WrappedLine(WrappedChapter.CoachLate.title)
    }
    Canvas(Modifier.fillMaxWidth().height(158.dp).clearAndSetSemantics {
        contentDescription = snapshot.months.joinToString { "${it.name} ${wrappedPercent(it.coachLateRate)}" }
    }) {
        val spacing = size.width / snapshot.months.size
        snapshot.months.forEachIndexed { index, month ->
            val stage = (reveal() * 1.35f - index * .035f).coerceIn(0f, 1f)
            val bar = size.height * (month.coachLateRate / maximum).toFloat() * (.18f + .82f * stage)
            drawRect(if (month == peak) palette.accent else palette.ink.copy(alpha = .42f),
                Offset(index * spacing, size.height - bar), Size(spacing * .73f, bar))
        }
    }
    WrappedLine("A leghúzósabb hónap · ${peak.name} · ${wrappedPercent(peak.coachLateRate)}")
    WrappedPeriod(WrappedQuips.coachLatePerDay(snapshot))
}

@Composable
private fun WrappedPasses(sales: WrappedFareSales, estimated: Boolean, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    Column {
        WrappedDisplayText(
            if (estimated) "≈ ${wrappedNumber(sales.passes / 1_000_000.0 * (.65 + .35 * reveal()), 1)}"
            else wrappedNumber((sales.passes * (.65f + .35f * reveal())).roundToInt()),
            Modifier.clearAndSetSemantics {
                heading()
                contentDescription = "${wrappedCount(sales.passes, estimated)} ország- és megyebérlet fogyott"
            },
            color = palette.accent,
        )
        WrappedLine(if (estimated) "millió ${WrappedChapter.Passes.title}" else WrappedChapter.Passes.title)
    }
    val share = sales.countryPasses / sales.passes.coerceAtLeast(1).toFloat()
    Canvas(Modifier.fillMaxWidth().height(62.dp)) {
        val split = size.width * share
        val exposed = size.width * reveal()
        clipRect(right = exposed) {
            drawRect(palette.accent, size = Size(split, size.height))
            drawRect(palette.ink, Offset(split, 0f), Size(size.width - split, size.height))
        }
        drawCircle(palette.ground, 7.dp.toPx(), Offset(split, 0f))
        drawCircle(palette.ground, 7.dp.toPx(), Offset(split, size.height))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        WrappedFareFigure("Országbérlet", wrappedCount(sales.countryPasses, estimated), Modifier.weight(1f), palette.accent)
        WrappedFareFigure("Megyebérlet", wrappedCount(sales.countyPasses, estimated), Modifier.weight(1f), palette.ink)
    }
}

@Composable
private fun WrappedTickets(sales: WrappedFareSales, estimated: Boolean, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    WrappedHeadline(WrappedChapter.Tickets.title)
    listOf("Vasúti helyjegy" to sales.railReservations, "Megye24" to sales.countyDayTickets,
        "Magyarország24" to sales.countryDayTickets).forEachIndexed { index, (label, count) ->
        Box(
            Modifier.fillMaxWidth().graphicsLayer {
                val stage = (reveal() * 1.32f - index * .15f).coerceIn(0f, 1f)
                translationX = (if (index % 2 == 0) 24.dp else -24.dp).toPx() * (1f - stage)
            },
        ) {
            val background = if (index == 0) palette.accent else WrappedIce
            Canvas(Modifier.matchParentSize()) {
                drawRect(background)
                drawCircle(palette.ground, 6.dp.toPx(), Offset(0f, size.height / 2f))
                drawCircle(palette.ground, 6.dp.toPx(), Offset(size.width, size.height / 2f))
            }
            WrappedFareFigure(label, wrappedCount(count, estimated), Modifier.fillMaxWidth().padding(15.dp), palette.onAccent)
        }
    }
}

@Composable
private fun WrappedFareValue(sales: WrappedFareSales, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    WrappedHeadline(WrappedChapter.FareValue.title)
    Column {
        WrappedDisplayText(wrappedBillions(sales.dayTicketListValue), Modifier.graphicsLayer {
            val stage = .86f + .14f * reveal()
            scaleX = stage
            scaleY = stage
        }, color = palette.accent, ceiling = 148)
        WrappedLine("milliárd Ft · napijegyek listaáron")
    }
    WrappedPeriod(WrappedQuips.langos(sales))
    HorizontalDivider(color = palette.ink.copy(alpha = .46f))
    WrappedLine("Bérletek · két becslés, mert az árat a kedvezmény dönti el")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        WrappedFareFigure("Mind kedvezményes", "${wrappedBillions(sales.reducedPassListValue)} Mrd Ft",
            Modifier.weight(1f), palette.ink)
        WrappedFareFigure("Mind teljes árú", "${wrappedBillions(sales.fullPassListValue)} Mrd Ft",
            Modifier.weight(1f), palette.accent)
    }
}

@Composable
private fun WrappedFareFigure(label: String, value: String, modifier: Modifier, color: Color) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = color, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        Text(value, color = color, style = MaterialTheme.typography.headlineMedium, fontFamily = WrappedDisplay)
    }
}

/** The closing overview: the story's headline figures as a mosaic of its own colour fields, ready to share. */
@Composable
private fun WrappedFinale(snapshot: MavWrappedSnapshot, reveal: () -> Float) {
    val palette = LocalWrappedPalette.current
    Column {
        WrappedDisplayText("Végállomás", Modifier.semantics { heading() }, color = palette.accent, ceiling = 96)
        WrappedLine("Köszi, hogy végigülted. Átszállás nincs.")
    }
    val tiles = snapshot.overviewTiles()
    val rows = buildList<MutableList<Pair<Int, WrappedOverviewTile>>> {
        tiles.forEachIndexed { index, tile ->
            val last = lastOrNull()
            if (!tile.wide && last != null && last.size == 1 && !last[0].second.wide) last += index to tile
            else add(mutableListOf(index to tile))
        }
    }
    // Measure the width once here: rows use intrinsic heights, which SubcomposeLayout (BoxWithConstraints) cannot answer.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val full = maxWidth
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
            rows.forEach { row ->
                val tileWidth = (full - gap * (row.size - 1)) / row.size
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { (index, tile) ->
                        WrappedOverviewCell(tile, index, tileWidth - 24.dp, reveal, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
    WrappedPeriod(snapshot.overviewPeriod)
}

@Composable
private fun WrappedOverviewCell(tile: WrappedOverviewTile, index: Int, inner: Dp, reveal: () -> Float, modifier: Modifier) {
    Column(
        modifier.graphicsLayer {
            val stage = (reveal() * 1.4f - index * .09f).coerceIn(0f, 1f)
            alpha = .35f + .65f * stage
            translationY = 16.dp.toPx() * (1f - stage)
            scaleX = .96f + .04f * stage
            scaleY = scaleX
        }.clip(MaterialTheme.shapes.extraSmall).background(tile.ground).padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        val length = tile.value.count { !it.isWhitespace() }.coerceAtLeast(4)
        val size = (inner.value / (length * .53f + .12f)).coerceIn(22f, if (tile.wide) 48f else 32f)
        val type = with(LocalDensity.current) { size.dp.toSp() }
        Text(tile.value, color = tile.ink, fontFamily = WrappedDisplay, fontSize = type, lineHeight = type * .94f,
            letterSpacing = (-.5).sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(4.dp))
        Text(tile.caption, color = tile.ink, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
