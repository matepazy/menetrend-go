package hu.matepazy.menetrendgo

import android.animation.ValueAnimator
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.graphics.Color
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/** Both renderers receive the same data without routing native maps through JavaScript. */
internal interface TransportMapSurface {
    fun call(name: String, vararg args: Any?)
    fun dispose()
}

internal class LeafletMapSurface(private val view: WebView) : TransportMapSurface {
    override fun call(name: String, vararg args: Any?) {
        view.evaluateJavascript("window.$name(${JSONArray(args.toList()).toString().removeSurrounding("[", "]")});",null)
    }
    override fun dispose() { view.removeJavascriptInterface("NativeMap");view.destroy() }
}

@Composable
internal fun GoogleTransportMap(
    modifier: Modifier,
    onReady: (TransportMapSurface) -> Unit,
    onVehicle: (String) -> Unit,
    onStop: (String) -> Unit,
    onViewport: (Double,Double,Int) -> Unit,
    onLocationVisible: (Boolean) -> Unit,
    loadPaths: suspend (List<String>) -> JSONObject
) {
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scope=rememberCoroutineScope()
    val ready by rememberUpdatedState(onReady)
    val selectVehicle by rememberUpdatedState(onVehicle)
    val selectStop by rememberUpdatedState(onStop)
    val viewport by rememberUpdatedState(onViewport)
    val locationVisible by rememberUpdatedState(onLocationVisible)
    val paths by rememberUpdatedState(loadPaths)
    val available=remember {GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)==ConnectionResult.SUCCESS}
    if (!BuildConfig.MAPS_API_KEY_CONFIGURED || !available) {
        Box(modifier) {
            GlassSurface(Modifier.align(Alignment.Center).padding(24.dp),shape=MaterialTheme.shapes.large,level=GlassLevel.Floating) {
                Text(if (!BuildConfig.MAPS_API_KEY_CONFIGURED) "A Google térkép még nincs beállítva. Add meg az API-kulcsot a fordításhoz, vagy válassz másik térképtípust."
                    else "A Google térképhez Google Play-szolgáltatások szükségesek. Válassz másik térképtípust.",Modifier.padding(20.dp))
            }
        }
        return
    }
    val view=remember {TransportGoogleMapView(context).apply {onCreate(null)}}
    var surface by remember {mutableStateOf<GoogleMapSurface?>(null)}
    DisposableEffect(view,lifecycle) {
        var active=true
        var started=false
        var resumed=false
        fun sync() {
            val state=lifecycle.currentState
            if (state.isAtLeast(Lifecycle.State.STARTED) && !started) {view.onStart();started=true}
            if (state.isAtLeast(Lifecycle.State.RESUMED) && !resumed) {view.onResume();resumed=true}
            if (!state.isAtLeast(Lifecycle.State.RESUMED) && resumed) {surface?.finishMotion();view.onPause();resumed=false}
            if (!state.isAtLeast(Lifecycle.State.STARTED) && started) {view.onStop();started=false}
        }
        val observer=LifecycleEventObserver {_,_->sync()}
        lifecycle.addObserver(observer)
        sync()
        val memory=MapMemoryCallbacks(view)
        context.registerComponentCallbacks(memory)
        view.getMapAsync {map->
            if (active && lifecycle.currentState!=Lifecycle.State.DESTROYED) {
                surface=GoogleMapSurface(map,view,
                    {selectVehicle(it)},{selectStop(it)},
                    {lat,lon,radius->viewport(lat,lon,radius)},{locationVisible(it)},
                    {ids->scope.launch {
                        try {surface?.call("updateVehiclePaths",paths(ids))}
                        catch(e:kotlinx.coroutines.CancellationException) {throw e}
                        catch(_:Exception) {surface?.retryPaths(ids)}
                    }})
                view.doOnLayout {if(active)surface?.let {ready(it)}}
            }
        }
        onDispose {
            active=false
            lifecycle.removeObserver(observer)
            context.unregisterComponentCallbacks(memory)
            surface?.dispose()
            surface=null
            if(resumed)view.onPause()
            if(started)view.onStop()
            view.onDestroy()
        }
    }
    AndroidView(modifier=modifier,factory={view})
}

