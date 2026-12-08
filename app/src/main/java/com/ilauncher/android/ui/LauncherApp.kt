package com.ilauncher.android.ui

import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.Build
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.app.WallpaperManager
import android.content.ComponentName
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AirplanemodeActive
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.io.File
import com.ilauncher.android.wallpaper.DepthEstimator
import com.ilauncher.android.wallpaper.GyroscopeTiltSensor
import com.ilauncher.android.wallpaper.ParallaxWallpaperService
import com.ilauncher.android.wallpaper.WallpaperPreferences

private val Ink = Color(0xFF172033)
private val SoftInk = Color(0xFF596477)
private val GlassEdge = Color.White.copy(alpha = 0.52f)

private data class LaunchableApp(
    val packageName: String,
    val label: String,
    val icon: Drawable
)

private data class NuviaIslandEvent(
    val key: String,
    val appPackage: String,
    val appName: String,
    val title: String,
    val message: String
)

private const val NUVIA_ISLAND_ACTION = "com.ilauncher.android.action.NUVIA_ISLAND_EVENT"
private const val NUVIA_PACKAGE = "com.nuvia.app"

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun LauncherApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var installedApps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }
    val scope = rememberCoroutineScope()
    var showLibrary by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showControlCenter by rememberSaveable { mutableStateOf(false) }
    var showLabels by rememberSaveable { mutableStateOf(true) }
    val wallpaperPreferences = remember { WallpaperPreferences(context) }
    var wallpaperPath by rememberSaveable { mutableStateOf(wallpaperPreferences.imagePath) }
    var depthPath by rememberSaveable { mutableStateOf(wallpaperPreferences.depthPath) }
    var isSavingPhoto by remember { mutableStateOf(false) }
    var isGeneratingDepth by remember { mutableStateOf(false) }
    var depthProgress by remember { mutableFloatStateOf(0f) }
    var depthError by remember { mutableStateOf<String?>(null) }
    var parallaxStrength by rememberSaveable { mutableFloatStateOf(wallpaperPreferences.strength) }
    var wallpaperBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var systemLiveWallpaperActive by remember { mutableStateOf(isILauncherLiveWallpaperActive(context)) }
    var nuviaIslandEvent by remember { mutableStateOf<NuviaIslandEvent?>(null) }
    var nuviaIslandExpanded by rememberSaveable { mutableStateOf(false) }
    val tiltSensor = remember { GyroscopeTiltSensor(context) }
    var homeTiltX by remember { mutableFloatStateOf(0f) }
    var homeTiltY by remember { mutableFloatStateOf(0f) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var verticalDrag by remember { mutableFloatStateOf(0f) }
    var gestureStartX by remember { mutableFloatStateOf(0f) }
    var gestureStartY by remember { mutableFloatStateOf(0f) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }

    suspend fun loadApps(): List<LaunchableApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        pm.queryIntentActivities(launchIntent, 0)
            .asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .mapNotNull { info ->
                runCatching {
                    LaunchableApp(
                        packageName = info.activityInfo.packageName,
                        label = info.loadLabel(pm).toString(),
                        icon = info.loadIcon(pm)
                    )
                }.getOrNull()
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
            .toList()
    }

    LaunchedEffect(Unit) { installedApps = loadApps() }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action != NUVIA_ISLAND_ACTION) return

                // On Android 14+, reject broadcasts not sent by the installed Nuvia app.
                if (Build.VERSION.SDK_INT >= 34) {
                    val senderUid = sentFromUid
                    val senderPackages = if (senderUid >= 0) {
                        context.packageManager.getPackagesForUid(senderUid).orEmpty()
                    } else {
                        emptyArray()
                    }
                    if (NUVIA_PACKAGE !in senderPackages) return
                }

                when (intent.getStringExtra("event")) {
                    "show" -> {
                        val key = intent.getStringExtra("key").orEmpty()
                        val appPackage = intent.getStringExtra("app_package").orEmpty()
                        if (key.isBlank() || appPackage.isBlank()) return
                        nuviaIslandEvent = NuviaIslandEvent(
                            key = key,
                            appPackage = appPackage,
                            appName = intent.getStringExtra("app_name").orEmpty(),
                            title = intent.getStringExtra("title").orEmpty(),
                            message = intent.getStringExtra("message").orEmpty()
                        )
                        nuviaIslandExpanded = true
                    }
                    "dismiss" -> {
                        val key = intent.getStringExtra("key").orEmpty()
                        if (nuviaIslandEvent?.key == key) {
                            nuviaIslandEvent = null
                            nuviaIslandExpanded = false
                        }
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(NUVIA_ISLAND_ACTION),
            ContextCompat.RECEIVER_EXPORTED
        )
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(nuviaIslandEvent?.key, nuviaIslandEvent?.title, nuviaIslandEvent?.message) {
        val currentKey = nuviaIslandEvent?.key ?: return@LaunchedEffect
        nuviaIslandExpanded = true
        delay(6_500)
        if (nuviaIslandEvent?.key == currentKey) {
            nuviaIslandExpanded = false
        }
    }

    DisposableEffect(lifecycleOwner, tiltSensor) {
        tiltSensor.onTilt = { tilt ->
            homeTiltX = tilt.x
            homeTiltY = tilt.y
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    scope.launch { installedApps = loadApps() }
                    systemLiveWallpaperActive = isILauncherLiveWallpaperActive(context)
                    tiltSensor.start()
                }
                Lifecycle.Event.ON_PAUSE -> tiltSensor.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            tiltSensor.onTilt = null
            tiltSensor.stop()
        }
    }

    LaunchedEffect(wallpaperPath) {
        wallpaperBitmap = if (wallpaperPath.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) { decodeWallpaperPreview(File(wallpaperPath!!)) }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isSavingPhoto = true
                depthError = null
                try {
                    val savedFile = withContext(Dispatchers.IO) {
                        val directory = File(context.filesDir, "wallpapers").apply { mkdirs() }
                        val destination = File(directory, "user-wallpaper-${System.currentTimeMillis()}.img")
                        val input = context.contentResolver.openInputStream(uri)
                            ?: error("Android could not open the selected photo.")
                        input.use { source ->
                            destination.outputStream().buffered().use { output -> source.copyTo(output) }
                        }
                        destination
                    }
                    depthPath?.let { File(it).delete() }
                    wallpaperPath?.takeIf { it != savedFile.absolutePath }?.let { File(it).delete() }
                    wallpaperPath = savedFile.absolutePath
                    depthPath = null
                    wallpaperPreferences.imagePath = savedFile.absolutePath
                    wallpaperPreferences.depthPath = null
                    Toast.makeText(context, "Your photo is ready. Create its depth map for 3D motion.", Toast.LENGTH_LONG).show()
                } catch (error: Exception) {
                    depthError = error.message ?: "The selected photo could not be saved."
                } finally {
                    isSavingPhoto = false
                }
            }
        }
    }

    fun generateDepthMap() {
        val sourcePath = wallpaperPath ?: return
        scope.launch {
            isGeneratingDepth = true
            depthProgress = 0f
            depthError = null
            try {
                val generated = DepthEstimator.generateDepthMap(context, File(sourcePath)) { downloaded, total ->
                    if (total > 0L) {
                        val value = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        scope.launch { depthProgress = value }
                    }
                }
                depthPath = generated.absolutePath
                wallpaperPreferences.depthPath = generated.absolutePath
                Toast.makeText(context, "Depth map created. Your wallpaper is ready for 3D motion.", Toast.LENGTH_LONG).show()
            } catch (error: Exception) {
                depthError = error.message ?: "Depth generation failed. Check your connection and try again."
            } finally {
                isGeneratingDepth = false
            }
        }
    }

    fun applyMovingWallpaper() {
        try {
            val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(context, ParallaxWallpaperService::class.java)
                )
            }
            context.startActivity(intent)
        } catch (error: Exception) {
            Toast.makeText(context, "The live wallpaper preview could not be opened on this HyperOS build.", Toast.LENGTH_LONG).show()
        }
    }

    val pages = remember(installedApps) {
        installedApps.chunked(20).ifEmpty { listOf(emptyList()) }
    }
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val dockApps = remember(installedApps) {
        val choices = listOf(
            listOf("phone", "dialer"),
            listOf("message", "sms"),
            listOf("chrome", "browser"),
            listOf("camera")
        )
        choices.mapNotNull { words ->
            installedApps.firstOrNull { app ->
                words.any { word -> app.label.contains(word, ignoreCase = true) }
            }
        }.distinctBy { it.packageName }.let { selected ->
            (selected + installedApps.filterNot { app -> selected.any { it.packageName == app.packageName } }).take(4)
        }
    }

    val backgroundBrush = Brush.linearGradient(liquidWallpapers.first())
    val dateLabel = remember(now) {
        SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date(now))
    }
    val timeLabel = remember(now) {
        SimpleDateFormat("h:mm", Locale.getDefault()).format(Date(now))
    }

    BackHandler(enabled = showLibrary || showSettings || showControlCenter) {
        when {
            showControlCenter -> showControlCenter = false
            showSettings -> showSettings = false
            else -> showLibrary = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .pointerInput(showLibrary, showSettings, showControlCenter) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        gestureStartX = offset.x
                        gestureStartY = offset.y
                        verticalDrag = 0f
                    },
                    onVerticalDrag = { _, amount -> verticalDrag += amount },
                    onDragEnd = {
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        when {
                            verticalDrag > 70f &&
                                gestureStartY < height * 0.20f &&
                                gestureStartX > width * 0.52f &&
                                !showSettings -> showControlCenter = true

                            verticalDrag < -70f && !showSettings && !showControlCenter -> showLibrary = true
                            verticalDrag > 90f && showLibrary -> showLibrary = false
                        }
                        verticalDrag = 0f
                    },
                    onDragCancel = { verticalDrag = 0f }
                )
            }
    ) {
        if (wallpaperBitmap == null && !systemLiveWallpaperActive) {
            Box(Modifier.fillMaxSize().background(backgroundBrush))
        }
        if (wallpaperBitmap != null && !systemLiveWallpaperActive) {
            Image(
                bitmap = wallpaperBitmap!!.asImageBitmap(),
                contentDescription = "Your selected wallpaper",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = homeTiltX * 24.dp.toPx()
                        translationY = homeTiltY * 24.dp.toPx()
                        scaleX = 1.08f
                        scaleY = 1.08f
                    }
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.10f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.24f)
                        )
                    )
                )
            )
        }
        // Soft glass bloom remains subtle over a custom photo.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(
                                alpha = when {
                                    systemLiveWallpaperActive -> 0.02f
                                    wallpaperBitmap != null -> 0.10f
                                    else -> 0.34f
                                }
                            ),
                            Color.Transparent
                        ),
                        radius = 900f
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                // HyperOS can draw transparent app content under the system bars.
                // Consume both top and bottom safe areas so the status clock never
                // collides with our widgets and the gesture pill never covers the dock.
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 19.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().height(48.dp),
                contentAlignment = Alignment.Center
            ) {
                NuviaDynamicIsland(
                    event = nuviaIslandEvent,
                    expanded = nuviaIslandExpanded,
                    onClick = {
                        val targetPackage = if (nuviaIslandExpanded) {
                            nuviaIslandEvent?.appPackage ?: NUVIA_PACKAGE
                        } else {
                            NUVIA_PACKAGE
                        }
                        val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPackage)
                        if (launchIntent != null) {
                            context.startActivity(launchIntent)
                        } else {
                            Toast.makeText(context, "Install Nuvia to use its Dynamic Island.", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
                IconButton(
                    onClick = { showSettings = true },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Open launcher settings", tint = Color.White)
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GlassWidget(modifier = Modifier.weight(1.15f)) {
                    Text("TODAY", color = Color.White.copy(alpha = 0.78f), fontSize = 9.sp, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(timeLabel, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Light, letterSpacing = (-1.5).sp)
                    Text(dateLabel, color = Color.White.copy(alpha = 0.88f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                GlassWidget(modifier = Modifier.weight(0.85f)) {
                    Text("CALENDAR", color = Color.White.copy(alpha = 0.78f), fontSize = 9.sp, letterSpacing = 1.2.sp)
                    Spacer(Modifier.height(7.dp))
                    Text(
                        SimpleDateFormat("d", Locale.getDefault()).format(Date(now)),
                        color = Color.White,
                        fontSize = 39.sp,
                        fontWeight = FontWeight.Light
                    )
                    Text(
                        SimpleDateFormat("MMMM", Locale.getDefault()).format(Date(now)),
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(15.dp))
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = true)
            ) { page ->
                val visibleApps = pages.getOrNull(page).orEmpty()
                LazyVerticalGrid(
                    columns = GridCells.Fixed(4),
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = false,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    items(visibleApps, key = { it.packageName }) { app ->
                        HomeAppIcon(app = app, showLabel = showLabels) { launchApp(context, app) }
                    }
                }
            }

            Spacer(Modifier.height(7.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(pages.size) { page ->
                    Box(
                        Modifier
                            .size(if (pagerState.currentPage == page) 6.dp else 5.dp)
                            .clip(CircleShape)
                            .background(
                                if (pagerState.currentPage == page) Color.White
                                else Color.White.copy(alpha = 0.48f)
                            )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(31.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.13f))
                    .clickable { showLibrary = true },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = Color.White.copy(alpha = 0.92f), modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("Search", color = Color.White.copy(alpha = 0.94f), fontSize = 12.sp)
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(83.dp)
                    .clip(RoundedCornerShape(29.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.30f),
                                Color.White.copy(alpha = 0.17f),
                                Color.White.copy(alpha = 0.23f)
                            )
                        )
                    )
                    .border(1.dp, GlassEdge, RoundedCornerShape(29.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                dockApps.forEach { app -> DockAppIcon(app) { launchApp(context, app) } }
                if (dockApps.isEmpty()) {
                    Text("Your favourite apps will appear here", color = Color.White, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(9.dp))
        }

        if (installedApps.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Preparing your home screen…", color = Color.White, fontSize = 14.sp)
            }
        }

        if (showLibrary) {
            AppLibrary(
                apps = installedApps,
                query = searchText,
                onQueryChange = { searchText = it },
                onClose = { showLibrary = false },
                onLaunch = { launchApp(context, it) }
            )
        }

        if (showSettings) {
            LauncherSettings(
                showLabels = showLabels,
                onLabelsChange = { showLabels = it },
                wallpaperBitmap = wallpaperBitmap,
                hasWallpaper = !wallpaperPath.isNullOrBlank(),
                isSavingPhoto = isSavingPhoto,
                isGeneratingDepth = isGeneratingDepth,
                depthReady = !depthPath.isNullOrBlank(),
                depthProgress = depthProgress,
                depthError = depthError,
                parallaxStrength = parallaxStrength,
                onStrengthChange = {
                    parallaxStrength = it
                    wallpaperPreferences.strength = it
                },
                onChoosePhoto = {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onGenerateDepth = { generateDepthMap() },
                onApplyMovingWallpaper = { applyMovingWallpaper() },
                onClose = { showSettings = false }
            )
        }

        if (showControlCenter) {
            ControlCenter(onClose = { showControlCenter = false })
        }
    }
}

private val liquidWallpapers = listOf(
    listOf(Color(0xFF6A7FC6), Color(0xFFB5A5DD), Color(0xFFF0B9C9)),
    listOf(Color(0xFF1C547C), Color(0xFF659FBA), Color(0xFFD3C7E8)),
    listOf(Color(0xFF6D568D), Color(0xFFB58EBC), Color(0xFFF0C7D5)),
    listOf(Color(0xFF3E627D), Color(0xFF7FA6B9), Color(0xFFD4DFE3))
)

@Composable
private fun NuviaDynamicIsland(
    event: NuviaIslandEvent?,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val iconPackage = if (expanded && event != null) event.appPackage else NUVIA_PACKAGE
    val appIcon = remember(iconPackage) {
        runCatching {
            context.packageManager.getApplicationIcon(iconPackage).toBitmap().asImageBitmap()
        }.getOrNull()
    }
    val width = if (expanded && event != null) 236.dp else 116.dp

    Row(
        modifier = modifier
            .width(width)
            .height(if (expanded && event != null) 46.dp else 34.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (appIcon != null) {
            Image(
                bitmap = appIcon,
                contentDescription = if (expanded) event?.appName else "Nuvia",
                modifier = Modifier.size(if (expanded) 25.dp else 20.dp).clip(CircleShape)
            )
        } else {
            Box(
                Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF7C6CF2))
            )
        }

        Spacer(Modifier.width(8.dp))
        if (expanded && event != null) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    event.appName.ifBlank { "Nuvia" },
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    event.title.ifBlank { event.message },
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF38D9A9))
            )
        } else {
            Text(
                "Nuvia",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(5.dp))
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF38D9A9))
            )
        }
    }
}

@Composable
private fun GlassWidget(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .height(116.dp)
            .clip(RoundedCornerShape(25.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.27f),
                        Color.White.copy(alpha = 0.13f),
                        Color.White.copy(alpha = 0.21f)
                    )
                )
            )
            .border(1.dp, GlassEdge, RoundedCornerShape(25.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.Center,
        content = content
    )
}

