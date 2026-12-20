package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.CountryCodes
import com.example.core.NumberPriceRange
import com.example.core.NumberSortOption
import com.example.core.NumberTierFilter
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.data.NumberAvailabilityResult
import com.example.data.local.NumberMarketplaceEntity
import com.example.data.local.NumberOrderEntity
import com.example.data.local.PricingConfigEntity
import com.example.ui.components.CountrySelectorField
import com.example.ui.components.GlassCard
import com.example.ui.components.LiveAvailabilityBanner
import com.example.ui.components.TogetherNumberFilterControls
import com.example.ui.components.TogetherNumberResultCard
import com.example.ui.components.TogetherNumberSearchBar
import com.example.ui.components.parseHexColorSafe
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianDeep
import kotlinx.coroutines.launch

@Composable
fun TogetherNumberMarketplaceScreen(
    myTogetherNumber: String,
    myCategory: String,
    myCountryIso: String = "PK",
    myCountryDialCode: String = "+92",
    listings: List<NumberMarketplaceEntity>,
    takenNumbers: Set<String> = emptySet(),
    pricingConfigs: List<PricingConfigEntity>,
    myOrders: List<NumberOrderEntity>,
    onBack: () -> Unit,
    onCountryChanged: (String) -> Unit = {},
    onRefreshCatalog: (String) -> Unit = {},
    onCheckAvailability: suspend (String, String) -> NumberAvailabilityResult,
    onClaimFreeNumber: (String, String) -> Unit = { _, _ -> },
    onPlaceOrder: (NumberMarketplaceEntity) -> Unit
) {
    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    var selectedCountry by remember(myCountryIso) {
        mutableStateOf(CountryCodes.findByIsoOrDial(myCountryIso, myCountryDialCode))
    }
    var selectedTier by remember { mutableStateOf(NumberTierFilter.PAID) }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var selectedPriceRange by remember { mutableStateOf(NumberPriceRange.ANY) }
    var selectedSort by remember { mutableStateOf(NumberSortOption.PRICE_ASC) }
    var searchInput by remember { mutableStateOf("") }
    var availabilityResult by remember { mutableStateOf<NumberAvailabilityResult?>(null) }
    var busyQualifiedId by remember { mutableStateOf<String?>(null) }
    var showOrders by remember { mutableStateOf(false) }
    var pendingPurchaseConfirm by remember { mutableStateOf<NumberMarketplaceEntity?>(null) }
    var pendingFreeClaimConfirm by remember { mutableStateOf<NumberMarketplaceEntity?>(null) }

    LaunchedEffect(selectedCountry.iso) {
        onCountryChanged(selectedCountry.iso)
        onRefreshCatalog(selectedCountry.iso)
    }

    val priceMap = remember(pricingConfigs) {
        val map = mutableMapOf<String, Double>()
        TogetherNumberCategory.paidTiers.forEach { map[it.name] = it.defaultPriceUsd }
        pricingConfigs.forEach {
            val mapped = TogetherNumberCategory.fromNameOrNormal(it.category)
            if (mapped != TogetherNumberCategory.FREE) map[mapped.name] = it.priceUsd
        }
        map
    }

    val pricePkrMap = remember(pricingConfigs) {
        val map = mutableMapOf<String, Long>()
        TogetherNumberCategory.paidTiers.forEach { map[it.name] = it.defaultPricePkr }
        pricingConfigs.forEach {
            val mapped = TogetherNumberCategory.fromNameOrNormal(it.category)
            if (mapped != TogetherNumberCategory.FREE && it.pricePkr > 0L) map[mapped.name] = it.pricePkr
        }
        map
    }

    val categoryOptions = remember(selectedTier) {
        when (selectedTier) {
            NumberTierFilter.FREE -> listOf(TogetherNumberCategory.FREE.name)
            NumberTierFilter.PAID -> listOf("ALL", "SILVER", "GOLD", "PLATINUM", "DIAMOND", "SUPER_DIAMOND", "DIAMOND_PRO_MAX")
            NumberTierFilter.ALL -> listOf("ALL", "FREE", "SILVER", "GOLD", "PLATINUM", "DIAMOND", "SUPER_DIAMOND", "DIAMOND_PRO_MAX")
        }
    }

    val resolvedListings = remember(
        listings,
        takenNumbers,
        selectedCountry.iso,
        selectedTier,
        selectedCategory,
        selectedPriceRange,
        selectedSort,
        searchInput,
        priceMap,
        pricePkrMap
    ) {
        val cleanQ = TogetherNumberEngine.normalizeDigits(searchInput).take(10)
        listings.map { item ->
            val cat = TogetherNumberCategory.fromNameOrNormal(item.category)
            val isFree = cat == TogetherNumberCategory.FREE
            val resolvedPrice = if (isFree) 0.0 else (priceMap[cat.name] ?: item.priceUsd)
            val resolvedPkr = if (isFree) 0L else (pricePkrMap[cat.name] ?: cat.defaultPricePkr)
            val effectiveStatus = if (item.qualifiedId in takenNumbers && item.status == "AVAILABLE") "SOLD" else item.status
            item.copy(category = cat.name, priceUsd = resolvedPrice, pricePkr = resolvedPkr, status = effectiveStatus)
        }.filter { item ->
            val isFree = item.category == TogetherNumberCategory.FREE.name
            val matchesCountry = CountryCodes.normalizeIso(item.countryIso) == selectedCountry.iso
            val matchesTier = when (selectedTier) {
                NumberTierFilter.ALL -> true
                NumberTierFilter.FREE -> isFree
                NumberTierFilter.PAID -> !isFree
            }
            val matchesCat = selectedCategory == "ALL" || item.category.equals(selectedCategory, ignoreCase = true)
            val matchesAvail = if (selectedTier == NumberTierFilter.FREE) item.status == "AVAILABLE" else true
            val matchesQuery = cleanQ.isEmpty() || item.number.contains(cleanQ)
            val matchesPrice = item.priceUsd >= selectedPriceRange.minUsd && item.priceUsd <= selectedPriceRange.maxUsd
            matchesCountry && matchesTier && matchesCat && matchesAvail && matchesQuery && matchesPrice
        }.let { filtered ->
            when (selectedSort) {
                NumberSortOption.PRICE_ASC -> filtered.sortedWith(compareBy<NumberMarketplaceEntity> { it.pricePkr }.thenBy { it.priceUsd }.thenBy { it.number })
                NumberSortOption.PRICE_DESC -> filtered.sortedWith(compareByDescending<NumberMarketplaceEntity> { it.pricePkr }.thenByDescending { it.priceUsd }.thenBy { it.number })
                NumberSortOption.PATTERN -> filtered.sortedWith(compareBy<NumberMarketplaceEntity> { it.differenceCount }.thenBy { it.number })
            }
        }
    }

    pendingPurchaseConfirm?.let { item ->
        val displayPrice = priceMap[item.category] ?: item.priceUsd
        val displayPkr = pricePkrMap[item.category] ?: item.pricePkr
        val formatted = item.qualifiedDisplay.ifBlank { CountryCodes.formatQualified(item.countryIso, item.countryDialCode, item.number) }
        AlertDialog(
            onDismissRequest = { pendingPurchaseConfirm = null },
            icon = { Icon(Icons.Default.Security, contentDescription = null, tint = AquaTeal) },
            title = { Text("Select $formatted") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${TogetherNumberCategory.fromNameOrNormal(item.category).displayName} • ${item.patternLabel}\n${TogetherNumberEngine.formatPkr(displayPkr)} (${TogetherNumberEngine.formatUsd(displayPrice)} USD)",
                        style = MaterialTheme.typography.titleSmall,
                        color = AmberGold
                    )
                    Text(
                        text = "Availability is re-checked atomically on the backend before creating a PENDING_VERIFICATION order. Ownership transfers only after payment verification.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosen = item.copy(priceUsd = displayPrice, pricePkr = displayPkr)
                        pendingPurchaseConfirm = null
                        onPlaceOrder(chosen)
                    },
                    modifier = Modifier.testTag("marketplace_confirm_order_button")
                ) {
                    Text("Proceed to Order")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPurchaseConfirm = null }) { Text("Cancel") }
            }
        )
    }

    pendingFreeClaimConfirm?.let { item ->
        val formatted = item.qualifiedDisplay.ifBlank { CountryCodes.formatQualified(item.countryIso, item.countryDialCode, item.number) }
        AlertDialog(
            onDismissRequest = { pendingFreeClaimConfirm = null },
            icon = { Icon(Icons.Default.Diamond, contentDescription = null, tint = AquaTeal) },
            title = { Text("Claim Free Number") },
            text = {
                Text(
                    text = "Switch your Together Number to $formatted (FREE • PKR 0)? Availability is verified atomically on the backend before claiming.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val num = item.number
                        val iso = item.countryIso
                        pendingFreeClaimConfirm = null
                        onClaimFreeNumber(num, iso)
                    },
                    modifier = Modifier.testTag("marketplace_confirm_free_claim_button")
                ) {
                    Text("Claim Free")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingFreeClaimConfirm = null }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("marketplace_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Together Numbers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Search Free Normal & Paid Premium numbers (USD)",
                        style = MaterialTheme.typography.labelSmall,
                        color = AquaTeal
                    )
                }
                IconButton(
                    onClick = { onRefreshCatalog(selectedCountry.iso) },
                    modifier = Modifier.testTag("marketplace_refresh_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh live availability", tint = AquaTeal)
                }
                IconButton(
                    onClick = { showOrders = !showOrders },
                    modifier = Modifier.testTag("marketplace_orders_toggle")
                ) {
                    Icon(
                        imageVector = if (showOrders) Icons.Default.ShoppingBag else Icons.Default.ReceiptLong,
                        contentDescription = "Toggle orders history",
                        tint = AmberGold
                    )
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // My Current Together Number Card
            item {
                val myCat = TogetherNumberCategory.fromNameOrNormal(myCategory)
                val myAccent = parseHexColorSafe(myCat.badgeColorHex, ElectricIndigo)
                GlassCard(accentBorder = myAccent.copy(alpha = 0.7f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Diamond, contentDescription = null, tint = myAccent, modifier = Modifier.size(30.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Your Together Number", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = if (myTogetherNumber.isNotBlank()) {
                                    CountryCodes.formatQualified(myCountryIso, myCountryDialCode, myTogetherNumber, includeFlag = true)
                                } else "Pending assignment",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = myAccent.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = myCat.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = myAccent,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            if (showOrders) {
                item {
                    Text("My Orders & Verification History", style = MaterialTheme.typography.titleMedium)
                }
                if (myOrders.isEmpty()) {
                    item {
                        GlassCard {
                            Text("No number purchase orders yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    items(myOrders, key = { it.orderId }) { order ->
                        GlassCard(accentBorder = AmberGold.copy(alpha = 0.5f)) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(TogetherNumberEngine.formatDisplay(order.number), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(TogetherNumberEngine.formatUsd(order.priceUsd), style = MaterialTheme.typography.titleSmall, color = EmeraldLive)
                                }
                                Text("${order.category} • ${order.status}", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                                Text(order.verificationNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                // Dedicated Search & Smart Filters Card
                item {
                    GlassCard(accentBorder = ElectricIndigo.copy(alpha = 0.45f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Country & Together Number Search", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            CountrySelectorField(
                                selectedCountry = selectedCountry,
                                onCountrySelected = { c ->
                                    selectedCountry = c
                                    availabilityResult = null
                                },
                                label = "Together Number Country",
                                testTagPrefix = "marketplace_country"
                            )
                            TogetherNumberSearchBar(
                                query = searchInput,
                                onQueryChange = {
                                    searchInput = it
                                    availabilityResult = null
                                },
                                placeholder = "Search 10-digit (incl. 0000000000) or partial",
                                searchFieldTag = "marketplace_check_input",
                                clearButtonTag = "marketplace_search_clear",
                                checkButtonTag = "marketplace_check_button",
                                onCheckExact = {
                                    scope.launch {
                                        availabilityResult = onCheckAvailability(searchInput, selectedCountry.iso)
                                    }
                                }
                            )
                            Text(
                                text = "7 tiers: DIAMOND PRO MAX (0000000000 • PKR 500,000) • SUPER DIAMOND (all same 1–9 • PKR 150,000) • DIAMOND • PLATINUM • GOLD • SILVER • FREE.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                availabilityResult?.let { result ->
                    item {
                        LiveAvailabilityBanner(
                            result = result,
                            actionLabel = when {
                                !result.available || result.listing == null -> null
                                result.isFree -> "Claim Free"
                                else -> "Purchase (${TogetherNumberEngine.formatUsd(result.priceUsd)})"
                            },
                            onAction = if (result.available && result.listing != null) {
                                {
                                    if (result.isFree) {
                                        pendingFreeClaimConfirm = result.listing
                                    } else {
                                        pendingPurchaseConfirm = result.listing
                                    }
                                }
                            } else null
                        )
                    }
                }

                // Filters & Sorting
                item {
                    TogetherNumberFilterControls(
                        showTierFilter = true,
                        selectedTier = selectedTier,
                        onTierSelected = { tier ->
                            selectedTier = tier
                            selectedCategory = when (tier) {
                                NumberTierFilter.FREE -> TogetherNumberCategory.FREE.name
                                NumberTierFilter.PAID -> if (selectedCategory == TogetherNumberCategory.FREE.name) "ALL" else selectedCategory
                                NumberTierFilter.ALL -> selectedCategory
                            }
                            if (tier == NumberTierFilter.FREE) {
                                selectedPriceRange = NumberPriceRange.FREE_ONLY
                            } else if (selectedPriceRange == NumberPriceRange.FREE_ONLY && tier == NumberTierFilter.PAID) {
                                selectedPriceRange = NumberPriceRange.ANY
                            }
                        },
                        categoryOptions = categoryOptions,
                        selectedCategory = selectedCategory,
                        onCategorySelected = { cat ->
                            selectedCategory = cat
                            if (cat == TogetherNumberCategory.FREE.name) {
                                selectedTier = NumberTierFilter.FREE
                                selectedPriceRange = NumberPriceRange.FREE_ONLY
                            }
                        },
                        priceMap = priceMap,
                        showPriceRangeFilter = selectedTier != NumberTierFilter.FREE,
                        selectedPriceRange = selectedPriceRange,
                        onPriceRangeSelected = { range ->
                            selectedPriceRange = range
                            if (range == NumberPriceRange.FREE_ONLY) {
                                selectedTier = NumberTierFilter.FREE
                                selectedCategory = TogetherNumberCategory.FREE.name
                            }
                        },
                        selectedSort = selectedSort,
                        onSortSelected = { selectedSort = it },
                        hasActiveFilters = searchInput.isNotEmpty() ||
                            selectedTier != NumberTierFilter.PAID ||
                            selectedCategory != "ALL" ||
                            selectedPriceRange != NumberPriceRange.ANY ||
                            selectedSort != NumberSortOption.PRICE_ASC,
                        onClearAll = {
                            searchInput = ""
                            selectedTier = NumberTierFilter.PAID
                            selectedCategory = "ALL"
                            selectedPriceRange = NumberPriceRange.ANY
                            selectedSort = NumberSortOption.PRICE_ASC
                            availabilityResult = null
                        },
                        tagPrefix = "marketplace"
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${resolvedListings.size} ${if (resolvedListings.size == 1) "result" else "results"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = AquaTeal
                        )
                        Text(
                            text = "Sorted by ${selectedSort.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (resolvedListings.isEmpty()) {
                    item {
                        GlassCard {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("No matching Together Numbers found.", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Try searching fewer digits, switching between Free and Paid, or clearing your filters.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(resolvedListings, key = { it.qualifiedId }) { item ->
                        val cat = TogetherNumberCategory.fromNameOrNormal(item.category)
                        val isFree = cat == TogetherNumberCategory.FREE
                        val displayUsd = if (isFree) 0.0 else (priceMap[item.category] ?: item.priceUsd)
                        val displayPkr = if (isFree) 0L else (pricePkrMap[item.category] ?: item.pricePkr)
                        TogetherNumberResultCard(
                            item = item,
                            displayPriceUsd = displayUsd,
                            displayPricePkr = displayPkr,
                            isLoading = busyQualifiedId == item.qualifiedId,
                            actionLabel = if (isFree) "SELECT • Claim Free" else "SELECT • ${TogetherNumberEngine.formatPkr(displayPkr)}",
                            onActionClick = {
                                if (busyQualifiedId != null) return@TogetherNumberResultCard
                                busyQualifiedId = item.qualifiedId
                                scope.launch {
                                    val live = onCheckAvailability(item.number, item.countryIso)
                                    busyQualifiedId = null
                                    availabilityResult = live
                                    if (live.available && live.listing != null) {
                                        if (live.isFree) {
                                            pendingFreeClaimConfirm = live.listing
                                        } else {
                                            pendingPurchaseConfirm = live.listing
                                        }
                                    }
                                }
                            },
                            testTag = "marketplace_buy_${item.qualifiedId}"
                        )
                    }
                }
            }
        }
    }
}
