package com.artem.smartgallery

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PhotoItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val width: Int,
    val height: Int
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val externalUri: Uri? = if (intent?.action == Intent.ACTION_VIEW) intent.data else null
        val isPickMode: Boolean = intent?.action == Intent.ACTION_PICK || intent?.action == Intent.ACTION_GET_CONTENT

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                GalleryApp(
                    initialUri = externalUri,
                    isPickMode = isPickMode,
                    onPickResult = { uri ->
                        val res = Intent().apply {
                            data = uri
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        setResult(Activity.RESULT_OK, res)
                        finish()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryApp(
    initialUri: Uri?,
    isPickMode: Boolean,
    onPickResult: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(checkMediaPermission(context))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            permissionLauncher.launch(perm)
        }
    }

    var photos by remember { mutableStateOf<List<PhotoItem>>(emptyList()) }
    var selectedUri by remember { mutableStateOf(initialUri) }
    var filterPngOnly by remember { mutableStateOf(false) }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            photos = loadPhotosFromMediaStore(context)
        }
    }

    val displayedPhotos = remember(photos, filterPngOnly) {
        if (filterPngOnly) photos.filter { it.mimeType.contains("png", ignoreCase = true) } else photos
    }

    if (selectedUri != null) {
        FullScreenPhotoViewer(
            uri = selectedUri!!,
            onBack = {
                if (initialUri != null) {
                    (context as? Activity)?.finish()
                } else {
                    selectedUri = null
                }
            }
        )
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(if (isPickMode) "Выбрать оригинал" else "SmartGallery AI (${displayedPhotos.size})")
                    },
                    actions = {
                        // Фильтр только PNG без потерь
                        IconButton(onClick = { filterPngOnly = !filterPngOnly }) {
                            Icon(
                                Icons.Default.FilterAlt,
                                contentDescription = "Только PNG",
                                tint = if (filterPngOnly) Color(0xFF80D8FF) else Color.White
                            )
                        }
                        // Перемешать ленту как в Pinterest
                        IconButton(onClick = { photos = photos.shuffled() }) {
                            Icon(Icons.Default.Shuffle, contentDescription = "Перемешать")
                        }
                    }
                )
            }
        ) { padding ->
            if (!hasPermission) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text("Нужен доступ к фотографиям для работы галереи")
                }
            } else {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalItemSpacing = 6.dp
                ) {
                    items(displayedPhotos, key = { it.id }) { item ->
                        val ratio = if (item.width > 0 && item.height > 0) {
                            (item.width.toFloat() / item.height.toFloat()).coerceIn(0.5f, 1.8f)
                        } else 0.75f

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(ratio)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF1E1E1E))
                                .clickable {
                                    if (isPickMode) onPickResult(item.uri) else selectedUri = item.uri
                                }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(item.uri)
                                    .size(480) // Лёгкие превью для экономии ОЗУ
                                    .crossfade(true)
                                    .build(),
                                contentDescription = item.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (item.mimeType.contains("png", ignoreCase = true)) {
                                Text(
                                    text = "PNG",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.Black,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .background(Color(0xFF80D8FF), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullScreenPhotoViewer(uri: Uri, onBack: () -> Unit) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var showAiMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Оригинал 100%") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    // Кнопка локальных ИИ-инструментов
                    IconButton(onClick = { showAiMenu = !showAiMenu }) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "ИИ Обработка", tint = Color(0xFFFFD54F))
                    }
                    // Отправка строго оригинального файла без пережатия в JPEG
                    IconButton(onClick = { shareOriginalFile(context, uri) }) {
                        Icon(Icons.Default.Share, contentDescription = "Поделиться оригиналом")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        if (scale > 1f) {
                            offset += pan
                        } else {
                            offset = Offset.Zero
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(uri)
                    .size(coil.size.Size.ORIGINAL)
                    .build(),
                contentDescription = "Оригинал",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )

            if (showAiMenu) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(12.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF1F1F1F)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Button(onClick = {
                            Toast.makeText(context, "Модуль ИИ-апскейла готов к подключению модели .onnx", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("ИИ Апскейл 2x")
                        }
                        Button(onClick = {
                            Toast.makeText(context, "Модуль удаления фона готов к подключению модели .onnx", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Убрать фон")
                        }
                    }
                }
            }
        }
    }
}

private fun checkMediaPermission(context: Context): Boolean {
    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
}

private suspend fun loadPhotosFromMediaStore(context: Context): List<PhotoItem> = withContext(Dispatchers.IO) {
    val list = mutableListOf<PhotoItem>()
    val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Images.Media._ID,
        MediaStore.Images.Media.DISPLAY_NAME,
        MediaStore.Images.Media.MIME_TYPE,
        MediaStore.Images.Media.WIDTH,
        MediaStore.Images.Media.HEIGHT
    )
    val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

    context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
        val wCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
        val hCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)

        while (cursor.moveToNext()) {
            val id = cursor.getLong(idCol)
            val name = cursor.getString(nameCol) ?: "image"
            val mime = cursor.getString(mimeCol) ?: "image/*"
            val w = cursor.getInt(wCol)
            val h = cursor.getInt(hCol)
            val contentUri = ContentUris.withAppendedId(collection, id)
            list.add(PhotoItem(id, contentUri, name, mime, w, h))
        }
    }
    list
}

private fun shareOriginalFile(context: Context, uri: Uri) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = context.contentResolver.getType(uri) ?: "image/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Отправить оригинал без сжатия"))
}