private class TransportGoogleMapView(context:android.content.Context):MapView(context) {
    var lastTap:android.graphics.Point?=null
    var lastTapAt=0L
    override fun dispatchTouchEvent(event:android.view.MotionEvent):Boolean {
        if(event.actionMasked==android.view.MotionEvent.ACTION_UP) {
            lastTap=android.graphics.Point(event.x.toInt(),event.y.toInt())
            lastTapAt=android.os.SystemClock.elapsedRealtime()
        }
        return super.dispatchTouchEvent(event)
    }
}

private class MapMemoryCallbacks(private val view:MapView):android.content.ComponentCallbacks {
    @Deprecated("Legacy memory callback")
    override fun onLowMemory() {view.onLowMemory()}
    override fun onConfigurationChanged(config:android.content.res.Configuration) {}
}

private class GoogleMapSurface(
    private val map:GoogleMap,
    private val view:TransportGoogleMapView,
    private val selectVehicle:(String)->Unit,
    private val selectStop:(String)->Unit,
    private val viewport:(Double,Double,Int)->Unit,
    private val locationVisible:(Boolean)->Unit,
    private val requestPaths:(List<String>)->Unit
):TransportMapSurface {
    private val density=view.resources.displayMetrics.density
    private val artwork=NativeMapArtwork(view.context)
    private var ink=0xff112d43.toInt()
    private var surfaceColor=0xfff8fbff.toInt()
    private var dark=false
    private var vehicles=JSONArray()
    private var stops=JSONArray()
    private var stopsEnabled=false
    private var routeMode=false
    private var motionEnabled=true
    private var top=0
    private var bottom=0
    private var liveBottom=-1
    private var watermark:android.view.View?=null
    private var location:Marker?=null
    private var routeKey=""
    private val routes=mutableListOf<Polyline>()
    private val routeStops=mutableListOf<Marker>()
    private val alerts=mutableListOf<Circle>()
    private val vehicleMarkers=mutableMapOf<String,Marker>()
    private val stopMarkers=mutableMapOf<String,Marker>()
    private var renderedStops=emptyMap<String,Station>()
    private val animations=mutableMapOf<String,ValueAnimator>()
    private val targets=mutableMapOf<String,LatLng>()
    private val pathCache=linkedMapOf<String,List<GeoPoint>>()
    private val requestedPaths=linkedSetOf<String>()
    private val stopEnclosures=mutableMapOf<List<String>,Polygon>()
    private val stopLabels=mutableMapOf<List<String>,Marker>()
    private val stopLabelStyles=mutableMapOf<List<String>,Triple<String,Int,Int>>()
    private var displayedStops=emptyList<Station>()
    private val focusLines=mutableListOf<Polyline>()
    private val focusStops=mutableListOf<Marker>()
    private var focusKey=""
    private var focusReturn:CameraPosition?=null
    private var focusReturnBottom=0
    private var focusActive=false
    private var destroyed=false
    // Fényjárművek twinkle by stepping their marker artwork; only these few markers are redrawn.
    private val lightMarkers=mutableMapOf<String,Pair<String,Double?>>()
    private val twinkle=android.os.Handler(android.os.Looper.getMainLooper())
    private var lightPhase=0
    private val twinkleStep=object:Runnable {
        override fun run() {
            if(destroyed || lightMarkers.isEmpty() || !twinkles()) return
            lightPhase=(lightPhase+1)%NativeMapArtwork.LightPhases
            lightMarkers.forEach {(id,style)->vehicleMarkers[id]?.setIcon(artwork.lightVehicle(style.first,style.second,lightPhase))}
            twinkle.postDelayed(this,1800L/NativeMapArtwork.LightPhases)
        }
    }
    private fun twinkles()=motionEnabled && ValueAnimator.areAnimatorsEnabled()
    private fun startTwinkle() {
        twinkle.removeCallbacks(twinkleStep)
        if(lightMarkers.isNotEmpty() && twinkles() && !destroyed) twinkle.postDelayed(twinkleStep,1800L/NativeMapArtwork.LightPhases)
    }

    init {
        map.uiSettings.apply {isZoomControlsEnabled=false;isMapToolbarEnabled=false;isMyLocationButtonEnabled=false;isCompassEnabled=false;isRotateGesturesEnabled=false;isTiltGesturesEnabled=false}
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(47.17,19.5),7f))
        map.setOnCameraIdleListener {
            drawVehicles(false)
            drawStops()
            reportViewport()
        }
        map.setOnMarkerClickListener {marker->
            val tag=marker.tag as? Pair<*,*>
            when(tag?.first) {
                "vehicle"->selectVehicle(tag.second as String)
                "stop"->{
                    val tap=view.lastTap?.takeIf {android.os.SystemClock.elapsedRealtime()-view.lastTapAt<500}
                    val nearest=if(tap!=null)displayedStops.minByOrNull {stop->
                        val point=map.projection.toScreenLocation(LatLng(stop.lat,stop.lon))
                        hypot((point.x-tap.x).toDouble(),(point.y-tap.y).toDouble())
                    }?.id else null
                    selectStop(nearest ?: tag.second as String)
                }
                "cluster"->{
                    @Suppress("UNCHECKED_CAST") val points=tag.second as List<LatLng>
                    val bounds=LatLngBounds.builder().apply {points.forEach(::include)}.build()
                    val screen=points.map(map.projection::toScreenLocation)
                    val spanX=(screen.maxOf {it.x}-screen.minOf {it.x}).coerceAtLeast(1)
                    val spanY=(screen.maxOf {it.y}-screen.minOf {it.y}).coerceAtLeast(1)
                    val factor=min((view.width-120*density).coerceAtLeast(1f)/spanX,(view.height-top-bottom-120*density).coerceAtLeast(1f)/spanY)
                    val zoom=min(19.0,min(map.cameraPosition.zoom+3.0,map.cameraPosition.zoom+ln(factor.toDouble())/ln(2.0)))
                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(bounds.center,zoom.toFloat()))
                }
            }
            true
        }
    }
    override fun call(name:String,vararg args:Any?) {
        if(destroyed)return
        when(name) {
            "setMapType"->{
                map.mapType=when(args[0]) {"satellite"->GoogleMap.MAP_TYPE_SATELLITE;"hybrid"->GoogleMap.MAP_TYPE_HYBRID;else->GoogleMap.MAP_TYPE_NORMAL}
                applyBasemapStyle()
            }
            "setAppTheme"->{
                val color=(args[0] as Number).toInt()
                dark=Color.red(color)*.299+Color.green(color)*.587+Color.blue(color)*.114<128
                surfaceColor=(args[1] as Number).toInt()
                ink=(args[2] as Number).toInt()
                applyBasemapStyle()
                drawStops()
            }
            "setBottomInset"->{bottom=((args[0] as Number).toFloat()*density).toInt();padding()}
            "setLiveBottomInset"->{liveBottom=((args[0] as Number).toFloat()*density).toInt();followSheet()}
            "setTopInset"->{top=((args[0] as Number).toFloat()*density).toInt();padding()}
            "setRouteMode"->routeMode=args[0] as Boolean
            "setVehicleMotionEnabled"->{motionEnabled=args[0] as Boolean;if(!motionEnabled)finishMotion();drawVehicles(false)}
            "setStopsEnabled"->{stopsEnabled=args[0] as Boolean;drawStops();reportViewport()}
            "updateStops"->{stops=args[0] as JSONArray;drawStops()}
            "updateVehicles"->{requestedPaths.clear();vehicles=args[0] as JSONArray;drawVehicles(true)}
            "updateVehiclePaths"->{
                val items=args[0] as JSONObject
                items.keys().forEach {id->
                    val coordinates=items.optJSONArray(id) ?: return@forEach
                    val points=(0 until coordinates.length()).mapNotNull {i->coordinates.optJSONArray(i)?.let {GeoPoint(it.optDouble(1),it.optDouble(0))}}
                    if(points.size>=2 && points.all {it.lat.isFinite() && it.lon.isFinite()})pathCache[id]=points
                }
                while(pathCache.size>256)pathCache.remove(pathCache.keys.first())
            }
            "updateLocation"->{
                val point=LatLng((args[0] as Number).toDouble(),(args[1] as Number).toDouble())
                if(location==null)location=map.addMarker(MarkerOptions().position(point).icon(artwork.dot(8f,0xff2864d9.toInt(),Color.WHITE,3f)).anchor(.5f,.5f).title("Jelenlegi helyzet").zIndex(5f))
                location?.position=point
                if(args[2] as Boolean)map.animateCamera(CameraUpdateFactory.newLatLngZoom(point,max(14f,map.cameraPosition.zoom)))
                reportViewport()
            }
            "centerOn"->map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng((args[0] as Number).toDouble(),(args[1] as Number).toDouble()),max(14f,map.cameraPosition.zoom)))
            "updateRoute"->drawRoute(args[0] as JSONArray)
            "focusVehicle"->focusVehicle(args[0] as? JSONObject,(args[1] as Number).toFloat())
            // The sheet is leaving: fly back now; the trip clears with the selection afterwards.
            // Padding moves the camera, so drop the sheet's padding first and return in the same step.
            "returnFromFocus"->returnFromFocus()
            "updateDestinationAlert"->{
                alerts.forEach {it.remove()};alerts.clear()
                (args[0] as? JSONObject)?.let {area->
                    val color=color(area)
                    fun circle(item:JSONObject,guard:Boolean) {
                        map.addCircle(CircleOptions().center(item.point()).radius(item.getDouble("radius"))
                            .strokeColor(color).strokeWidth(2*density).fillColor((color and 0xffffff) or 0x20000000)
                            .apply {if(guard)strokePattern(listOf(Dash(4*density),Gap(5*density)))})?.let(alerts::add)
                    }
                    circle(area,false);area.optJSONObject("guard")?.let {circle(it,true)}
                }
            }
        }
    }
    private fun padding() {
        // The SDK adds a 5dp left logo margin. Align its visible edge with the floating bar.
        val left=((AppLayout.PageGutter.value-5)*density).roundToInt()
        // The overlay includes a 6dp top margin, and the SDK adds its own 6dp below the logo.
        // Subtract 4dp to leave an 8dp visible gap above the bar, following its measured height.
        map.setPadding(left,top+(12*density).toInt(),(12*density).toInt(),logoBottom(bottom))
        followSheet()
    }
    private fun logoBottom(inset:Int)=if(inset>0) (inset-4*density).roundToInt().coerceAtLeast(0) else (12*density).roundToInt()
    // Padding moves the camera, so it changes only at rest; mid-drag the Google logo is shifted to
    // the sheet's live edge instead, staying visible beside it rather than hiding and reappearing.
    private fun followSheet() {
        val logo=watermark ?: view.findViewWithTag<android.view.View>("GoogleWatermark")?.also {found->
            // The SDK lays the logo out inside a container padded like the map, which clips anything
            // moved below the padded area; let the logo draw there while it follows the sheet down.
            var parent=found.parent as? android.view.ViewGroup
            while(parent!=null && parent!==view) {parent.clipToPadding=false;parent.clipChildren=false;parent=parent.parent as? android.view.ViewGroup}
            watermark=found
        } ?: return
        logo.translationY=if(liveBottom<0) 0f else (logoBottom(bottom)-logoBottom(liveBottom)).toFloat()
    }
    private fun JSONObject.point()=LatLng(getDouble("lat"),getDouble("lon"))
    private fun color(item:JSONObject)=runCatching {Color.parseColor("#"+item.optString("color").removePrefix("#"))}.getOrDefault(Color.rgb(40,100,217))
    private fun applyBasemapStyle() {
        val rules=JSONArray()
        if(dark) {
            rules.put(JSONObject("""{"elementType":"geometry","stylers":[{"color":"#242424"}]}"""))
            rules.put(JSONObject("""{"elementType":"labels.text.fill","stylers":[{"color":"#bdbdbd"}]}"""))
            rules.put(JSONObject("""{"elementType":"labels.text.stroke","stylers":[{"color":"#212121"}]}"""))
            rules.put(JSONObject("""{"featureType":"road","elementType":"geometry","stylers":[{"color":"#383838"}]}"""))
            rules.put(JSONObject("""{"featureType":"water","elementType":"geometry","stylers":[{"color":"#111820"}]}"""))
        }
        // Google remains the basemap. The app's own live transport layers own the foreground.
        rules.put(JSONObject("""{"featureType":"poi","elementType":"labels","stylers":[{"visibility":"off"}]}"""))
        rules.put(JSONObject("""{"featureType":"transit","elementType":"labels.icon","stylers":[{"visibility":"off"}]}"""))
        map.setMapStyle(MapStyleOptions(rules.toString()))
    }
    private fun reportViewport() {
        val point=location?.position?.let(map.projection::toScreenLocation)
        locationVisible(point!=null && point.x>=8*density && point.x<=view.width-8*density && point.y>=top+8*density && point.y<=view.height-bottom-32*density)
        if(!stopsEnabled)return
        if(map.cameraPosition.zoom<16f) {viewport(0.0,0.0,0);return}
        val center=map.cameraPosition.target
        val bounds=map.projection.visibleRegion.latLngBounds
        val result=FloatArray(1)
        android.location.Location.distanceBetween(center.latitude,center.longitude,bounds.northeast.latitude,bounds.northeast.longitude,result)
        viewport(center.latitude,center.longitude,(ceil(result[0]*1.1).toInt()+300).coerceIn(100,15000))
    }
    private fun drawStops() {
        val all=stops.objects().mapNotNull {runCatching {Station.parse(it)}.getOrNull()}
        val selected=selectNativeMapStops(all,map.cameraPosition.zoom.toDouble())
        val groups=if(!stopsEnabled || map.cameraPosition.zoom<16f) emptyList() else groupNativeMapStops(all).filter {group->
            group.any {it.id in selected} && group.any {
                val p=map.projection.toScreenLocation(LatLng(it.lat,it.lon))
                p.x in (-view.width/10)..(view.width*11/10) && p.y in (-view.height/10)..(view.height*11/10)
            }
        }
        displayedStops=groups.flatten()
        val groupKeys=mutableSetOf<List<String>>()
        groups.forEach {group->
            if(group.size>1) {
                val key=group.map {it.id}.sorted()
                groupKeys.add(key)
                val points=group.map {val p=map.projection.toScreenLocation(LatLng(it.lat,it.lon));MapPixel(p.x.toDouble(),p.y.toDouble())}
                val outline=nativeMapStopOutline(points,18.0*density).map {map.projection.fromScreenLocation(android.graphics.Point(it.x.toInt(),it.y.toInt()))}
                val enclosure=stopEnclosures[key]
                if(enclosure!=null) {if(enclosure.points!=outline)enclosure.points=outline}
                else map.addPolygon(PolygonOptions().addAll(outline).strokeColor(0x8c737b80.toInt()).strokeWidth(1.5f*density)
                    .fillColor(0x1f737b80).zIndex(.5f).clickable(false))?.let {stopEnclosures[key]=it}
                val x=points.map {it.x}.average()
                var y=points.map {it.y}.average()
                if(points.any {abs(it.x-x)<70*density && abs(it.y-y)<22*density})y=points.maxOf {it.y}+30*density
                val position=map.projection.fromScreenLocation(android.graphics.Point(x.toInt(),y.toInt()))
                // Markers render above basemap street names. Ground overlays remain below them.
                val style=Triple(group.first().name,ink,surfaceColor)
                val label=stopLabels[key]
                if(label!=null) {
                    if(label.position!=position)label.position=position
                    if(stopLabelStyles[key]!=style)label.setIcon(artwork.label(style.first,ink,surfaceColor))
                } else map.addMarker(MarkerOptions().position(position).icon(artwork.label(style.first,ink,surfaceColor))
                    .anchor(.5f,0f).zIndex(.75f))?.let {stopLabels[key]=it}
                stopLabelStyles[key]=style
            }
        }
        displayedStops.forEach {stop->
            val previous=renderedStops[stop.id]
            val marker=stopMarkers[stop.id]
            if(marker!=null) {
                if(previous?.lat!=stop.lat || previous.lon!=stop.lon)marker.position=LatLng(stop.lat,stop.lon)
                if(previous?.name!=stop.name)marker.title=stop.name+" · indulási tábla"
                if(previous?.modes!=stop.modes)marker.setIcon(artwork.stop(stop.modes))
            } else map.addMarker(MarkerOptions().position(LatLng(stop.lat,stop.lon)).title(stop.name+" · indulási tábla")
                .icon(artwork.stop(stop.modes)).anchor(.5f,.5f).zIndex(1f))?.let {it.tag="stop" to stop.id;stopMarkers[stop.id]=it}
        }
        // Keep SDK objects alive across camera-idle and viewport responses to avoid blank frames.
        renderedStops=displayedStops.associateBy {it.id}
        (stopMarkers.keys-renderedStops.keys).forEach {stopMarkers.remove(it)?.remove()}
        (stopEnclosures.keys-groupKeys).forEach {stopEnclosures.remove(it)?.remove()}
        (stopLabels.keys-groupKeys).forEach {stopLabels.remove(it)?.remove();stopLabelStyles.remove(it)}
    }
    private fun drawVehicles(animate:Boolean) {
        val visible=vehicles.objects().filter {
            val point=map.projection.toScreenLocation(it.point())
            point.x in (-view.width/5)..(view.width*6/5) && point.y in (-view.height/5)..(view.height*6/5)
        }
        val cells=visible.groupBy {v->
            val point=map.projection.toScreenLocation(v.point())
            if(routeMode || v.has("light")) "v:"+v.getString("id") else "${floor(point.x/(64*density))},${floor(point.y/(64*density))}"
        }
        val keep=mutableSetOf<String>()
        val paths=mutableListOf<String>()
        cells.values.flatMap {items->if(items.size<3)items.map {listOf(it)} else listOf(items)}.forEach {items->
            val v=items.first()
            val cluster=items.size>=3
            val id=if(cluster) "cluster:${items.map {it.getString("id")}.sorted().joinToString("|")}" else v.getString("id")
            keep.add(id)
            val point=if(cluster)LatLng(items.map {it.getDouble("lat")}.average(),items.map {it.getDouble("lon")}.average()) else v.point()
            val heading=v.optDouble("heading").takeIf {it.isFinite() && it in 0.0..360.0}
            val light=!cluster && v.has("light")
            if(light)lightMarkers[id]=v.optString("mode") to heading else lightMarkers.remove(id)
            val icon=when {
                cluster -> artwork.cluster(items.size)
                light -> artwork.lightVehicle(v.optString("mode"),heading,if(twinkles()) lightPhase else null)
                else -> artwork.vehicle(v.optString("mode"),heading)
            }
            // Supply artwork at creation so the renderer never sees the default red pin.
            val marker=vehicleMarkers[id]?.also {it.setIcon(icon)} ?: map.addMarker(MarkerOptions().position(point).icon(icon).anchor(.5f,.5f).zIndex(2f))?.also {vehicleMarkers[id]=it} ?: return@forEach
            marker.zIndex=if(light) 3f else 2f
            marker.title=if(cluster) "${items.size} jármű · nagyítás" else "${v.optString("type")} ${v.optString("name")} ${v.optString("headsign")}"+
                (if(light) ", fényjármű: ${v.optString("light")}" else "")
            marker.tag=if(cluster) "cluster" to items.map {it.point()} else "vehicle" to id
            if(!cluster && !pathCache.containsKey(id) && id !in requestedPaths && paths.size<24)paths.add(id)
            if(animate) {
                animations.remove(id)?.cancel()
                targets.remove(id)
                val movement=if(motionEnabled && ValueAnimator.areAnimatorsEnabled()) pathCache[id]?.let {googleVehicleMovement(it,marker.position,point)} else null
                if(movement!=null) {
                    targets[id]=point
                    animations[id]=ValueAnimator.ofFloat(0f,1f).apply {
                        duration=1000
                        interpolator=android.view.animation.DecelerateInterpolator(1.5f)
                        addUpdateListener {marker.position=movement(it.animatedFraction)}
                        addListener(object:AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation:Animator) {
                                animations.remove(id)
                                targets.remove(id)
                            }
                        })
                        start()
                    }
                } else marker.position=point
            } else if(id !in animations)marker.position=point
        }
        (vehicleMarkers.keys-keep).forEach {id->animations.remove(id)?.cancel();targets.remove(id);lightMarkers.remove(id);vehicleMarkers.remove(id)?.remove()}
        startTwinkle()
        if(paths.isNotEmpty()) {
            requestedPaths.addAll(paths)
            while(requestedPaths.size>512)requestedPaths.remove(requestedPaths.first())
            requestPaths(paths)
        }
    }
    fun retryPaths(ids:List<String>) {requestedPaths.removeAll(ids.toSet())}
    private fun drawRoute(legs:JSONArray) {
        val key=legs.toString()
        if(routeKey==key)return
        routeKey=key
        routes.forEach {it.remove()};routes.clear();routeStops.forEach {it.remove()};routeStops.clear()
        val points=mutableListOf<LatLng>()
        for(i in 0 until legs.length()) {
            val leg=legs.getJSONObject(i)
            val color=color(leg)
            val line=runCatching {decodeRoute(leg.optString("geometry")).map {LatLng(it.lat,it.lon)}}.getOrDefault(emptyList())
                .ifEmpty {listOf(leg.getJSONObject("from").point(),leg.getJSONObject("to").point())}
            points.addAll(line)
            map.addPolyline(PolylineOptions().addAll(line).color(color).width(5*density).apply {
                if(leg.optBoolean("walking"))pattern(listOf(Dash(5*density),Gap(9*density)))
            })?.let(routes::add)
            listOf("from","to").forEach {end->map.addMarker(MarkerOptions().position(leg.getJSONObject(end).point()).icon(artwork.dot(6f,Color.WHITE,color,3f)).anchor(.5f,.5f).zIndex(1f))?.let(routeStops::add)}
        }
        if(points.isNotEmpty()) {
            if(routeMode)for(i in 0 until vehicles.length())points.add(vehicles.getJSONObject(i).point())
            val bounds=LatLngBounds.builder().apply {points.forEach(::include)}.build()
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds,(60*density).toInt()))
        }
    }
    /**
     * Flies back to the view saved when the trip was focused. Padding moves the camera, so the bottom
     * padding saved with it comes back first; the navigation bar is hidden while the sheet is open,
     * and the settled inset reaches the same value once the bar returns.
     */
    private fun returnFromFocus() {
        val saved=focusReturn ?: return
        bottom=focusReturnBottom;padding()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(saved))
        focusReturn=null
    }
    /** Matches map.html: draw the selected trip, fit once per geometry kind, restore on clear. */
    private fun focusVehicle(focus:JSONObject?,bottomDp:Float) {
        focusLines.forEach {it.remove()};focusLines.clear();focusStops.forEach {it.remove()};focusStops.clear()
        if(focus==null) {
            focusKey=""
            focusActive=false
            returnFromFocus()
            return
        }
        if(!focusActive) {focusActive=true;focusReturn=if(focus.optBoolean("restore")) map.cameraPosition else null;focusReturnBottom=bottom}
        val color=color(focus)
        val path=focus.optJSONArray("path")?.let {items->(0 until items.length()).mapNotNull {i->
            items.optJSONArray(i)?.let {LatLng(it.optDouble(1),it.optDouble(0))}
        }}.orEmpty().filter {it.latitude.isFinite() && it.longitude.isFinite()}
        val stops=focus.optJSONArray("stops")?.objects().orEmpty().mapNotNull {runCatching {it.point()}.getOrNull()}
        val line=if(path.size>1) path else stops
        if(line.size>1)map.addPolyline(PolylineOptions().addAll(line).color(color).width(5*density).zIndex(.4f))?.let(focusLines::add)
        stops.forEach {map.addMarker(MarkerOptions().position(it).icon(artwork.dot(4f,Color.WHITE,color,2f)).anchor(.5f,.5f).zIndex(1f))?.let(focusStops::add)}
        val vehicle=focus.optJSONObject("vehicle")?.let {runCatching {it.point()}.getOrNull()}
        val key=focus.optString("id")+"|"+when {path.size>1->"path";stops.size>1->"stops";vehicle!=null->"vehicle";else->"none"}
        if(key==focusKey)return
        focusKey=key
        // The sheet's resting height arrives with this call; apply it before fitting.
        bottom=(bottomDp*density).toInt();padding()
        val points=line+listOfNotNull(vehicle)
        when {
            points.size>1->map.animateCamera(CameraUpdateFactory.newLatLngBounds(
                LatLngBounds.builder().apply {points.forEach(::include)}.build(),(32*density).toInt()))
            points.size==1->map.animateCamera(CameraUpdateFactory.newLatLngZoom(points[0],max(14f,map.cameraPosition.zoom)))
        }
    }
    fun finishMotion() {
        twinkle.removeCallbacks(twinkleStep)
        val finalPositions=targets.toMap()
        animations.values.toList().forEach {it.cancel()};animations.clear()
        finalPositions.forEach {(id,point)->vehicleMarkers[id]?.position=point};targets.clear()
    }
    override fun dispose() {
        destroyed=true
        finishMotion()
        map.setOnCameraIdleListener(null);map.setOnMarkerClickListener(null)
    }
}

