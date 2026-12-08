package com.ilauncher.android.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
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

private val Ink = Color(0xFF172033)
private val SoftInk = Color(0xFF596477)
private val GlassEdge = Color.White.copy(alpha = 0.52f)

private data class LaunchableApp(
    val packageName: String,
    val label: String,
    val icon: Drawable
)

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
    var wallpaperIndex by rememberSaveable { mutableIntStateOf(0) }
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
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { installedApps = loadApps() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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

    val wallpaper = liquidWallpapers[wallpaperIndex % liquidWallpapers.size]
    val backgroundBrush = Brush.linearGradient(wallpaper)
    val dateLabel = remember(now) {
        SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date(now))
    }
    val timeLabel = remember(now) {
        SimpleDateFormat("h:mm", Locale.getDefault()).format(Date(now))
    }
    val shortDate = remember(now) {
        SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(now))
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
            .background(backgroundBrush)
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
        // Soft colour bloom behind the translucent surfaces.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.34f), Color.Transparent),
                        radius = 900f
                    )
                )
        )

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 19.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(5.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(34.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = shortDate,
                    color = Color.White.copy(alpha = 0.96f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { showControlCenter = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Open controls", tint = Color.White)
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
                wallpaperIndex = wallpaperIndex,
                onWallpaperChange = { wallpaperIndex = it },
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
    wallpaperIndex: Int,
    onWallpaperChange: (Int) -> Unit,
    onClose: () -> Unit
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xA9001528))
            .padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(30.dp))
                .background(Color(0xF2F5F7FB))
                .border(1.dp, Color.White, RoundedCornerShape(30.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(17.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("iLauncher", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Light)
                    Text("Liquid Glass settings", color = SoftInk, fontSize = 12.sp)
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
            Text("WALLPAPER", color = SoftInk, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                liquidWallpapers.forEachIndexed { index, colors ->
                    val shape = RoundedCornerShape(17.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .height(65.dp)
                            .clip(shape)
                            .background(Brush.linearGradient(colors))
                            .border(
                                if (wallpaperIndex == index) 2.dp else 1.dp,
                                if (wallpaperIndex == index) Color(0xFF4078C9) else Color.White,
                                shape
                            )
                            .clickable { onWallpaperChange(index) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (wallpaperIndex == index) {
                            Text("✓", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Text(
                "Swipe up for App Library. Swipe down from the upper-right corner for Control Centre.",
                color = SoftInk,
                fontSize = 12.sp
            )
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
