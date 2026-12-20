package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.KeystoreCryptoManager
import com.example.p2p.BusinessQrCard
import com.example.p2p.PeerIdentityCard
import com.example.ui.components.GlassCard
import com.example.ui.components.PresenceAvatar
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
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
    myBusinessCard: BusinessQrCard? = null,
    onBack: () -> Unit,
    onImportPeer: (PeerIdentityCard, openChat: Boolean) -> Unit,
    onOpenBusiness: (BusinessQrCard, openChat: Boolean) -> Unit = { _, _ -> }
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showScanner by remember { mutableStateOf(false) }
    var showBusinessQr by remember { mutableStateOf(false) }
    var scannedCard by remember { mutableStateOf<PeerIdentityCard?>(null) }
    var scannedBusiness by remember { mutableStateOf<BusinessQrCard?>(null) }
    var manualUriInput by remember { mutableStateOf("") }
    var scanFeedback by remember { mutableStateOf<String?>(null) }
    var isErrorFeedback by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }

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
            isErrorFeedback = true
            scanFeedback = "Camera permission is needed for live scanning. You can scan from gallery or paste a peer link below."
        }
    }

    val galleryQrLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            val image = InputImage.fromFilePath(context, uri)
            val scanner = BarcodeScanning.getClient()
            scanner.process(image)
                .addOnSuccessListener { barcodes ->
                    val raw = barcodes.firstOrNull()?.rawValue.orEmpty()
                    val parsedPeer = if (raw.isNotBlank()) PeerIdentityCard.fromQrString(raw) else null
                    val parsedBiz = if (raw.isNotBlank() && parsedPeer == null) BusinessQrCard.fromQrString(raw) else null
                    when {
                        parsedPeer != null -> {
                            scannedCard = parsedPeer
                            scannedBusiness = null
                            isErrorFeedback = false
                            scanFeedback = "Resolved peer identity: @${parsedPeer.username}"
                        }
                        parsedBiz != null -> {
                            scannedBusiness = parsedBiz
                            scannedCard = null
                            isErrorFeedback = false
                            scanFeedback = "Resolved business profile: ${parsedBiz.companyName}"
                        }
                        else -> {
                            isErrorFeedback = true
                            scanFeedback = if (raw.isBlank()) {
                                "No QR code found in the selected image."
                            } else {
                                "Selected QR code is not a TOGETHER peer or business card."
                            }
                        }
                    }
                }
                .addOnFailureListener {
                    isErrorFeedback = true
                    scanFeedback = "Could not decode QR from that image."
                }
                .addOnCompleteListener {
                    scanner.close()
                }
        } catch (_: Exception) {
            isErrorFeedback = true
            scanFeedback = "Failed to open selected image."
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
                    onClick = {
                        showScanner = false
                        torchEnabled = false
                    },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.Default.QrCode2, contentDescription = null) },
                    modifier = Modifier.testTag("qr_tab_my_code")
                ) {
                    Text("My QR Code", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    Text("Scan Peer QR", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (!showScanner) {
                if (myBusinessCard != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !showBusinessQr,
                            onClick = { showBusinessQr = false },
                            label = { Text("Personal QR") },
                            modifier = Modifier.testTag("qr_mode_personal")
                        )
                        FilterChip(
                            selected = showBusinessQr,
                            onClick = { showBusinessQr = true },
                            label = { Text("Business QR") },
                            modifier = Modifier.testTag("qr_mode_business")
                        )
                    }
                }
                if (showBusinessQr && myBusinessCard != null) {
                    val bizUri = remember(myBusinessCard) { myBusinessCard.toQrUri() }
                    val bizBitmap = remember(bizUri) { generateQrBitmap(bizUri, 640) }
                    GlassCard(accentBorder = AquaTeal.copy(alpha = 0.6f)) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PresenceAvatar(myBusinessCard.companyName, "#0D9488", true, 56.dp)
                            Text(
                                text = myBusinessCard.companyName,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    if (myBusinessCard.category.isNotBlank()) append("${myBusinessCard.category} • ")
                                    append("#${myBusinessCard.togetherNumber.ifBlank { myBusinessCard.ownerUid }}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = AquaTeal
                            )
                            if (bizBitmap != null) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = Color.White,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                ) {
                                    Image(
                                        bitmap = bizBitmap.asImageBitmap(),
                                        contentDescription = "Your TOGETHER business QR code",
                                        modifier = Modifier
                                            .size(230.dp)
                                            .padding(12.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Public business card only • No private tokens included",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(bizUri))
                                        isErrorFeedback = false
                                        scanFeedback = "Copied your Business QR link to clipboard."
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, bizUri)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Business QR"))
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                } else if (myCard == null) {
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
                                text = "@${myCard.username} • #${myCard.togetherNumber.ifBlank { myCard.uid }}",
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
                                        isErrorFeedback = false
                                        scanFeedback = "Copied your TOGETHER identity link to clipboard."
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, qrUri)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share TOGETHER Identity"))
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            } else {
                GlassCard(accentBorder = AquaTeal) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Scan Friend's QR Code",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Align a TOGETHER QR code inside the frame or pick a QR screenshot from your gallery.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (hasCameraPermission) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(260.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.Black)
                            ) {
                                QrCameraScannerView(
                                    torchEnabled = torchEnabled,
                                    onQrDetected = { raw ->
                                        val parsedPeer = PeerIdentityCard.fromQrString(raw)
                                        val parsedBiz = if (parsedPeer == null) BusinessQrCard.fromQrString(raw) else null
                                        when {
                                            parsedPeer != null -> {
                                                scannedCard = parsedPeer
                                                scannedBusiness = null
                                                isErrorFeedback = false
                                                scanFeedback = "Verified peer identity: @${parsedPeer.username}"
                                            }
                                            parsedBiz != null -> {
                                                scannedBusiness = parsedBiz
                                                scannedCard = null
                                                isErrorFeedback = false
                                                scanFeedback = "Verified business profile: ${parsedBiz.companyName}"
                                            }
                                            else -> {
                                                isErrorFeedback = true
                                                scanFeedback = "Scanned QR is not a TOGETHER peer or business card."
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                                QrViewfinderOverlay(modifier = Modifier.fillMaxSize())
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp)
                                ) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(34.dp))
                                    Text(
                                        text = "Camera permission is required for live QR scanning.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Button(
                                        onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("Grant Camera Permission")
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { torchEnabled = !torchEnabled },
                                enabled = hasCameraPermission,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("qr_torch_button")
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                                    contentDescription = if (torchEnabled) "Turn flashlight off" else "Turn flashlight on",
                                    tint = if (torchEnabled) AquaTeal else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (torchEnabled) "Torch On" else "Flashlight",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    galleryQrLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("qr_gallery_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    tint = ElectricIndigo,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("From Gallery", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // Paste fallback for testing across devices without camera or via clipboard
                GlassCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Or Import from Copied Link", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(
                            value = manualUriInput,
                            onValueChange = { manualUriInput = it },
                            placeholder = { Text("together://peer?... or together://business?...") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("qr_manual_uri_input")
                        )
                        Button(
                            onClick = {
                                val parsedPeer = PeerIdentityCard.fromQrString(manualUriInput)
                                val parsedBiz = if (parsedPeer == null) BusinessQrCard.fromQrString(manualUriInput) else null
                                when {
                                    parsedPeer != null -> {
                                        scannedCard = parsedPeer
                                        scannedBusiness = null
                                        isErrorFeedback = false
                                        scanFeedback = "Loaded peer @${parsedPeer.username}"
                                    }
                                    parsedBiz != null -> {
                                        scannedBusiness = parsedBiz
                                        scannedCard = null
                                        isErrorFeedback = false
                                        scanFeedback = "Loaded business ${parsedBiz.companyName}"
                                    }
                                    else -> {
                                        isErrorFeedback = true
                                        scanFeedback = "Invalid TOGETHER peer or business QR link."
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("qr_manual_import_button")
                        ) {
                            Text("Resolve Identity")
                        }
                    }
                }
            }

            if (!scanFeedback.isNullOrBlank()) {
                val feedbackTint = if (isErrorFeedback) CoralRose else AquaTeal
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = feedbackTint.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = scanFeedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = feedbackTint,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            scannedCard?.let { peer ->
                GlassCard(accentBorder = EmeraldLive) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PresenceAvatar(peer.displayName, peer.avatarColorHex, true, 48.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = peer.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "@${peer.username} • #${peer.togetherNumber.ifBlank { peer.uid }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = AquaTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save Contact", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = { onImportPeer(peer, true) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start Chat", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            scannedBusiness?.let { biz ->
                GlassCard(accentBorder = AquaTeal) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PresenceAvatar(biz.companyName, "#0D9488", true, 48.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = biz.companyName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    if (biz.category.isNotBlank()) append("${biz.category} • ")
                                    append("#${biz.togetherNumber.ifBlank { biz.ownerUid }}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = AquaTeal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (biz.verifiedBadge) "Verified Business Profile" else "Public Business Profile",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldLive
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { onOpenBusiness(biz, false) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("qr_open_business_storefront")
                        ) {
                            Text("View Business", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = { onOpenBusiness(biz, true) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("qr_message_business_button")
                        ) {
                            Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Message", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrViewfinderOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val boxSide = minOf(size.width, size.height) * 0.62f
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) / 2f
        val right = left + boxSide
        val bottom = top + boxSide
        val cornerLen = boxSide * 0.18f
        val stroke = 4.dp.toPx()
        val color = Color(0xFF2DD4BF)

        // Top-left
        drawLine(color, Offset(left, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
        drawLine(color, Offset(left, top), Offset(left, top + cornerLen), stroke, StrokeCap.Round)
        // Top-right
        drawLine(color, Offset(right - cornerLen, top), Offset(right, top), stroke, StrokeCap.Round)
        drawLine(color, Offset(right, top), Offset(right, top + cornerLen), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(color, Offset(left, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
        drawLine(color, Offset(left, bottom - cornerLen), Offset(left, bottom), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(color, Offset(right - cornerLen, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
        drawLine(color, Offset(right, bottom - cornerLen), Offset(right, bottom), stroke, StrokeCap.Round)
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun QrCameraScannerView(
    torchEnabled: Boolean,
    onQrDetected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    var lastDecoded by remember { mutableStateOf("") }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(torchEnabled, boundCamera) {
        try {
            if (boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                boundCamera?.cameraControl?.enableTorch(torchEnabled)
            }
        } catch (_: Exception) {
        }
    }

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
                boundCamera = cameraProvider.bindToLifecycle(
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
                boundCamera?.cameraControl?.enableTorch(false)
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
