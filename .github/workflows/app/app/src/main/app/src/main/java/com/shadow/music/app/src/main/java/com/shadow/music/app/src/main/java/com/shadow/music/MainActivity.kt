package com.shadow.music

import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

const val BUCKET = "ВСТАВЬ_BUCKET_ID"
const val BOT_USERNAME = "ShadowMusicofficial_bot"

class MainActivity : ComponentActivity() {

    private val controllerState = mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val proState = mutableStateOf(false)
    private var deviceId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 100)
        }

        val prefs = getSharedPreferences("shadow", MODE_PRIVATE)
        deviceId = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }

        checkProStatus(deviceId)

        val token = SessionToken(this, ComponentName(this, PlayerService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            controllerState.value = controllerFuture?.get()
        }, MoreExecutors.directExecutor())

        setContent {
            ShadowMusicApp(
                controller = controllerState.value,
                isPro = proState.value,
                deviceId = deviceId,
                onBuyPro = { openBot(this, deviceId) }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (deviceId.isNotEmpty()) checkProStatus(deviceId)
    }

    override fun onStop() {
        super.onStop()
        if (!proState.value) {
            controllerState.value?.pause()
        }
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }

    private fun checkProStatus(id: String) {
        if (BUCKET == "VvCopthm4fT6jcFfqoQSMX" || BUCKET.isEmpty()) return
        Thread {
            try {
                val url = URL("https://kvdb.io/$BUCKET/device_$id")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().readText()
                    val until = JSONObject(text).optLong("until", 0)
                    val active = until * 1000 > System.currentTimeMillis()
                    runOnUiThread { proState.value = active }
                } else {
                    runOnUiThread { proState.value = false }
                }
            } catch (_: Exception) {
                runOnUiThread { proState.value = false }
            }
        }.start()
    }

    private fun openBot(context: Context, id: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/$BOT_USERNAME?start=app_$id"))
        context.startActivity(intent)
    }
}

val BgDark = Color(0xFF0B0C10)
val CardDark = Color(0xFF14161C)
val CardDark2 = Color(0xFF1C1F28)
val AccentCyan = Color(0xFF22D3EE)
val TextGray = Color(0xFF9CA3AF)