@Composable
private fun HomeAppIcon(app: LaunchableApp, showLabel: Boolean, onClick: () -> Unit) {
    val bitmap = remember(app.packageName) { app.icon.toBitmap().asImageBitmap() }
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = app.label,
            modifier = Modifier
                .size(59.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(Color.White.copy(alpha = 0.14f))
                .border(0.7.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(17.dp))
        )
        if (showLabel) {
            Text(
                app.label,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DockAppIcon(app: LaunchableApp, onClick: () -> Unit) {
    val bitmap = remember(app.packageName) { app.icon.toBitmap().asImageBitmap() }
    Image(
        bitmap = bitmap,
        contentDescription = app.label,
        modifier = Modifier
            .size(58.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
    )
}

@Composable
private fun AppLibrary(
    apps: List<LaunchableApp>,
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onLaunch: (LaunchableApp) -> Unit
) {
    val filtered = remember(apps, query) {
        apps.filter { it.label.contains(query, ignoreCase = true) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xEDF3F5F9))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("App Library", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Light)
                Text("Your apps, all in one place", color = SoftInk, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Close App Library", tint = Ink)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.78f))
                .border(1.dp, Color.White, RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = SoftInk)
            Spacer(Modifier.width(9.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = Ink, fontSize = 15.sp),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("Search apps", color = SoftInk.copy(alpha = 0.72f), fontSize = 15.sp)
                    inner()
                }
            )
        }
        Spacer(Modifier.height(17.dp))
        Text("ALL APPS", color = SoftInk, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(filtered, key = { it.packageName }) { app ->
                LibraryAppIcon(app = app) { onLaunch(app) }
            }
        }
    }
}

@Composable
private fun LibraryAppIcon(app: LaunchableApp, onClick: () -> Unit) {
    val bitmap = remember(app.packageName) { app.icon.toBitmap().asImageBitmap() }
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = app.label,
            modifier = Modifier.size(57.dp).clip(RoundedCornerShape(17.dp))
        )
        Text(app.label, color = Ink, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LauncherSettings(
    showLabels: Boolean,
    onLabelsChange: (Boolean) -> Unit,
    wallpaperBitmap: Bitmap?,
    hasWallpaper: Boolean,
    isSavingPhoto: Boolean,
    isGeneratingDepth: Boolean,
    depthReady: Boolean,
    depthProgress: Float,
    depthError: String?,
    parallaxStrength: Float,
    onStrengthChange: (Float) -> Unit,
    onChoosePhoto: () -> Unit,
    onGenerateDepth: () -> Unit,
    onApplyMovingWallpaper: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xA9001528))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xF7F5F7FB))
                .border(1.dp, Color.White, RoundedCornerShape(30.dp))
        ) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("iLauncher", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Light)
                        Text("Liquid Glass · Wallpaper Studio", color = SoftInk, fontSize = 12.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close settings", tint = Ink)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("App names", color = Ink, fontSize = 15.sp)
                        Text("Show labels below icons", color = SoftInk, fontSize = 12.sp)
                    }
                    Switch(checked = showLabels, onCheckedChange = onLabelsChange)
                }

                Text("YOUR WALLPAPER", color = SoftInk, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFB9C8F4), Color(0xFFECC9DE), Color(0xFFF7E7D6))))
                        .border(1.dp, Color.White, RoundedCornerShape(22.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (wallpaperBitmap != null) {
                        Image(
                            bitmap = wallpaperBitmap.asImageBitmap(),
                            contentDescription = "Selected wallpaper preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.28f)))
                            ),
                            contentAlignment = Alignment.BottomStart
                        ) {
                            Text("Selected photo", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.Apps, contentDescription = null, tint = Color.White, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.height(7.dp))
                            Text("Choose any photo from your gallery", color = Ink, fontSize = 13.sp)
                            Text("Portraits, landscapes and your own images", color = SoftInk, fontSize = 11.sp)
                        }
                    }
                }
                Button(
                    onClick = onChoosePhoto,
                    enabled = !isSavingPhoto,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5379C8))
                ) {
                    Text(if (isSavingPhoto) "Adding your photo…" else if (hasWallpaper) "Choose another photo" else "Choose from gallery")
                }

                Divider(color = Color(0xFFE1E5EC))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Depth & motion", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (depthReady) "Depth map ready · foreground and background move separately"
                            else "Create a depth map from this photo for a stronger 3D effect",
                            color = SoftInk,
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        if (depthReady) "READY" else "3D",
                        color = if (depthReady) Color(0xFF26845D) else Color(0xFF5275BD),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (isGeneratingDepth) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = depthProgress,
                            modifier = Modifier.fillMaxWidth(),
                            color = Color(0xFF5379C8),
                            trackColor = Color(0xFFDDE4F2)
                        )
                        Text(
                            if (depthProgress < 0.02f) "Preparing the on-device depth model…" else "Downloading model: " + (depthProgress * 100).toInt().toString() + "%",
                            color = SoftInk,
                            fontSize = 11.sp
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onGenerateDepth,
                        enabled = hasWallpaper,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(if (depthReady) "Rebuild depth map" else "Generate 3D depth effect")
                    }
                }

                if (!depthReady) {
                    Text(
                        "The depth model downloads once. Your photo is processed on this phone and is not uploaded.",
                        color = SoftInk,
                        fontSize = 11.sp
                    )
                }
                if (!depthError.isNullOrBlank()) {
                    Text(depthError, color = Color(0xFFB33B45), fontSize = 11.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Motion intensity", color = Ink, fontSize = 13.sp)
                        Text(
                            (parallaxStrength / 0.12f * 100).toInt().toString() + "%",
                            color = Color(0xFF5275BD),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Slider(
                        value = parallaxStrength,
                        onValueChange = onStrengthChange,
                        valueRange = 0.01f..0.12f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF5379C8),
                            activeTrackColor = Color(0xFF5379C8)
                        )
                    )
                    Text("Tilt your phone to see the depth shift. Motion is smoothed to avoid jitter.", color = SoftInk, fontSize = 11.sp)
                }
            }

            Divider(color = Color(0xFFE1E5EC))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Button(
                    onClick = onApplyMovingWallpaper,
                    enabled = hasWallpaper && !isSavingPhoto && !isGeneratingDepth,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF202F54))
                ) {
                    Text("Set as moving wallpaper", fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "Choose Home screen, Lock screen or both in Android's wallpaper preview when supported.",
                    color = SoftInk,
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun ControlCenter(onClose: () -> Unit) {
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xDDEBF0F7))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 17.dp, vertical = 12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Control Centre", color = Ink, fontSize = 27.sp, fontWeight = FontWeight.Light)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Control Centre", tint = Ink)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ControlTile(
                    modifier = Modifier.weight(1f),
                    title = "Wi-Fi",
                    subtitle = "Network settings",
                    icon = { Icon(Icons.Rounded.Wifi, contentDescription = null, tint = Color.White, modifier = Modifier.size(25.dp)) },
                    onClick = { openSettings(context, Settings.ACTION_WIFI_SETTINGS) }
                )
                ControlTile(
                    modifier = Modifier.weight(1f),
                    title = "Bluetooth",
                    subtitle = "Device settings",
                    icon = { Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = Color.White, modifier = Modifier.size(25.dp)) },
                    onClick = { openSettings(context, Settings.ACTION_BLUETOOTH_SETTINGS) }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ControlTile(
                    modifier = Modifier.weight(1f),
                    title = "Airplane",
                    subtitle = "Wireless settings",
                    icon = { Icon(Icons.Rounded.AirplanemodeActive, contentDescription = null, tint = Color.White, modifier = Modifier.size(25.dp)) },
                    onClick = { openSettings(context, Settings.ACTION_AIRPLANE_MODE_SETTINGS) }
                )
                ControlTile(
                    modifier = Modifier.weight(1f),
                    title = "Focus",
                    subtitle = "Do Not Disturb",
                    icon = { Icon(Icons.Rounded.DarkMode, contentDescription = null, tint = Color.White, modifier = Modifier.size(25.dp)) },
                    onClick = { openSettings(context, Settings.ACTION_SOUND_SETTINGS) }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ControlTile(
                    modifier = Modifier.weight(1f),
                    title = "Brightness",
                    subtitle = "Display settings",
                    icon = { Icon(Icons.Rounded.Brightness6, contentDescription = null, tint = Color.White, modifier = Modifier.size(25.dp)) },
                    onClick = { openSettings(context, Settings.ACTION_DISPLAY_SETTINGS) }
                )
                ControlTile(
                    modifier = Modifier.weight(1f),
                    title = "Sound",
                    subtitle = "Sound settings",
                    icon = { Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(25.dp)) },
                    onClick = { openSettings(context, Settings.ACTION_SOUND_SETTINGS) }
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                "System controls open the corresponding HyperOS settings. Android restricts third-party launchers from directly changing some protected system toggles.",
                color = SoftInk,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun ControlTile(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit
) {
    Column(
        modifier
            .height(112.dp)
            .clip(RoundedCornerShape(25.dp))
            .background(Color.White.copy(alpha = 0.72f))
            .border(1.dp, Color.White, RoundedCornerShape(25.dp))
            .clickable(onClick = onClick)
            .padding(13.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            Modifier
                .size(39.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF6D9FE9), Color(0xFF5272C8)))),
            contentAlignment = Alignment.Center
        ) { icon() }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = SoftInk, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun openSettings(context: Context, action: String) {
    runCatching {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        Toast.makeText(context, "This setting is not available on this device.", Toast.LENGTH_SHORT).show()
    }
}

private fun launchApp(context: Context, app: LaunchableApp) {
    val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
    if (intent == null) {
        Toast.makeText(context, "This app does not expose a launch activity.", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Unable to open this app.", Toast.LENGTH_SHORT).show() }
}

private fun isILauncherLiveWallpaperActive(context: Context): Boolean {
    return runCatching {
        WallpaperManager.getInstance(context).wallpaperInfo?.serviceName ==
            ParallaxWallpaperService::class.java.name
    }.getOrDefault(false)
}

private fun decodeWallpaperPreview(file: File): Bitmap? {
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > 2200) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    )
}

private fun Drawable.toBitmap(): Bitmap {
    val width = intrinsicWidth.coerceAtLeast(1).coerceAtMost(192)
    val height = intrinsicHeight.coerceAtLeast(1).coerceAtMost(192)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val oldBounds = bounds
    setBounds(0, 0, width, height)
    draw(Canvas(bitmap))
    bounds = oldBounds
    return bitmap
}
