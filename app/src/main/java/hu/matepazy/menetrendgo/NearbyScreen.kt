package hu.matepazy.menetrendgo

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import android.location.Location
import android.location.LocationListener
import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.os.Handler
import android.os.Looper
import android.webkit.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import org.json.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun NearbyScreen(vm: AppState) =
    TransportMap(vm,null,null,routeOnly=false)

@Composable fun JourneyMapScreen(vm: AppState, journey: Journey, back: () -> Unit) =
    TransportMap(vm,journey,null,routeOnly=true,back=back)

@Composable fun VehicleMapScreen(vm: AppState, tripId: String, back: () -> Unit) =
    TransportMap(vm,null,tripId,routeOnly=true,back=back)

/** Shared map renderer. A route screen never requests the user's location or loads unrelated markers. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun TransportMap(vm: AppState, journey: Journey?, focusedId: String?, routeOnly: Boolean, back: () -> Unit={}) {
    // Map tiles and live vehicles always come from the network, so Offline mód never creates a map at all.
    if (OfflineStatus.forced) { OfflineMapPlaceholder(routeOnly, back); return }
    var selectedVehicle by vm::mapVehicle
    // The selection clears as soon as the sheet heads away; the last vehicle fills it until hidden.
    var sheetVehicle by remember { mutableStateOf(selectedVehicle) }
    LaunchedEffect(selectedVehicle) { selectedVehicle?.let { sheetVehicle=it } }
    // The vehicle sheet rests at half height over a live, pannable map.
    // Counts departures of the sheet, so the camera flies back the moment one begins.
    var leaving by remember {mutableIntStateOf(0)}
    MapSheetScaffold(open=selectedVehicle!=null,onDismissRequest={selectedVehicle=null},restingFraction=.5f,
        onLeaving={leaving++},
        sheetContent={_ -> (selectedVehicle ?: sheetVehicle)?.let {selected ->
            val live=vm.vehicles.firstOrNull {it.id==selected.id} ?: selected
            MapVehicleSheetContent(vm,live) {selectedVehicle=null}
        }}) {sheetHeight,liveSheetHeight -> TransportMapContent(vm,journey,focusedId,routeOnly,back,sheetHeight,liveSheetHeight,leaving)}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun TransportMapContent(vm: AppState, journey: Journey?, focusedId: String?, routeOnly: Boolean, back: () -> Unit, sheetHeight: androidx.compose.ui.unit.Dp, liveSheetHeight: () -> androidx.compose.ui.unit.Dp, leaving: Int) {
    val context=LocalContext.current
    val tracking by JourneyTracking.state.collectAsStateWithLifecycle()
    // While the vehicle sheet rests, map attribution, status and camera fits keep clear of it.
    val bottomInset=maxOf(LocalBottomOverlayInset.current,sheetHeight).value
    val topInset=WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val mapColors=MaterialTheme.colorScheme
    val groundColor=mapColors.background.toArgb()
    val mapTheme = listOf(groundColor,mapColors.surface.toArgb(),mapColors.onSurface.toArgb(),mapColors.primary.toArgb())
    val googleMap = vm.effectiveMapType.usesGoogleMaps
    var mapSurface by remember(googleMap) {mutableStateOf<TransportMapSurface?>(null)}
    var ready by remember(googleMap) {mutableStateOf(false)}
    LaunchedEffect(ready,mapTheme) { if(ready) mapSurface?.call("setAppTheme",*mapTheme.toTypedArray()) }
    var center by remember {mutableStateOf<Pair<Double,Double>?>(null)}
    var locationMessage by remember {mutableStateOf<String?>(null)}
    var locationVisible by remember {mutableStateOf(false)}
    var recenter by remember {mutableStateOf(false)}
    var hasCentered by remember(googleMap) {mutableStateOf(false)}
    var allowed by remember {mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED)}
    var preciseAllowed by remember {mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)}
    // Android 12+ requires both permissions in the same request to offer precise location.
    val locationPermissions=remember {arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)}
    val manager=remember {context.getSystemService(LocationManager::class.java)}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle,vm.mapRefreshSeconds) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(true) {
                vm.refreshVehicles()
                delay(vm.mapRefreshSeconds * 1_000L)
            }
        }
    }
    val snackbars=remember {SnackbarHostState()}
    val scope=rememberCoroutineScope()
    var selectedVehicle by vm::mapVehicle
    // On the live map a selected vehicle is isolated, with its complete trip drawn and fitted.
    val focusId=selectedVehicle?.id?.takeIf {!routeOnly}
    val onSelect by rememberUpdatedState<(Vehicle) -> Unit>({ vehicle -> vm.selectMapVehicle(vehicle) })
    var mapTypesOpen by rememberSaveable {mutableStateOf(false)}
    var searchQuery by rememberSaveable {mutableStateOf("")}
    var searchVehicleId by rememberSaveable {mutableStateOf<String?>(null)}
    var searchVehicleName by rememberSaveable {mutableStateOf<String?>(null)}
    var searchFocused by rememberSaveable {mutableStateOf(false)}
    var stopViewport by remember {mutableStateOf<Triple<Double,Double,Int>?>(null)}
    var mapStops by remember {mutableStateOf<List<Station>>(emptyList())}
    var selectedStop by remember {mutableStateOf<Station?>(null)}
    val currentStops by rememberUpdatedState(mapStops)
    val stopClient = TransitRepository.shared
    val stopsEnabled = vm.showMapStops && !routeOnly
    LaunchedEffect(ready,stopsEnabled) {
        if(ready) mapSurface?.call("setStopsEnabled",stopsEnabled)
        if(!stopsEnabled) {mapStops=emptyList();selectedStop=null}
    }
    LaunchedEffect(stopViewport,stopsEnabled,vm.vehicleUpdated) {
        val viewport=stopViewport
        if(!stopsEnabled || viewport==null) {mapStops=emptyList();return@LaunchedEffect}
        kotlinx.coroutines.delay(350)
        try {mapStops=stopClient.nearbyStops(viewport.first,viewport.second,viewport.third)}
        catch(e: kotlinx.coroutines.CancellationException) {throw e}
        catch(e: Exception) {ErrorLog.error("Térkép megállói", e);mapStops=emptyList();snackbars.showSnackbar("A megállók nem tölthetők be. Frissítsd a térképet az újrapróbáláshoz.")}
    }
    LaunchedEffect(ready,mapStops,stopsEnabled) {
        if(ready) mapSurface?.call("updateStops",JSONArray(if(stopsEnabled) mapStops.map {it.json()} else emptyList<JSONObject>()))
    }
    val allVehicles=remember(vm.vehicles,routeOnly,vm.vehicleFilters) {
        if(routeOnly) vm.vehicles else mapLayerVehicles(vm.vehicles,vm.vehicleFilters)
    }
    val stationSearch=remember(context,stopClient) {StationSearch(context,stopClient::stations,stopClient::offlineStations)}
    val visibleVehicles=remember(routeOnly,journey,focusedId,allVehicles,vm.vehicleUpdated,searchVehicleId,focusId) {
        when {
            focusId!=null -> vm.vehicles.filter {it.id==focusId}.ifEmpty {listOfNotNull(selectedVehicle)}
            routeOnly && focusedId!=null -> vehicleForTrip(vm.vehicles,focusedId)
            routeOnly && journey!=null -> routeVehicles(journey,vm.vehicles,System.currentTimeMillis())
            routeOnly -> emptyList()
            else -> mapSearchVehicles(allVehicles,searchVehicleId)
        }
    }
    val currentVehicles by rememberUpdatedState(visibleVehicles)
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {grants ->
        preciseAllowed=grants[Manifest.permission.ACCESS_FINE_LOCATION]==true
        allowed=preciseAllowed || grants[Manifest.permission.ACCESS_COARSE_LOCATION]==true
        locationMessage=if(!allowed) "A helyhozzáférés nélkül kézzel használhatod a térképet." else null
    }
    LaunchedEffect(Unit) {if(!routeOnly && !preciseAllowed) permission.launch(locationPermissions)}
    LaunchedEffect(locationMessage,vm.vehicleError) {
        (locationMessage ?: vm.vehicleError)?.let {snackbars.showSnackbar(it)}
    }
    val fakeLocation=DevTools.settings.location
    DisposableEffect(allowed,preciseAllowed,lifecycle,fakeLocation) {
        val listener=object:LocationListener {
            override fun onLocationChanged(location: Location) {center=location.latitude to location.longitude}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {locationMessage="Kapcsold be a helymeghatározást a saját helyzetedhez."}
            @Deprecated("Legacy Android callback")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        fun start() {
            if(routeOnly) return
            // Fejlesztői beállítások › Szimuláció: a fixed place instead of the device's position.
            DevTools.fakeLocation()?.let {listener.onLocationChanged(it);return}
            if(!allowed) return
            try {
                val providers=manager.getProviders(true).filter {it!=LocationManager.PASSIVE_PROVIDER}
                providers.mapNotNull {runCatching {manager.getLastKnownLocation(it)}.getOrNull()}
                    .filter {System.currentTimeMillis()-it.time<120_000}.maxByOrNull {it.time}
                    ?.let {listener.onLocationChanged(it)}
                if(providers.isEmpty()) locationMessage="Kapcsold be a helymeghatározást a saját helyzetedhez."
                providers.forEach {provider ->
                    runCatching {manager.requestLocationUpdates(provider,15_000L,20f,listener,Looper.getMainLooper())}
                }
            } catch(e: SecurityException) {locationMessage="Engedélyezd a helyhozzáférést a Beállításokban."}
        }
        val observer=LifecycleEventObserver {_,event ->
            if(event==Lifecycle.Event.ON_START) {
                mapSurface?.call("setVehicleMotionEnabled",android.animation.ValueAnimator.areAnimatorsEnabled())
                allowed=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
                preciseAllowed=ContextCompat.checkSelfPermission(context,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
                start()
            }
            if(event==Lifecycle.Event.ON_STOP) manager.removeUpdates(listener)
        }
        lifecycle.addObserver(observer)
        if(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start()
        onDispose {lifecycle.removeObserver(observer);manager.removeUpdates(listener)}
    }
    val lightCatalog=LightVehicles.catalog
    LaunchedEffect(ready,visibleVehicles,journey,lightCatalog) {
        if(ready) {
            val now=java.time.Instant.now()
            val array=withContext(Dispatchers.Default) { JSONArray(visibleVehicles.map { vehicle ->
                JSONObject().put("id",vehicle.id).put("name",vehicle.displayRoute).put("headsign",vehicle.headsign)
                    .put("lat",vehicle.lat).put("lon",vehicle.lon).put("mode",vehicle.mode)
                    .put("heading",vehicle.heading ?: JSONObject.NULL)
                    .put("color",serviceColorHex(vehicle.badgeLeg()))
                    .put("type",hungarianServiceName(vehicle.category,vehicle.mode))
                    // A fényjármű keeps its own marker and never folds into a count cluster.
                    .apply {lightCatalog.match(vehicle,now)?.let {put("light",it.vehicle.name)}}
            }) }
            val route=JSONArray(journey?.legs.orEmpty().map {leg->JSONObject().put("geometry",leg.geometry).put("from",leg.from.json()).put("to",leg.to.json()).put("walking",leg.walking).put("color",serviceColorHex(leg))})
            mapSurface?.call("setRouteMode",routeOnly)
            mapSurface?.call("updateVehicles",array)
            mapSurface?.call("updateRoute",route)
        }
    }
    var focusPath by remember(focusId) {mutableStateOf<JSONArray?>(null)}
    LaunchedEffect(focusId) {
        if(focusId==null || focusId.startsWith("utas:")) return@LaunchedEffect
        try {focusPath=stopClient.vehiclePaths(listOf(focusId)).optJSONArray(focusId)}
        catch(e: kotlinx.coroutines.CancellationException) {throw e}
        catch(_: Exception) { /* The trip's stops still outline the route. */ }
    }
    val focusVehicle=visibleVehicles.firstOrNull {it.id==focusId}
    val focusDetail=focusVehicle?.let {vm.mapVehicleDetail(it)}
    val focusStops=remember(focusDetail) {
        focusDetail?.calls.orEmpty().mapNotNull {call ->
            call.stop.takeIf {it.lat.isFinite() && it.lon.isFinite()}?.let {JSONObject().put("lat",it.lat).put("lon",it.lon)}
        }
    }
    // Return to the earlier view only when the rider chose the vehicle on this map instance.
    val restoreView=remember(focusId,googleMap) {ready}
    LaunchedEffect(ready,focusId,focusPath,focusStops,bottomInset) {
        if(!ready) return@LaunchedEffect
        val focus=focusId?.let {id -> JSONObject().put("id",id)
            .put("color",focusVehicle?.let {serviceColorHex(it.badgeLeg())} ?: JSONObject.NULL)
            .put("restore",restoreView).put("path",focusPath ?: JSONArray()).put("stops",JSONArray(focusStops))
            .put("vehicle",focusVehicle?.let {JSONObject().put("lat",it.lat).put("lon",it.lon)} ?: JSONObject.NULL)}
        mapSurface?.call("focusVehicle",focus ?: JSONObject.NULL,bottomInset)
    }
    // A departing sheet returns the camera at once; clearing the trip waits for the selection to end.
    LaunchedEffect(leaving) {if(ready && leaving>0) mapSurface?.call("returnFromFocus")}
    val alertSession = tracking.session?.takeIf { JourneyTracking.enabled(context) && !it.awaitingBoarding &&
        (journey == null && !routeOnly || journey?.trackingKey == it.journey.trackingKey) }
    val alertColor = MaterialTheme.colorScheme.primary.toArgb()
    LaunchedEffect(ready, alertSession?.controlToken, alertColor) {
        if (ready) {
            val area = alertSession?.leg?.let { leg -> JSONObject().put("lat", leg.to.lat).put("lon", leg.to.lon)
                .put("radius", destinationAlertRadius(leg.mode)).put("name", leg.to.name)
                .put("guard", destinationGuard(leg)?.let { guard -> guard.stop.json().put("radius", guard.radius) })
                .put("color", "#%06x".format(alertColor and 0xFFFFFF)) }
            mapSurface?.call("updateDestinationAlert",area)
        }
    }
    LaunchedEffect(ready,vm.effectiveMapType,vm.customMapUrl) {
        if(ready) mapSurface?.call("setMapType",vm.effectiveMapType.id,vm.customMapUrl)
    }
    LaunchedEffect(ready,bottomInset) {if(ready) mapSurface?.call("setBottomInset",bottomInset)}
    // The attribution logo rides on the sheet's edge during a drag; padding follows only the settled rest.
    val overlayInset=LocalBottomOverlayInset.current
    LaunchedEffect(ready,overlayInset,liveSheetHeight) {
        if(ready) snapshotFlow {maxOf(overlayInset,liveSheetHeight()).value}.collect {mapSurface?.call("setLiveBottomInset",it)}
    }
    LaunchedEffect(ready,topInset) {
        if(ready) mapSurface?.call("setTopInset",topInset.value)
    }
    LaunchedEffect(ready,center,recenter) {
        val position=center
        if(ready && position!=null) {
            val move=recenter || (!hasCentered && journey==null && focusedId==null)
            mapSurface?.call("updateLocation",position.first,position.second,move)
            hasCentered=true
            recenter=false
        }
    }
    var focusedOnce by remember(googleMap,focusedId) {mutableStateOf(false)}
    LaunchedEffect(ready,focusedId,visibleVehicles) {
        if(ready && focusedId!=null && !focusedOnce) visibleVehicles.firstOrNull()?.let {
            mapSurface?.call("centerOn",it.lat,it.lon)
            focusedOnce=true
        }
    }
    // The map's platform view inflates on the main thread; let the navigation pill finish first.
    val mapAllowed=rememberNavigationSettled()
    Box(Modifier.fillMaxSize()) {
        key(googleMap) {
        if (!mapAllowed) Box(Modifier.fillMaxSize())
        else if (googleMap) {
            GoogleTransportMap(
                modifier=Modifier.fillMaxSize().testTag("google-transport-map"),
                onReady={mapSurface=it;ready=true},
                onVehicle={id->currentVehicles.find {it.id==id}?.let(onSelect)},
                onStop={id->currentStops.find {it.id==id}?.let {selectedStop=it}},
                onViewport={lat,lon,radius->stopViewport=if(radius in 100..15000)Triple(lat,lon,radius) else null},
                onLocationVisible={locationVisible=it},
                loadPaths={ids->stopClient.vehiclePaths(ids)}
            )
        } else AndroidView(modifier=Modifier.fillMaxSize(),factory={ctx->
                WebView(ctx).apply {
                    if(BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
                    layoutParams=android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled=true
                    settings.allowFileAccess=false;settings.allowContentAccess=false
                    settings.domStorageEnabled=false
                    settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.userAgentString="MenetrendGO/${BuildConfig.VERSION_NAME} (Android; https://github.com/matepazy/menetrend-go)"
                    addJavascriptInterface(object {
                        @JavascriptInterface fun requestVehiclePaths(json: String) {Handler(Looper.getMainLooper()).post {
                            val ids=runCatching {JSONArray(json).let {items->
                                (0 until minOf(items.length(),24)).map {items.getString(it)}
                            }}.getOrDefault(emptyList()).filter {id->currentVehicles.any {it.id==id}}
                            scope.launch {
                                try {
                                    val paths=stopClient.vehiclePaths(ids)
                                    mapSurface?.call("updateVehiclePaths",paths)
                                } catch(e: kotlinx.coroutines.CancellationException) {throw e}
                                catch(_: Exception) { /* Keep live positions usable without a shape. */ }
                            }
                        }}
                        @JavascriptInterface fun locationInView(visible: Boolean) {Handler(Looper.getMainLooper()).post {locationVisible=visible}}
                        @JavascriptInterface fun stopViewport(lat: Double,lon: Double,radius: Int) {Handler(Looper.getMainLooper()).post {
                            stopViewport=if(radius in 100..15000 && lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) Triple(lat,lon,radius) else null
                        }}
                        @JavascriptInterface fun selectStop(id: String) {Handler(Looper.getMainLooper()).post {currentStops.find {it.id==id}?.let {selectedStop=it}}}
                        @JavascriptInterface fun selectVehicle(id: String) {Handler(Looper.getMainLooper()).post {currentVehicles.find {it.id==id}?.let(onSelect)}}
                    },"NativeMap")
                    val surface=LeafletMapSurface(this)
                    mapSurface=surface
                    webViewClient=object:WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            if(mapSurface !== surface)return
                            view.evaluateJavascript("window.setVehicleMotionEnabled(${android.animation.ValueAnimator.areAnimatorsEnabled()});",null)
                            view.evaluateJavascript("window.setAppTheme(${mapTheme.joinToString()});",null)
                            view.evaluateJavascript("window.resizeMap && window.resizeMap();window.setBottomInset($bottomInset);window.setTopInset(${topInset.value});",null)
                            ready=true
                        }
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if(request.url.scheme=="https" && request.url.host in setOf("www.openstreetmap.org","www.openrailwaymap.org","creativecommons.org","www.esri.com")) context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,request.url))
                            return true
                        }
                    }
                    val html=ctx.assets.open("map.html").bufferedReader().use {it.readText()}
                        .replace("/* LEAFLET_JS */",ctx.assets.open("leaflet.js").bufferedReader().use {it.readText()})
                        .replace("/* LEAFLET_CSS */",ctx.assets.open("leaflet.css").bufferedReader().use {it.readText()})
                        .replace("/* VEHICLE_ICONS */",ctx.assets.open("vehicle-icons.js").bufferedReader().use {it.readText()})
                    loadDataWithBaseURL("https://menetrendgo.local/",html,"text/html","utf-8",null)
                }
            },onRelease={view->
                // Release this renderer's view, never a replacement installed during composition.
                view.removeJavascriptInterface("NativeMap")
                view.destroy()
                mapSurface=null
                ready=false
            })
        }
        if(!routeOnly) {
            AnimatedVisibility(!searchFocused,modifier=Modifier.align(Alignment.TopStart),
                enter=fadeIn(tween(AppMotion.Feedback)),exit=fadeOut(tween(AppMotion.Feedback))) {
            Column(modifier=Modifier.padding(top=topInset+10.dp,start=10.dp),
                verticalArrangement=Arrangement.spacedBy(AppLayout.CompactGap)) {
                GlassSurface(shape=androidx.compose.foundation.shape.CircleShape,level=GlassLevel.Floating) {
                    IconButton(onClick={mapTypesOpen=true},enabled=!searchFocused,modifier=Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Layers,"Térképrétegek")
                    }
                }
            }
            }
            MapSearch(searchQuery,{searchQuery=it},refreshing=vm.vehiclesLoading,
                onRefresh={scope.launch {vm.refreshVehicles(forceRefresh=true)}},
                modifier=Modifier.align(Alignment.TopEnd).padding(top=topInset)
                    .padding(bottom=if(WindowInsets.isImeVisible) 0.dp else LocalBottomOverlayInset.current)
                    .imePadding().fillMaxWidth(),
                focused=searchFocused,onFocusChange={searchFocused=it},
                vehicles=allVehicles,vehicleError=vm.vehicleError,
                cachedStops=stationSearch::cached,searchStops=stationSearch::search,
                selectedVehicleName=searchVehicleName,
                onClearSelection={searchVehicleId=null;searchVehicleName=null},
                onVehicle={vehicle ->
                    searchVehicleId=vehicle.id
                    searchVehicleName=vehicle.displayRoute
                    mapSurface?.call("centerOn",vehicle.lat,vehicle.lon)
                    onSelect(vehicle)
                },
                onStop={station ->
                    mapSurface?.call("centerOn",station.lat,station.lon)
                    selectedStop=station
                    scope.launch {stationSearch.selected(station)}
                })
        }
            if(!routeOnly && (center==null || !locationVisible)) GlassTonalIconButton(onClick={
                if(allowed) {recenter=true;if(center==null) locationMessage="Várakozás a helymeghatározásra. Ellenőrizd, hogy be van-e kapcsolva."}
                if(!preciseAllowed) permission.launch(locationPermissions)
            },modifier=Modifier.align(Alignment.BottomEnd).padding(end=AppLayout.PageGutter,bottom=LocalBottomOverlayInset.current+8.dp).size(54.dp)) {
                Icon(Icons.Outlined.MyLocation,"Saját helyzet mutatása")
            }
        if(routeOnly) GlassTonalIconButton(onClick=back,modifier=Modifier.align(Alignment.TopStart).padding(top=topInset).padding(12.dp).size(48.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack,if(focusedId!=null) "Vissza a járat menetrendjéhez" else "Vissza az utazás részleteihez")
        }
        if(routeOnly && focusedId!=null && visibleVehicles.isEmpty()) GlassSurface(
            modifier=Modifier.align(Alignment.BottomCenter).padding(16.dp),shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
            level=GlassLevel.Floating) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(vm.vehiclesLoading) VehicleProgress(Modifier.fillMaxWidth())
                Text(if(vm.vehiclesLoading) "Járműpozíció betöltése…" else "Ehhez a járathoz most nincs élő járműpozíció.",style=MaterialTheme.typography.bodyMedium)
            }
        }
        if(mapTypesOpen) MapTypeDrawer(vm) {mapTypesOpen=false}
        selectedStop?.let { station ->
            StopBoardDrawer(station, dismiss = { selectedStop = null }, liveVehicles = vm.vehicles, showVehicleOnMap = { vehicle, day ->
                selectedStop = null
                vm.selectMapVehicle(vehicle, day)
            })
        }
        SnackbarHost(snackbars,Modifier.align(Alignment.BottomCenter).padding(bottom=LocalBottomOverlayInset.current+12.dp)) {
            Snackbar(it,Modifier.glassHighlight(SnackbarDefaults.shape,glassToneOn(SnackbarDefaults.color,GlassLevel.Floating)))
        }
    }
}
