package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.UiState
import com.example.data.CatalogJsonCodec
import com.example.data.SocialMediaCodec
import com.example.data.local.BusinessProductEntity
import com.example.data.local.BusinessProfileEntity
import com.example.data.local.WorkDocumentEntity
import com.example.data.local.WorkSpreadsheetEntity
import com.example.data.local.WorkspaceFileEntity
import com.example.model.ChatThread
import com.example.model.ContactEntry
import com.example.model.WorkspaceRoom
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive

private val BUSINESS_TABS = listOf("Storefront", "Catalog", "Profile", "Chats", "Workspace", "Analytics", "Settings")

@Composable
fun BusinessHubScreen(
    currentUserId: String,
    myTogetherNumber: String,
    myCountryIso: String,
    businessProfile: BusinessProfileEntity?,
    publicBusinesses: List<BusinessProfileEntity>,
    myProducts: List<BusinessProductEntity>,
    storefrontProducts: List<BusinessProductEntity>,
    chats: List<ChatThread>,
    socialPostCount: Int,
    documents: List<WorkDocumentEntity>,
    spreadsheets: List<WorkSpreadsheetEntity>,
    files: List<WorkspaceFileEntity>,
    workspacesState: UiState<List<WorkspaceRoom>>,
    contacts: List<ContactEntry>,
    onSaveBusinessProfile: (BusinessProfileEntity) -> Unit,
    onSaveProduct: (BusinessProductEntity) -> Unit,
    onDeleteProduct: (BusinessProductEntity) -> Unit,
    onTogglePublished: (BusinessProductEntity, Boolean) -> Unit,
    onMoveProduct: (BusinessProductEntity, Int) -> Unit,
    onAskAboutProduct: (BusinessProductEntity, String) -> Unit,
    onShareProductToChat: (BusinessProductEntity, ChatThread) -> Unit,
    onOpenChat: (ChatThread) -> Unit,
    // Existing WorkHub callbacks preserved verbatim:
    onCreateDocument: (String) -> Unit,
    onOpenDocument: (String) -> Unit,
    onDeleteDocument: (String) -> Unit,
    onCreateSpreadsheet: (String) -> Unit,
    onOpenSpreadsheet: (String) -> Unit,
    onDeleteSpreadsheet: (String) -> Unit,
    onUploadFile: (Uri, String) -> Unit,
    onRenameFile: (WorkspaceFileEntity, String) -> Unit,
    onDeleteFile: (WorkspaceFileEntity) -> Unit,
    onCreateWorkspace: (String, List<String>) -> Unit,
    onOpenWorkspace: (String) -> Unit,
    onStartTeamMeeting: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var editingProduct by remember { mutableStateOf<BusinessProductEntity?>(null) }
    var showAddProduct by remember { mutableStateOf(false) }
    var detailProduct by remember { mutableStateOf<BusinessProductEntity?>(null) }
    var shareTargetProduct by remember { mutableStateOf<BusinessProductEntity?>(null) }

    if (showAddProduct || editingProduct != null) {
        ProductEditorDialog(
            initial = editingProduct,
            ownerUid = currentUserId,
            businessName = businessProfile?.companyName.orEmpty().ifBlank { "My Business" },
            nextSortOrder = myProducts.size,
            onSave = { prod ->
                onSaveProduct(prod)
                showAddProduct = false
                editingProduct = null
            },
            onDismiss = {
                showAddProduct = false
                editingProduct = null
            }
        )
    }

    detailProduct?.let { prod ->
        val profile = publicBusinesses.firstOrNull { it.ownerUid == prod.businessOwnerUid }
            ?: businessProfile?.takeIf { it.ownerUid == prod.businessOwnerUid }
        ProductDetailDialog(
            product = prod,
            businessProfile = profile,
            isOwner = prod.businessOwnerUid == currentUserId,
            onAskAboutProduct = { note ->
                onAskAboutProduct(prod, note)
                detailProduct = null
            },
            onShareToChat = {
                shareTargetProduct = prod
                detailProduct = null
            },
            onDismiss = { detailProduct = null }
        )
    }

    shareTargetProduct?.let { prod ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { shareTargetProduct = null },
            title = { Text("Share Product in Chat") },
            text = {
                if (chats.isEmpty()) {
                    Text("No active chats yet. Start a conversation first.")
                } else {
                    LazyColumn(modifier = Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(chats.take(20), key = { it.id }) { c ->
                            Surface(
                                onClick = {
                                    onShareProductToChat(prod, c)
                                    shareTargetProduct = null
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(c.title, modifier = Modifier.padding(12.dp), fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { shareTargetProduct = null }) { Text("Close") }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            edgePadding = 10.dp
        ) {
            BUSINESS_TABS.forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label, maxLines = 1) },
                    modifier = Modifier.testTag("biz_tab_${label.lowercase()}")
                )
            }
        }

        when (selectedTab) {
            0 -> StorefrontTab(
                products = storefrontProducts,
                businesses = publicBusinesses,
                onOpenProduct = { detailProduct = it }
            )
            1 -> CatalogManagerTab(
                hasBusinessProfile = businessProfile != null && businessProfile.companyName.isNotBlank(),
                products = myProducts,
                onOpenCreateProfile = { selectedTab = 2 },
                onAddProduct = { showAddProduct = true },
                onEditProduct = { editingProduct = it },
                onDeleteProduct = onDeleteProduct,
                onTogglePublished = onTogglePublished,
                onMoveProduct = onMoveProduct,
                onOpenDetail = { detailProduct = it }
            )
            2 -> BusinessProfileTab(
                ownerUid = currentUserId,
                myTogetherNumber = myTogetherNumber,
                myCountryIso = myCountryIso,
                profile = businessProfile,
                onSave = onSaveBusinessProfile
            )
            3 -> BusinessChatsTab(
                chats = chats,
                onOpenChat = onOpenChat
            )
            4 -> WorkHubScreen(
                businessProfile = businessProfile,
                documents = documents,
                spreadsheets = spreadsheets,
                files = files,
                workspacesState = workspacesState,
                contacts = contacts,
                onSaveBusinessProfile = { company, ind, web, email, desc ->
                    val base = businessProfile ?: BusinessProfileEntity(ownerUid = currentUserId)
                    onSaveBusinessProfile(
                        base.copy(
                            companyName = company,
                            industry = ind,
                            website = web,
                            contactEmail = email,
                            description = desc
                        )
                    )
                },
                onCreateDocument = onCreateDocument,
                onOpenDocument = onOpenDocument,
                onDeleteDocument = onDeleteDocument,
                onCreateSpreadsheet = onCreateSpreadsheet,
                onOpenSpreadsheet = onOpenSpreadsheet,
                onDeleteSpreadsheet = onDeleteSpreadsheet,
                onUploadFile = onUploadFile,
                onRenameFile = onRenameFile,
                onDeleteFile = onDeleteFile,
                onCreateWorkspace = onCreateWorkspace,
                onOpenWorkspace = onOpenWorkspace,
                onStartTeamMeeting = onStartTeamMeeting
            )
            5 -> BusinessAnalyticsTab(
                products = myProducts,
                socialPostCount = socialPostCount,
                docsCount = documents.size,
                sheetsCount = spreadsheets.size,
                filesCount = files.size
            )
            6 -> BusinessSettingsTab(
                profile = businessProfile,
                ownerUid = currentUserId,
                onSave = onSaveBusinessProfile
            )
        }
    }
}

@Composable
private fun StorefrontTab(
    products: List<BusinessProductEntity>,
    businesses: List<BusinessProfileEntity>,
    onOpenProduct: (BusinessProductEntity) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var inStockOnly by remember { mutableStateOf(false) }

    val categories = remember(products) {
        listOf("All") + products.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val filtered = remember(products, search, selectedCategory, inStockOnly) {
        val q = search.trim().lowercase()
        products.filter { p ->
            val matchCat = selectedCategory == "All" || p.category.equals(selectedCategory, ignoreCase = true)
            val matchStock = !inStockOnly || p.stockStatus != "OUT_OF_STOCK"
            val matchQ = q.isEmpty() || p.name.lowercase().contains(q) ||
                p.description.lowercase().contains(q) ||
                p.businessName.lowercase().contains(q) ||
                p.category.lowercase().contains(q)
            matchCat && matchStock && matchQ
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search products, categories, or businesses...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("storefront_search_input")
        )
        Spacer(modifier = Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(categories) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(cat) }
                )
            }
            item {
                FilterChip(
                    selected = inStockOnly,
                    onClick = { inStockOnly = !inStockOnly },
                    label = { Text("In Stock") }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Storefront, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(48.dp))
                    Text("No products in storefront yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Create a Business Profile and publish products in the Catalog tab to showcase your shop here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 80.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.productId }) { product ->
                    val biz = businesses.firstOrNull { it.ownerUid == product.businessOwnerUid }
                    val thumb = remember(product.imagesJson) {
                        val first = CatalogJsonCodec.decodeStringList(product.imagesJson).firstOrNull().orEmpty()
                        if (first.startsWith("b64:")) decodeBase64Bitmap(first.removePrefix("b64:")) else null
                    }
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenProduct(product) }
                            .testTag("storefront_product_${product.productId}")
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(126.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = product.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = ElectricIndigo, modifier = Modifier.size(36.dp))
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = when (product.stockStatus) {
                                        "OUT_OF_STOCK" -> CoralRose
                                        "LIMITED" -> AmberGold
                                        else -> EmeraldLive
                                    },
                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                ) {
                                    Text(
                                        text = when (product.stockStatus) {
                                            "OUT_OF_STOCK" -> "Sold Out"
                                            "LIMITED" -> "Low"
                                            else -> "In Stock"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Black,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(product.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = CatalogJsonCodec.formatPrice(product.price, product.currency),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldLive
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = biz?.companyName?.ifBlank { product.businessName } ?: product.businessName.ifBlank { product.category },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AquaTeal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (biz?.verifiedBadge == true) {
                                        Icon(Icons.Default.Verified, contentDescription = "Verified", tint = EmeraldLive, modifier = Modifier.size(12.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogManagerTab(
    hasBusinessProfile: Boolean,
    products: List<BusinessProductEntity>,
    onOpenCreateProfile: () -> Unit,
    onAddProduct: () -> Unit,
    onEditProduct: (BusinessProductEntity) -> Unit,
    onDeleteProduct: (BusinessProductEntity) -> Unit,
    onTogglePublished: (BusinessProductEntity, Boolean) -> Unit,
    onMoveProduct: (BusinessProductEntity, Int) -> Unit,
    onOpenDetail: (BusinessProductEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        if (!hasBusinessProfile) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = ElectricIndigo.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Optional Business Profile", fontWeight = FontWeight.Bold)
                        Text("Set up your business identity to appear in the public Storefront.", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = onOpenCreateProfile) { Text("Setup") }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("My Catalog (${products.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Button(onClick = onAddProduct, modifier = Modifier.testTag("catalog_add_product_button")) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Product")
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (products.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No products added yet. Tap Add Product to create your catalog.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 80.dp)) {
                items(products, key = { it.productId }) { p ->
                    val bmp = remember(p.imagesJson) {
                        val first = CatalogJsonCodec.decodeStringList(p.imagesJson).firstOrNull().orEmpty()
                        if (first.startsWith("b64:")) decodeBase64Bitmap(first.removePrefix("b64:")) else null
                    }
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().clickable { onOpenDetail(p) }
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                if (bmp != null) {
                                    Image(bitmap = bmp.asImageBitmap(), contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = AquaTeal)
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(CatalogJsonCodec.formatPrice(p.price, p.currency), color = EmeraldLive, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "${if (p.published) "Published" else "Hidden"} • ${p.stockStatus} • ${p.inquiryCount} inquiries",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (p.published) AquaTeal else AmberGold
                                )
                            }
                            Row {
                                IconButton(onClick = { onMoveProduct(p, -1) }) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onMoveProduct(p, 1) }) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onTogglePublished(p, !p.published) }) {
                                    Icon(
                                        if (p.published) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = if (p.published) "Hide product" else "Publish product",
                                        tint = if (p.published) AquaTeal else AmberGold,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = { onEditProduct(p) }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit product", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteProduct(p) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete product", tint = CoralRose, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BusinessProfileTab(
    ownerUid: String,
    myTogetherNumber: String,
    myCountryIso: String,
    profile: BusinessProfileEntity?,
    onSave: (BusinessProfileEntity) -> Unit
) {
    val context = LocalContext.current
    var companyName by remember(profile?.updatedAtMs) { mutableStateOf(profile?.companyName.orEmpty()) }
    var category by remember(profile?.updatedAtMs) { mutableStateOf(profile?.category ?: "Retail") }
    var industry by remember(profile?.updatedAtMs) { mutableStateOf(profile?.industry.orEmpty()) }
    var description by remember(profile?.updatedAtMs) { mutableStateOf(profile?.description.orEmpty()) }
    var address by remember(profile?.updatedAtMs) { mutableStateOf(profile?.addressOrArea.orEmpty()) }
    var hours by remember(profile?.updatedAtMs) { mutableStateOf(profile?.businessHours.orEmpty()) }
    var email by remember(profile?.updatedAtMs) { mutableStateOf(profile?.contactEmail.orEmpty()) }
    var phone by remember(profile?.updatedAtMs) { mutableStateOf(profile?.contactPhone.orEmpty()) }
    var website by remember(profile?.updatedAtMs) { mutableStateOf(profile?.website.orEmpty()) }
    var logoUri by remember(profile?.updatedAtMs) { mutableStateOf(profile?.logoUri.orEmpty()) }
    var coverUri by remember(profile?.updatedAtMs) { mutableStateOf(profile?.coverUri.orEmpty()) }

    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val b64 = SocialMediaCodec.compressImageUriToThumbnailBase64(context, uri, maxDimPx = 320)
            if (b64.isNotBlank()) logoUri = "b64:$b64"
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val b64 = SocialMediaCodec.compressImageUriToThumbnailBase64(context, uri, maxDimPx = 640)
            if (b64.isNotBlank()) coverUri = "b64:$b64"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Business, contentDescription = null, tint = AquaTeal)
                    Text("Separate Business Profile (Optional)", fontWeight = FontWeight.Bold)
                    if (profile?.verifiedBadge == true) {
                        Icon(Icons.Default.Verified, contentDescription = "Verified", tint = EmeraldLive, modifier = Modifier.size(16.dp))
                    }
                }
                Text(
                    "Normal personal accounts don't need a Business Profile. Linked to Together Number: ${if (myTogetherNumber.isNotBlank()) "$myCountryIso • $myTogetherNumber" else "Not claimed yet"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.weight(1f)
            ) { Text(if (logoUri.isNotBlank()) "Change Logo" else "Upload Logo") }
            OutlinedButton(
                onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.weight(1f)
            ) { Text(if (coverUri.isNotBlank()) "Change Cover" else "Upload Cover") }
        }

        OutlinedTextField(value = companyName, onValueChange = { companyName = it.take(80) }, label = { Text("Business Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("biz_name_input"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = category, onValueChange = { category = it.take(40) }, label = { Text("Category") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = industry, onValueChange = { industry = it.take(40) }, label = { Text("Industry") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(value = description, onValueChange = { description = it.take(600) }, label = { Text("About Your Business") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = address, onValueChange = { address = it.take(200) }, label = { Text("Address / Service Area") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = hours, onValueChange = { hours = it.take(120) }, label = { Text("Business Hours (e.g. Mon–Sat 9am–8pm)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = email, onValueChange = { email = it.take(120) }, label = { Text("Contact Email") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = phone, onValueChange = { phone = it.take(40) }, label = { Text("Business Phone") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(value = website, onValueChange = { website = it.take(200) }, label = { Text("Website URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Button(
            onClick = {
                onSave(
                    (profile ?: BusinessProfileEntity(ownerUid = ownerUid)).copy(
                        ownerUid = ownerUid,
                        companyName = companyName.trim(),
                        logoUri = logoUri,
                        coverUri = coverUri,
                        category = category.trim().ifBlank { "Retail" },
                        industry = industry.trim(),
                        description = description.trim(),
                        addressOrArea = address.trim(),
                        businessHours = hours.trim(),
                        contactEmail = email.trim(),
                        contactPhone = phone.trim(),
                        website = website.trim(),
                        togetherNumber = myTogetherNumber,
                        togetherCountryIso = myCountryIso,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            },
            enabled = companyName.isNotBlank(),
            modifier = Modifier.fillMaxWidth().testTag("biz_save_profile_button")
        ) {
            Text("Save Business Profile")
        }
        Spacer(modifier = Modifier.height(60.dp))
    }
}

@Composable
private fun BusinessChatsTab(
    chats: List<ChatThread>,
    onOpenChat: (ChatThread) -> Unit
) {
    if (chats.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(44.dp))
                Text("No business chats yet", style = MaterialTheme.typography.titleMedium)
                Text("Product inquiries sent via Message Business appear here with attached product cards.", style = MaterialTheme.typography.bodySmall)
            }
        }
    } else {
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chats, key = { it.id }) { c ->
                Card(modifier = Modifier.fillMaxWidth().clickable { onOpenChat(c) }) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(c.title, fontWeight = FontWeight.Bold)
                        Text(c.lastMessageText.ifBlank { "Tap to open conversation" }, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun BusinessAnalyticsTab(
    products: List<BusinessProductEntity>,
    socialPostCount: Int,
    docsCount: Int,
    sheetsCount: Int,
    filesCount: Int
) {
    val totalInquiries = products.sumOf { it.inquiryCount }
    val publishedCount = products.count { it.published }
    val outOfStock = products.count { it.stockStatus == "OUT_OF_STOCK" }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Analytics, contentDescription = null, tint = AquaTeal)
            Text("Business Snapshot (Live Data)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        MetricCard("Total Products", "${products.size} ($publishedCount published)", EmeraldLive)
        MetricCard("Product Inquiries", "$totalInquiries customer inquiries", AquaTeal)
        MetricCard("Out of Stock Items", "$outOfStock items need restocking", if (outOfStock > 0) AmberGold else EmeraldLive)
        MetricCard("Social Posts Created", "$socialPostCount posts", ElectricIndigo)
        MetricCard("Workspace Files", "$docsCount Docs • $sheetsCount Sheets • $filesCount Files", AquaTeal)
    }
}

@Composable
private fun MetricCard(label: String, value: String, accent: Color) {
    Card(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
private fun BusinessSettingsTab(
    profile: BusinessProfileEntity?,
    ownerUid: String,
    onSave: (BusinessProfileEntity) -> Unit
) {
    var publicVisible by remember(profile?.updatedAtMs) { mutableStateOf(profile?.publicVisible ?: true) }
    var teamCsv by remember(profile?.updatedAtMs) { mutableStateOf(profile?.teamMemberUidsCsv.orEmpty()) }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Settings, contentDescription = null, tint = AquaTeal)
            Text("Business Settings & Team Access", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Public Storefront Visibility", fontWeight = FontWeight.SemiBold)
                Text("Allow TOGETHER users to discover your business and catalog.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = publicVisible, onCheckedChange = { publicVisible = it })
        }
        OutlinedTextField(
            value = teamCsv,
            onValueChange = { teamCsv = it.take(500) },
            label = { Text("Authorized Team Member UIDs (comma-separated)") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = {
                onSave(
                    (profile ?: BusinessProfileEntity(ownerUid = ownerUid, companyName = "My Business")).copy(
                        publicVisible = publicVisible,
                        teamMemberUidsCsv = teamCsv.trim(),
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save Business Settings")
        }
    }
}
