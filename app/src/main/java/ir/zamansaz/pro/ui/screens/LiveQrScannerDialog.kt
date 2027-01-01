package ir.zamansaz.pro.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import ir.zamansaz.pro.ui.theme.TealNeon
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun LiveQrScannerDialog(
    title: String = "اسکن زنده QR کد",
    onScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permLauncher.launch(Manifest.permission.CAMERA)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF0E1624),
            border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.QrCodeScanner, null, tint = TealNeon, modifier = Modifier.size(20.dp))
                        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, null, tint = Color(0xFF94A3B8))
                    }
                }

                if (!hasPermission) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("برای اسکن زنده QR، مجوز دوربین لازم است.", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                        Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("دادن مجوز دوربین")
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        Camera2QrPreview(onDecoded = onScanned)
                        // Viewfinder overlay frame
                        Surface(
                            modifier = Modifier.size(190.dp),
                            color = Color.Transparent,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(2.dp, TealNeon)
                        ) {}
                    }
                    Text(
                        "دوربین را روبه‌روی QR کد لینک slipnet:// یا VLESS بگیرید...",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun Camera2QrPreview(onDecoded: (String) -> Unit) {
    val context = LocalContext.current
    val delivered = remember { AtomicBoolean(false) }
    val currentOnDecoded by rememberUpdatedState(onDecoded)

    var cameraDevice by remember { mutableStateOf<CameraDevice?>(null) }
    var captureSession by remember { mutableStateOf<CameraCaptureSession?>(null) }
    var imageReader by remember { mutableStateOf<ImageReader?>(null) }
    val bgThread = remember { HandlerThread("ZurvanQrCam").apply { start() } }
    val bgHandler = remember { Handler(bgThread.looper) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { captureSession?.close() }
            runCatching { cameraDevice?.close() }
            runCatching { imageReader?.close() }
            runCatching { bgThread.quitSafely() }
        }
    }

    AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
                        val camId = cm.cameraIdList.firstOrNull { id ->
                            cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                        } ?: cm.cameraIdList.firstOrNull() ?: return

                        val reader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
                        imageReader = reader
                        val zxing = MultiFormatReader()
                        var lastScanMs = 0L

                        reader.setOnImageAvailableListener({ ir ->
                            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
                            try {
                                val now = System.currentTimeMillis()
                                if (delivered.get() || now - lastScanMs < 220L) return@setOnImageAvailableListener
                                lastScanMs = now
                                val plane = img.planes[0]
                                val buf = plane.buffer
                                val bytes = ByteArray(buf.remaining())
                                buf.get(bytes)
                                val src = PlanarYUVLuminanceSource(bytes, plane.rowStride, img.height, 0, 0, img.width, img.height, false)
                                val bmp = BinaryBitmap(HybridBinarizer(src))
                                val text = runCatching { zxing.decodeWithState(bmp).text }.getOrNull()
                                if (!text.isNullOrBlank() && delivered.compareAndSet(false, true)) {
                                    post { currentOnDecoded(text.trim()) }
                                }
                            } finally {
                                img.close()
                                zxing.reset()
                            }
                        }, bgHandler)

                        runCatching {
                            cm.openCamera(camId, object : CameraDevice.StateCallback() {
                                override fun onOpened(camera: CameraDevice) {
                                    cameraDevice = camera
                                    surfaceTexture.setDefaultBufferSize(640, 480)
                                    val previewSurface = Surface(surfaceTexture)
                                    val targets = listOf(previewSurface, reader.surface)
                                    runCatching {
                                        @Suppress("DEPRECATION")
                                        camera.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
                                            override fun onConfigured(session: CameraCaptureSession) {
                                                captureSession = session
                                                val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                                    addTarget(previewSurface)
                                                    addTarget(reader.surface)
                                                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                                }
                                                runCatching { session.setRepeatingRequest(req.build(), null, bgHandler) }
                                            }

                                            override fun onConfigureFailed(session: CameraCaptureSession) {}
                                        }, bgHandler)
                                    }
                                }

                                override fun onDisconnected(camera: CameraDevice) {
                                    camera.close()
                                }

                                override fun onError(camera: CameraDevice, error: Int) {
                                    camera.close()
                                }
                            }, bgHandler)
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}