@Composable
fun ShadowMusicApp(
    controller: MediaController?,
    isPro: Boolean,
    deviceId: String,
    onBuyPro: () -> Unit
) {
    val context = LocalContext.current
    var screen by remember { mutableStateOf("home") }
    var query by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf(listOf<Track>()) }
    var loading by remember { mutableStateOf(false) }
    var currentTrack by remember { mutableStateOf<Track?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var playlist by remember { mutableStateOf<List<Track>>(emptyList()) }

    val scope = rememberCoroutineScope()

    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        controller?.addListener(listener)
        onDispose { controller?.removeListener(listener) }
    }

    fun playTrack(track: Track, list: List<Track> = tracks) {
        scope.launch {
            val url = withContext(Dispatchers.IO) { MusicRepository.resolveStream(track) }
            if (url == null) return@launch
            playlist = list
            currentTrack = track
            val item = MediaItem.Builder()
                .setUri(url)
                .setMediaId(track.id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist + " | @$BOT_USERNAME")
                        .setArtworkUri(Uri.parse(track.coverUrl))
                        .build()
                )
                .build()
            controller?.setMediaItem(item)
            controller?.prepare()
            controller?.play()
        }
    }

    fun searchNow(q: String) {
        query = q
        if (q.isBlank()) return
        loading = true
        scope.launch {
            val res = withContext(Dispatchers.IO) { MusicRepository.search(q) }
            tracks = res
            loading = false
            if (res.isNotEmpty()) screen = "search"
        }
    }

    fun downloadCurrent(track: Track) {
        if (!isPro) {
            Toast.makeText(context, "Оформите PRO за 50 ⭐", Toast.LENGTH_SHORT).show()
            onBuyPro()
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { downloadToPhone(context, track) }
            Toast.makeText(context, if (ok) "✅ Скачано в Загрузки" else "❌ Ошибка скачивания", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(enabled = screen != "home") { screen = "home" }

    Box(modifier = Modifier.fillMaxSize().background(BgDark)) {
        when (screen) {
            "home" -> HomeScreen(
                isPro = isPro,
                onSearch = { searchNow(it) },
                onMixClick = { searchNow("хиты 2026 slowed phonk") },
                onPlayMix = { searchNow("хиты 2026 slowed phonk") },
                onBuyPro = onBuyPro,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                onOpenPlayer = { if (currentTrack != null) screen = "player" },
                onTogglePlay = {
                    if (controller?.isPlaying == true) controller?.pause() else controller?.play()
                }
            )
            "search" -> SearchResultsScreen(
                query = query,
                tracks = tracks,
                loading = loading,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                onBack = { screen = "home" },
                onSearch = { searchNow(it) },
                onPlay = { tr -> playTrack(tr) },
                onOpenPlayer = { if (currentTrack != null) screen = "player" },
                onTogglePlay = {
                    if (controller?.isPlaying == true) controller?.pause() else controller?.play()
                }
            )
            "player" -> FullPlayerScreen(
                track = currentTrack,
                isPlaying = isPlaying,
                playlist = playlist,
                controller = controller,
                isPro = isPro,
                onBack = { screen = "home" },
                onDownload = { currentTrack?.let { downloadCurrent(it) } },
                onBuyPro = onBuyPro,
                onTogglePlay = {
                    if (controller?.isPlaying == true) controller?.pause() else controller?.play()
                },
                onNext = { controller?.seekToNextMediaItem() },
                onPrev = { controller?.seekToPreviousMediaItem() }
            )
        }
    }
}

@Composable
fun HomeScreen(
    isPro: Boolean,
    onSearch: (String) -> Unit,
    onMixClick: () -> Unit,
    onPlayMix: () -> Unit,
    onBuyPro: () -> Unit,
    currentTrack: Track?,
    isPlaying: Boolean,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit
) {
    var q by remember { mutableStateOf("") }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.fillMaxSize().padding(bottom = 90.dp)) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF1D4ED8), Color(0xFF3B82F6), Color(0xFFE879F9), Color(0xFF0B0C10))
                            )
                        )
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ArrowBack, null, tint = Color.White)
                            Spacer(Modifier.width(12.dp))
                            Text("Музыка", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            if (!isPro) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFFF59E0B))
                                        .clickable { onBuyPro() }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text("PRO 50 ⭐", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Text("PRO 👑", color = Color(0xFF34D399), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Главная", true)
                            Chip("Моя музыка", false)
                            Chip("Радио", false)
                            Chip("Обзор", false)
                        }
                        Spacer(Modifier.weight(1f))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable { onPlayMix() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, null, tint = BgDark, modifier = Modifier.size(40.dp))
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Слушать Тень Микс", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text("Музыкальные рекомендации для вас", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(16.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            item { StyleMiniCard("В стиле Slowed", onMixClick) }
                            item { StyleMiniCard("В стиле Phonk", onMixClick) }
                            item { StyleMiniCard("Русские хиты", onMixClick) }
                            item { StyleMiniCard("Новинки 2026", onMixClick) }
                        }
                    }
                }
            }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (-24).dp)
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(BgDark)
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardDark)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, null, tint = TextGray)
                        Spacer(Modifier.width(8.dp))
                        TextField(
                            value = q,
                            onValueChange = { q = it },
                            placeholder = { Text("Песня, исполнитель...", color = TextGray) },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        TextButton(onClick = { onSearch(q) }) {
                            Text("Найти", color = AccentCyan, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF1E1B4B), Color(0xFF4C1D95), Color(0xFF9D174D))
                                )
                            )
                            .clickable { onSearch("итоги 2026") }
                            .padding(16.dp)
                    ) {
                        Column {
                            Text("Ваши итоги 2026", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Уже здесь — открывайте", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                            Spacer(Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White)
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text("Посмотреть", color = BgDark, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        QuickSquare("26", "Итоги 2026", Modifier.weight(1f)) { onSearch("итоги 2026") }
                        QuickSquare("🎵", "Мои треки", Modifier.weight(1f)) { onSearch("мои треки") }
                        QuickSquare("🕒", "Недавнее", Modifier.weight(1f)) { onSearch("новинки") }
                    }

                    Spacer(Modifier.height(22.dp))
                    Text("Собрано алгоритмами", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BigAlgoCard(
                            title = "Открытия",
                            sub = "В вашем вкусе",
                            brush = Brush.verticalGradient(listOf(Color(0xFF9333EA), Color(0xFFEC4899))),
                            modifier = Modifier.weight(1f)
                        ) { onSearch("открытия музыка 2026") }
                        BigAlgoCard(
                            title = "Новинки",
                            sub = "обновлён сегодня",
                            brush = Brush.verticalGradient(listOf(Color(0xFF06B6D4), Color(0xFF3B82F6))),
                            modifier = Modifier.weight(1f)
                        ) { onSearch("новинки 2026") }
                    }

                    Spacer(Modifier.height(22.dp))
                    Text("Жанры", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GenreBtn("Поп", Modifier.weight(1f)) { onSearch("поп хиты 2026") }
                        GenreBtn("Рок", Modifier.weight(1f)) { onSearch("рок хиты") }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GenreBtn("Хип-хоп", Modifier.weight(1f)) { onSearch("хип-хоп 2026") }
                        Gen
