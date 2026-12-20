package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.CatalogJsonCodec
import com.example.data.SocialMediaCodec
import com.example.data.local.BusinessProductEntity
import com.example.data.local.BusinessProfileEntity
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive

private val CURRENCIES = listOf("USD", "PKR", "GBP", "EUR", "SAR", "AED")
private val STOCK_STATUSES = listOf("IN_STOCK" to "In Stock", "LIMITED" to "Limited", "OUT_OF_STOCK" to "Out of Stock")

@Composable
fun ProductEditorDialog(
    initial: BusinessProductEntity?,
    ownerUid: String,
    businessName: String,
    nextSortOrder: Int,
    onSave: (BusinessProductEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var description by remember { mutableStateOf(initial?.description.orEmpty()) }
    var priceText by remember { mutableStateOf(initial?.price?.takeIf { it > 0 }?.toString().orEmpty()) }
    var currency by remember { mutableStateOf(initial?.currency ?: "USD") }
    var category by remember { mutableStateOf(initial?.category ?: "General") }
    var sku by remember { mutableStateOf(initial?.sku.orEmpty()) }
    var stockStatus by remember { mutableStateOf(initial?.stockStatus ?: "IN_STOCK") }
    var stockQtyText by remember { mutableStateOf((initial?.stockQty ?: 10).toString()) }
    var variantsText by remember { mutableStateOf(CatalogJsonCodec.decodeStringList(initial?.variantsJson.orEmpty()).joinToString(", ")) }
    var published by remember { mutableStateOf(initial?.published ?: true) }
    val encodedImages = remember {
        mutableStateListOf<String>().apply {
            addAll(CatalogJsonCodec.decodeStringList(initial?.imagesJson.orEmpty()))
        }
    }

    val multiImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        uris.take(5 - encodedImages.size).forEach { uri ->
            val b64 = SocialMediaCodec.compressImageUriToThumbnailBase64(context, uri, maxDimPx = 640)
            if (b64.isNotBlank()) {
                encodedImages.add("b64:$b64")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Catalog Product" else "Edit Product") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(100) },
                    label = { Text("Product / Service Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("product_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(1000) },
                    label = { Text("Description") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("product_desc_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(12) },
                        label = { Text("Price *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("product_price_input")
                    )
                    OutlinedTextField(
                        value = stockQtyText,
                        onValueChange = { stockQtyText = it.filter { ch -> ch.isDigit() }.take(6) },
                        label = { Text("Stock Qty") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.7f)
                    )
                }

                Text("Currency", style = MaterialTheme.typography.labelMedium, color = AquaTeal)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(CURRENCIES) { cur ->
                        FilterChip(
                            selected = currency == cur,
                            onClick = { currency = cur },
                            label = { Text(cur) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it.take(40) },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = sku,
                        onValueChange = { sku = it.take(40) },
                        label = { Text("SKU / Code") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }

                Text("Availability", style = MaterialTheme.typography.labelMedium, color = ElectricIndigo)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(STOCK_STATUSES) { (code, label) ->
                        FilterChip(
                            selected = stockStatus == code,
                            onClick = { stockStatus = code },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = variantsText,
                    onValueChange = { variantsText = it.take(300) },
                    label = { Text("Variants (comma-separated, e.g. S, M, L)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = {
                        multiImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = encodedImages.size < 5,
                    modifier = Modifier.fillMaxWidth().testTag("product_add_images_button")
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Product Photos (${encodedImages.size}/5)")
                }

                if (encodedImages.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(encodedImages) { raw ->
                            val bmp = remember(raw) {
                                if (raw.startsWith("b64:")) decodeBase64Bitmap(raw.removePrefix("b64:")) else null
                            }
                            Box(modifier = Modifier.size(68.dp)) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Product image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize().clip(RoundedCornerShape(8.dp))
                                    )
                                }
                                IconButton(
                                    onClick = { encodedImages.remove(raw) },
                                    modifier = Modifier.align(Alignment.TopEnd)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Remove image", tint = CoralRose, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Published in Storefront", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = published, onCheckedChange = { published = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val priceVal = priceText.toDoubleOrNull() ?: 0.0
                    val qtyVal = stockQtyText.toIntOrNull() ?: 0
                    val variantsList = variantsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    onSave(
                        BusinessProductEntity(
                            productId = initial?.productId.orEmpty(),
                            businessOwnerUid = ownerUid,
                            businessName = businessName,
                            name = name.trim(),
                            description = description.trim(),
                            price = priceVal,
                            currency = currency,
                            category = category.trim().ifBlank { "General" },
                            sku = sku.trim(),
                            stockStatus = stockStatus,
                            stockQty = qtyVal,
                            variantsJson = CatalogJsonCodec.encodeStringList(variantsList),
                            imagesJson = CatalogJsonCodec.encodeStringList(encodedImages.toList()),
                            published = published,
                            sortOrder = initial?.sortOrder ?: nextSortOrder,
                            inquiryCount = initial?.inquiryCount ?: 0,
                            viewCount = initial?.viewCount ?: 0,
                            createdAtMs = initial?.createdAtMs ?: System.currentTimeMillis(),
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("product_save_button")
            ) {
                Text(if (initial == null) "Add Product" else "Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ProductDetailDialog(
    product: BusinessProductEntity,
    businessProfile: BusinessProfileEntity?,
    isOwner: Boolean,
    onAskAboutProduct: (note: String) -> Unit,
    onShareToChat: () -> Unit,
    onDismiss: () -> Unit
) {
    val images = remember(product.imagesJson) { CatalogJsonCodec.decodeStringList(product.imagesJson) }
    val variants = remember(product.variantsJson) { CatalogJsonCodec.decodeStringList(product.variantsJson) }
    var selectedVariant by remember { mutableStateOf(variants.firstOrNull().orEmpty()) }
    var inquiryNote by remember { mutableStateOf("Hi! Is this product available?") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(product.name, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Default.Storefront, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(14.dp))
                    Text(
                        text = businessProfile?.companyName?.ifBlank { product.businessName } ?: product.businessName.ifBlank { "Business" },
                        style = MaterialTheme.typography.labelMedium,
                        color = AquaTeal
                    )
                    if (businessProfile?.verifiedBadge == true) {
                        Icon(Icons.Default.Verified, contentDescription = "Verified", tint = EmeraldLive, modifier = Modifier.size(14.dp))
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (images.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(images) { raw ->
                            val bmp = remember(raw) {
                                if (raw.startsWith("b64:")) decodeBase64Bitmap(raw.removePrefix("b64:")) else null
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = product.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(220.dp)
                                        .height(160.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().height(120.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Inventory2, contentDescription = null, tint = ElectricIndigo, modifier = Modifier.size(44.dp))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = CatalogJsonCodec.formatPrice(product.price, product.currency),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldLive
                    )
                    val stockColor = when (product.stockStatus) {
                        "OUT_OF_STOCK" -> CoralRose
                        "LIMITED" -> AmberGold
                        else -> EmeraldLive
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = stockColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = product.stockStatus.replace("_", " "),
                            style = MaterialTheme.typography.labelSmall,
                            color = stockColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (product.sku.isNotBlank() || product.category.isNotBlank()) {
                    Text(
                        text = "Category: ${product.category}" + if (product.sku.isNotBlank()) " • SKU: ${product.sku}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (product.description.isNotBlank()) {
                    Text(product.description, style = MaterialTheme.typography.bodyMedium)
                }

                if (variants.isNotEmpty()) {
                    Text("Options", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(variants) { v ->
                            FilterChip(
                                selected = selectedVariant == v,
                                onClick = { selectedVariant = v },
                                label = { Text(v) }
                            )
                        }
                    }
                }

                if (!isOwner) {
                    OutlinedTextField(
                        value = inquiryNote,
                        onValueChange = { inquiryNote = it.take(240) },
                        label = { Text("Message to business") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("product_inquiry_note_input")
                    )
                }
            }
        },
        confirmButton = {
            if (!isOwner) {
                Button(
                    onClick = {
                        val composed = buildString {
                            append(inquiryNote.trim())
                            if (selectedVariant.isNotBlank()) append(" [Option: $selectedVariant]")
                        }
                        onAskAboutProduct(composed)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AquaTeal, contentColor = Color.Black),
                    modifier = Modifier.testTag("product_message_business_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Message Business")
                }
            } else {
                Button(onClick = onShareToChat, modifier = Modifier.testTag("product_share_chat_button")) {
                    Text("Share in Chat")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
