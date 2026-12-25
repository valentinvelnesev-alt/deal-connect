@file:Suppress("DEPRECATION")

package com.dealands.connect.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dealands.connect.model.tr
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Qr {
    fun read(source: LuminanceSource): String? = runCatching {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    }.getOrNull()

    fun read(bitmap: Bitmap): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return read(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
    }

    fun read(context: Context, picture: Uri): String? = runCatching {
        fun open() = context.contentResolver.openInputStream(picture)
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, size) }
        // Большие фото уменьшаем: для кода хватает полутора тысяч точек.
        val less = BitmapFactory.Options().apply { inSampleSize = generateSequence(1) { it * 2 }.first { maxOf(size.outWidth, size.outHeight) / it <= 1600 } }
        open()?.use { BitmapFactory.decodeStream(it, null, less) }?.let(::read)
    }.getOrNull()

    /** `null`, если текст не помещается в код. */
    fun make(text: String): BitMatrix? = runCatching { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8")) }.getOrNull()
}

@Composable
fun QrPicture(code: BitMatrix, label: String, modifier: Modifier = Modifier) {
    Canvas(modifier.semantics { contentDescription = label }.aspectRatio(1f).background(Color.White, RoundedCornerShape(22.dp)).padding(20.dp)) {
        val step = size.width / code.width
        for (y in 0 until code.height) for (x in 0 until code.width) {
            // Чуть больше клетки, чтобы между соседними не было светлых щелей.
            if (code[x, y]) drawRect(Color(0xFF101217), Offset(x * step, y * step), Size(step + 0.6f, step + 0.6f))
        }
    }
}

/** Сканер QR-кода: камера или картинка из галереи. */
@Composable
fun Scanner(edges: Edges, close: () -> Unit, onFound: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasCamera = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var allowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var note by remember { mutableStateOf<String?>(null) }
    var finished by remember { mutableStateOf(false) }
    fun found(text: String) { if (!finished) { finished = true; onFound(text) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        if (!it) note = tr("Без камеры можно выбрать картинку с кодом", "Without the camera you can pick a picture of the code")
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picture ->
        if (picture != null) scope.launch {
            val text = withContext(Dispatchers.IO) { Qr.read(context, picture) }
            if (text != null) found(text) else note = tr("На картинке не видно QR-кода", "No QR code in this picture")
        }
    }
    LaunchedEffect(Unit) { if (hasCamera && !allowed) permission.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = close)

    Box(Modifier.fillMaxSize()) {
        Backdrop()
        SubPage(tr("QR-код", "QR code"), edges, close, scroll = false) {
            Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Box(
                    Modifier.weight(1f, fill = false).widthIn(max = 420.dp).aspectRatio(1f).clip(RoundedCornerShape(32.dp)).background(ink.card),
                    contentAlignment = Alignment.Center,
                ) {
                    if (allowed && hasCamera) CameraView({ found(it) }) { note = tr("Камера сейчас занята", "The camera is busy") }
                    else Glyph(Icon.Qr, ink.ink3, 72.dp, 1.4f)
                }
                Words(note ?: tr("Наведите камеру на код", "Point the camera at the code"), text(15, ink.ink2, FontWeight.Medium), center = true)
            }
            Wide(tr("Выбрать картинку", "Choose a picture"), Modifier.padding(bottom = edges.base + 16.dp), Icon.Picture) { runCatching { gallery.launch("image/*") } }
        }
    }
}

@Composable
private fun CameraView(onFound: (String) -> Unit, onFail: () -> Unit) {
    var ratio by remember { mutableStateOf(1f) }
    AndroidView(
        factory = { context -> CameraPreview(context, onFound, onFail) { ratio = it } },
        onRelease = { it.release() },
        // Кадр вытянут, а окно квадратное: лишнее уходит за края, но пропорции не искажаются.
        modifier = Modifier.fillMaxSize().graphicsLayer { if (ratio < 1f) scaleY = 1 / ratio else scaleX = ratio },
    )
}

/** Старый интерфейс камеры выбран намеренно: он одинаково работает на всех телефонах с Android 6. */
private class CameraPreview(context: Context, val onFound: (String) -> Unit, val onFail: () -> Unit, val onRatio: (Float) -> Unit) :
    TextureView(context), TextureView.SurfaceTextureListener {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("camera").apply { start() }
    private val worker = Handler(thread.looper)
    private var camera: Camera? = null
    @Volatile private var closed = false

    init { surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        val turn = when ((context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        worker.post { runCatching { start(surface, turn) }.onFailure { main.post { if (!closed) onFail() } } }
    }

    private fun start(surface: SurfaceTexture, turn: Int) {
        if (closed || camera != null) return
        val info = Camera.CameraInfo()
        val index = (0 until Camera.getNumberOfCameras()).firstOrNull { Camera.getCameraInfo(it, info); info.facing == Camera.CameraInfo.CAMERA_FACING_BACK } ?: 0
        Camera.getCameraInfo(index, info)
        val device = Camera.open(index)
        camera = device
        val angle = if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) (720 - info.orientation - turn) % 360 else (info.orientation - turn + 360) % 360
        val settings = device.parameters
        // Кадр побольше читается лучше, но слабому телефону хватает 1280 точек.
        val size = settings.supportedPreviewSizes.filter { it.width <= 1300 }.maxByOrNull { it.width * it.height } ?: settings.previewSize
        settings.setPreviewSize(size.width, size.height)
        listOf(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE, Camera.Parameters.FOCUS_MODE_AUTO).firstOrNull { it in settings.supportedFocusModes.orEmpty() }?.let { settings.focusMode = it }
        device.parameters = settings
        device.setDisplayOrientation(angle)
        device.setPreviewTexture(surface)
        device.startPreview()
        main.post { onRatio(if (angle % 180 == 0) size.width.toFloat() / size.height else size.height.toFloat() / size.width) }
        next(device, size.width, size.height)
    }

    /** Следующий кадр просим только после разбора прошлого: очередь не копится. */
    private fun next(device: Camera, width: Int, height: Int) {
        if (closed) return
        device.setOneShotPreviewCallback { data, _ ->
            if (closed || data == null) return@setOneShotPreviewCallback
            val text = Qr.read(PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false))
            if (text != null) main.post { if (!closed) onFound(text) } else worker.postDelayed({ runCatching { next(device, width, height) } }, 60)
        }
    }

    fun release() {
        if (closed) return
        closed = true
        worker.post {
            runCatching { camera?.setOneShotPreviewCallback(null); camera?.stopPreview() }
            runCatching { camera?.release() }
            camera = null
            thread.quitSafely()
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { release(); return true }
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
