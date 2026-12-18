package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.KeystoreCryptoManager
import com.example.p2p.PeerIdentityCard
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors

@Composable
fun QrDiscoveryScreen(
    myCard: PeerIdentityCard?,
    onBack: () -> Unit,
    onImportPeer: (PeerIdentityCard, openChat: Boolean) -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showScanner by remember { mutableStateOf(false) }
    var scannedCard by remember { mutableStateOf<PeerIdentityCard?>(null) }
    var manualUriInput by remember { mutableStateOf("") }
    var scanFeedback by remember { mutableStateOf<String?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            scanFeedback = "Camera permission is needed to scan QR codes. You can also paste a peer link below."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("qr_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text("QR Identity & Discovery", style = MaterialTheme.typography.titleLarge)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !showScanner,
                    onClick = { showScanner = false },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.Default.QrCode2, contentDescription = null) },
                    modifier = Modifier.testTag("qr_tab_my_code")
                ) {
                    Text("My QR Code")
                }
                SegmentedButton(
                    selected = showScanner,
                    onClick = {
                        showScanner = true
                        if (!hasCameraPermission) {
                            cameraPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                    modifier = Modifier.testTag("qr_tab_scanner")
                ) {
                    Text("Scan Peer QR")
                }
            }

            if (!showScanner) {
                if (myCard == null) {
                    Text("Loading your identity card...", style = MaterialTheme.typography.bodyMedium)
                } else {
                    val qrUri = remember(myCard) { myCard.toQrUri() }
                    val qrBitmap = remember(qrUri) { generateQrBitmap(qrUri, 640) }
                    val fingerprint = remember(myCard.ecdhPublicKey) {
                        KeystoreCryptoManager.formatPublicKeyFingerprint(myCard.ecdhPublicKey)
                    }

                    GlassCard(accentBorder = ElectricIndigo.copy(alpha = 0.55f)) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PresenceAvatar(myCard.displayName, myCard.avatarColorHex, true, 56.dp)
                            Text(myCard.displayName, style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "@${myCard.username} • ${myCard.uid}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AquaTeal
                            )
                            if (qrBitmap != null) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color.White,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                ) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = "Your TOGETHER QR identity code",
                                        modifier = Modifier
                                            .size(230.dp)
                                            .padding(12.dp)
                                    )
                                }
                            }
                            Text(
                                text = "E2EE Key: $fingerprint",
                                style = MaterialTheme.typography.labelMedium,
                                color = EmeraldLive
                            )
                            if (myCard.lanIp.isNotBlank() && myCard.lanPort > 0) {
                                Text(
                                    text = "LAN Direct Endpoint: ${myCard.lanIp}:${myCard.lanPort}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(qrUri))
                                        scanFeedback = "Copied your TOGETHER identity link to clipboard."
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy Link")
                                }
                                Button(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, qrUri)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share TOGETHER Identity"))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share")
                                }
                            }
                        }
                    }
                }
            } else {
                if (hasCameraPermission) {
                    GlassCard(accentBorder = AquaTeal) {
                        Text("Point camera at a friend's TOGETHER QR code", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black)
                        ) {
                            QrCameraScannerView(
                                onQrDetected = { raw ->
                                    val parsed = PeerIdentityCard.fromQrString(raw)
                                    if (parsed != null) {
                                        scannedCard = parsed
                                        scanFeedback = "Verified peer identity: @${parsed.username}"
                                    } else {
                                        scanFeedback = "Scanned QR is not a TOGETHER peer card."
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                } else {
                    GlassCard {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(36.dp))
                            Text("Camera permission required for live QR scanning.")
                            Button(onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("Grant Camera Permission")
                            }
                        }
                    }
                }

                // Paste fallback for testing across devices without camera or via clipboard
                GlassCard {
                    Text("Or Import from Copied Peer Link", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = manualUriInput,
                        onValueChange = { manualUriInput = it },
                        placeholder = { Text("together://peer?uid=... or JSON") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("qr_manual_uri_input")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = {
                            val parsed = PeerIdentityCard.fromQrString(manualUriInput)
                            if (parsed != null) {
                                scannedCard = parsed
                                scanFeedback = "Loaded peer @${parsed.username}"
                            } else {
                                scanFeedback = "Invalid TOGETHER peer link or QR payload."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Import Peer Identity")
                    }
                }
            }

            if (!scanFeedback.isNullOrBlank()) {
                Text(
                    text = scanFeedback.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = AquaTeal
                )
            }

            scannedCard?.let { peer ->
                GlassCard(accentBorder = EmeraldLive) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PresenceAvatar(peer.displayName, peer.avatarColorHex, true, 48.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(peer.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("@${peer.username} • ${peer.uid}", style = MaterialTheme.typography.bodySmall, color = AquaTeal)
                            if (peer.ecdhPublicKey.isNotBlank()) {
                                Text(
                                    "Key: ${KeystoreCryptoManager.formatPublicKeyFingerprint(peer.ecdhPublicKey)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldLive
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { onImportPeer(peer, false) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Contact")
                        }
                        Button(
                            onClick = { onImportPeer(peer, true) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start Chat")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun QrCameraScannerView(
    onQrDetected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    var lastDecoded by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val cameraProvider = future.get()
                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    val mediaImage = imageProxy.image
                    if (mediaImage != null) {
                        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                        scanner.process(image)
                            .addOnSuccessListener { barcodes ->
                                val raw = barcodes.firstOrNull()?.rawValue.orEmpty()
                                if (raw.isNotBlank() && raw != lastDecoded) {
                                    lastDecoded = raw
                                    onQrDetected(raw)
                                }
                            }
                            .addOnCompleteListener { imageProxy.close() }
                    } else {
                        imageProxy.close()
                    }
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            } catch (_: Exception) {
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            try {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            } catch (_: Exception) {
            }
            scanner.close()
            analysisExecutor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
    return try {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp.setPixel(x, y, if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE)
            }
        }
        bmp
    } catch (_: Exception) {
        null
    }
}