/** Reject off-route fixes, backward jitter and jumps. Choose a short forward passage at crossings. */
internal fun googleVehicleMovement(points:List<GeoPoint>,from:LatLng,to:LatLng):((Float)->LatLng)? {
    if(points.size<2)return null
    val scale=cos(points.first().lat*PI/180)*111195
    fun distance(a:GeoPoint,b:GeoPoint)=hypot((a.lon-b.lon)*scale,(a.lat-b.lat)*111195)
    val lengths=DoubleArray(points.size)
    for(i in 1 until points.size)lengths[i]=lengths[i-1]+distance(points[i-1],points[i])
    fun project(p:LatLng):List<Pair<Double,Double>> = (1 until points.size).mapNotNull {i->
        val a=points[i-1];val b=points[i];val length=lengths[i]-lengths[i-1]
        if(length==0.0)return@mapNotNull null
        val dx=(b.lon-a.lon)*scale;val dy=(b.lat-a.lat)*111195
        val x=(p.longitude-a.lon)*scale;val y=(p.latitude-a.lat)*111195
        val t=((x*dx+y*dy)/(length*length)).coerceIn(0.0,1.0)
        val error=hypot(x-dx*t,y-dy*t)
        if(error<=60) (lengths[i-1]+length*t) to error else null
    }
    val direct=distance(GeoPoint(from.latitude,from.longitude),GeoPoint(to.latitude,to.longitude))
    if(direct<1 || direct>10000)return null
    val candidates=project(from).flatMap {start->project(to).mapNotNull {end->
        val length=end.first-start.first
        if(length<1 || length>max(1500.0,direct*4))null else Triple(start.first,end.first,start.second+end.second+length*.01)
    }}
    val best=candidates.minByOrNull {it.third} ?: return null
    return {fraction->
        val d=best.first+(best.second-best.first)*fraction
        val i=(1 until points.size).firstOrNull {lengths[it]>=d} ?: points.lastIndex
        val length=lengths[i]-lengths[i-1]
        val t=if(length>0) ((d-lengths[i-1])/length).coerceIn(0.0,1.0) else 0.0
        LatLng(points[i-1].lat+(points[i].lat-points[i-1].lat)*t,points[i-1].lon+(points[i].lon-points[i-1].lon)*t)
    }
}
