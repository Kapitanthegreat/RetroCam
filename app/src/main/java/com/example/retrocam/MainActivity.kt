package com.example.retrocam

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.MediaStore
import android.view.Surface
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

data class RetroPreset(val id: Int, val label: String, val tag: String)

val retroPresets = listOf(
    RetroPreset(0, "SLR INSTANT", "Creamy"),
    RetroPreset(1, "DCR / VHS", "YIQ Tape"),
    RetroPreset(2, "4008N '04", "Flip Phone"),
    RetroPreset(3, "SUPER 8", "8mm Film"),
    RetroPreset(4, "CLASSIC M", "Leica"),
    RetroPreset(5, "FX400", "Superia"),
    RetroPreset(6, "TOY F", "Disposable"),
    RetroPreset(7, "DIGI CCD", "2003 CCD"),
    RetroPreset(8, "PIX '98", "Dot Matrix"),
    RetroPreset(9, "88B NOIR", "Tri-X 400"),
    RetroPreset(10, "KODACHROME", "Slide '64"),
    RetroPreset(11, "CINESTILL", "800T Halo"),
    RetroPreset(12, "SX-70", "Polaroid"),
    RetroPreset(13, "PORTRA 400", "Golden"),
    RetroPreset(14, "VELVIA 50", "Vivid"),
    RetroPreset(15, "MINI DV '99", "Camcorder")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val requestPermission = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermission.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }

        setContent {
            MinimalRetroCameraScreen()
        }
    }
}

@Composable
fun MinimalRetroCameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val shaderProcessor = remember { RetroSurfaceProcessor(context) }
    DisposableEffect(Unit) {
        onDispose { shaderProcessor.release() }
    }

    var selectedPreset by remember { mutableIntStateOf(0) }
    var isVideoMode by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedPreset) { shaderProcessor.setPreset(selectedPreset) }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordSeconds = 0
            while (isRecording) {
                delay(1000L)
                recordSeconds++
            }
        }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    LaunchedEffect(useFrontCamera) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setTargetRotation(Surface.ROTATION_0)
                .build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
            val imgCap = ImageCapture.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setTargetRotation(Surface.ROTATION_0)
                .build()
            val recorder = Recorder.Builder()
                .setAspectRatio(AspectRatio.RATIO_4_3)
                .setQualitySelector(QualitySelector.from(Quality.HD))
                .build()
            val vidCap = VideoCapture.withOutput(recorder).apply {
                targetRotation = Surface.ROTATION_0
            }

            imageCapture = imgCap
            videoCapture = vidCap

            val effect = object : CameraEffect(
                PREVIEW or VIDEO_CAPTURE or IMAGE_CAPTURE,
                shaderProcessor.glExecutor,
                shaderProcessor,
                { it.printStackTrace() }
            ) {}

            val useCaseGroup = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(imgCap)
                .addUseCase(vidCap)
                .addEffect(effect)
                .build()

            val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, useCaseGroup)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { previewView }
        )

        if (isRecording) {
            val mins = recordSeconds / 60
            val secs = recordSeconds % 60
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFFD32F2F),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 14.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "REC  %02d:%02d", mins, secs),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                items(retroPresets.size) { index ->
                    val preset = retroPresets[index]
                    val isSelected = selectedPreset == preset.id
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) Color(0xFFFFD54F) else Color(0xFF262626),
                        modifier = Modifier.clickable { selectedPreset = preset.id }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = preset.label,
                                color = if (isSelected) Color.Black else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = preset.tag,
                                color = if (isSelected) Color.Black.copy(alpha = 0.7f) else Color.Gray,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "PHOTO",
                    color = if (!isVideoMode) Color(0xFFFFD54F) else Color.Gray,
                    fontSize = 13.sp,
                    fontWeight = if (!isVideoMode) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.clickable(enabled = !isRecording) { isVideoMode = false }
                )
                Text(
                    text = "VIDEO",
                    color = if (isVideoMode) Color(0xFFFFD54F) else Color.Gray,
                    fontSize = 13.sp,
                    fontWeight = if (isVideoMode) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.clickable(enabled = !isRecording) { isVideoMode = true }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF262626),
                    modifier = Modifier
                        .size(48.dp)
                        .clickable {
                            val intent = Intent(Intent.ACTION_VIEW).apply { type = "image/*" }
                            context.startActivity(intent)
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("PIC", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                val innerSize by animateDpAsState(if (isRecording) 30.dp else 60.dp, label = "shutterSize")
                val innerCorner by animateDpAsState(if (isRecording) 8.dp else 30.dp, label = "shutterCorner")

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .border(3.dp, Color.White, CircleShape)
                        .clickable {
                            if (!isVideoMode) {
                                val imgCap = imageCapture ?: return@clickable
                                val name = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US)
                                    .format(System.currentTimeMillis())
                                val contentValues = ContentValues().apply {
                                    put(MediaStore.MediaColumns.DISPLAY_NAME, "RETRO_$name")
                                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                                    put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/RetroCam")
                                }
                                val outputOptions = ImageCapture.OutputFileOptions.Builder(
                                    context.contentResolver,
                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                    contentValues
                                ).build()

                                imgCap.takePicture(
                                    outputOptions,
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                            Toast.makeText(context, "Saved to Gallery", Toast.LENGTH_SHORT).show()
                                        }
                                        override fun onError(exc: ImageCaptureException) {
                                            Toast.makeText(context, "Error: ${exc.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            } else {
                                val vidCap = videoCapture ?: return@clickable
                                if (isRecording) {
                                    activeRecording?.stop()
                                    activeRecording = null
                                    isRecording = false
                                } else {
                                    val name = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US)
                                        .format(System.currentTimeMillis())
                                    val contentValues = ContentValues().apply {
                                        put(MediaStore.MediaColumns.DISPLAY_NAME, "VHS_$name")
                                        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                                        put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/RetroCam")
                                    }
                                    val outputOptions = MediaStoreOutputOptions.Builder(
                                        context.contentResolver,
                                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                                    ).setContentValues(contentValues).build()

                                    activeRecording = vidCap.output
                                        .prepareRecording(context, outputOptions)
                                        .withAudioEnabled()
                                        .start(ContextCompat.getMainExecutor(context)) { event ->
                                            if (event is VideoRecordEvent.Finalize && !event.hasError()) {
                                                Toast.makeText(context, "Video saved to Gallery", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    isRecording = true
                                }
                            }
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .size(innerSize)
                            .clip(RoundedCornerShape(innerCorner))
                            .background(if (isVideoMode) Color(0xFFE53935) else Color.White)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = Color(0xFF262626),
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(enabled = !isRecording) { useFrontCamera = !useFrontCamera }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("FLIP", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
