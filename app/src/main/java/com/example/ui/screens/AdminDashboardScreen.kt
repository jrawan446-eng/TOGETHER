package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.data.local.AbuseReportEntity
import com.example.data.local.AppSettingsEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.NumberMarketplaceEntity
import com.example.data.local.NumberOrderEntity
import com.example.data.local.PricingConfigEntity
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianDeep

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminDashboardScreen(
    isServerVerifiedAdmin: Boolean,
    accounts: List<LocalAccountEntity>,
    listings: List<NumberMarketplaceEntity>,
    pricingConfigs: List<PricingConfigEntity>,
    orders: List<NumberOrderEntity>,
    reports: List<AbuseReportEntity>,
    settings: AppSettingsEntity,
    lanPeersCount: Int,
    relayConnected: Boolean,
    onBack: () -> Unit,
    onAddPremiumNumber: (String, Double?) -> Unit,
    onRemovePremiumNumber: (String) -> Unit,
    onUpdateCategoryPrice: (TogetherNumberCategory, Double) -> Unit,
    onUpdateReportStatus: (AbuseReportEntity, String) -> Unit,
    onTogglePlatformConfig: (adsEnabled: Boolean, marketplaceEnabled: Boolean) -> Unit
) {
    BackHandler(onBack = onBack)

    var section by remember { mutableStateOf("PRICING") } // PRICING, NUMBERS, ORDERS, REPORTS, HEALTH
    var newNumberInput by remember { mutableStateOf("") }
    var newNumberPriceInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianDeep)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("admin_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = AmberGold)
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Admin Console", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (isServerVerifiedAdmin) "Server-verified Admin Claim" else "Local Preview • Production writes require admin claim",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isServerVerifiedAdmin) EmeraldLive else AmberGold
                    )
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AmberGold.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = AmberGold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Security: Production firestore.rules enforce request.auth.token.admin == true on pricing_config, number_marketplace, number_orders verification, and reports moderation.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberGold
                        )
                    }
                }
            }

            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("PRICING" to "Pricing", "NUMBERS" to "Numbers", "ORDERS" to "Orders (${orders.size})", "REPORTS" to "Reports (${reports.size})", "HEALTH" to "Health").forEach { (key, label) ->
                        FilterChip(
                            selected = section == key,
                            onClick = { section = key },
                            label = { Text(label) },
                            modifier = Modifier.testTag("admin_tab_$key")
                        )
                    }
                }
            }

            when (section) {
                "PRICING" -> {
                    item {
                        Text("Dynamic USD Category Pricing", style = MaterialTheme.typography.titleMedium)
                    }
                    items(TogetherNumberCategory.entries.filter { it != TogetherNumberCategory.FREE }) { cat ->
                        val curPrice = pricingConfigs.firstOrNull { it.category == cat.name }?.priceUsd ?: cat.defaultPriceUsd
                        var draft by remember(cat.name, curPrice) { mutableStateOf(String.format(java.util.Locale.US, "%.2f", curPrice)) }
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cat.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(cat.diffRangeLabel, style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                                }
                                OutlinedTextField(
                                    value = draft,
                                    onValueChange = { draft = it.filter { ch -> ch.isDigit() || ch == '.' }.take(9) },
                                    label = { Text("USD") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.width(105.dp)
                                )
                                Button(
                                    onClick = { draft.toDoubleOrNull()?.let { onUpdateCategoryPrice(cat, it) } },
                                    modifier = Modifier.height(50.dp).testTag("admin_save_price_${cat.name}")
                                ) { Text("Save") }
                            }
                        }
                    }

                    item {
                        GlassCard {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Marketplace Enabled", style = MaterialTheme.typography.titleSmall)
                                    Text("Allow users to browse & reserve premium numbers", style = MaterialTheme.typography.labelSmall)
                                }
                                Switch(
                                    checked = settings.marketplaceEnabled,
                                    onCheckedChange = { onTogglePlatformConfig(settings.adsEnabledByAdmin, it) }
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Ad Placements Allowed", style = MaterialTheme.typography.titleSmall)
                                    Text("Never shown in calls, meetings, streaming, or editors", style = MaterialTheme.typography.labelSmall)
                                }
                                Switch(
                                    checked = settings.adsEnabledByAdmin,
                                    onCheckedChange = { onTogglePlatformConfig(it, settings.marketplaceEnabled) }
                                )
                            }
                        }
                    }
                }

                "NUMBERS" -> {
                    item {
                        GlassCard {
                            Text("Add Premium Together Number", style = MaterialTheme.typography.titleSmall)
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = newNumberInput,
                                    onValueChange = { newNumberInput = it.filter(Char::isDigit).take(10) },
                                    label = { Text("10-digit number") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f).testTag("admin_new_number_input")
                                )
                                OutlinedTextField(
                                    value = newNumberPriceInput,
                                    onValueChange = { newNumberPriceInput = it.filter { ch -> ch.isDigit() || ch == '.' }.take(8) },
                                    label = { Text("USD (opt)") },
                                    singleLine = true,
                                    modifier = Modifier.width(100.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onAddPremiumNumber(newNumberInput, newNumberPriceInput.toDoubleOrNull())
                                    newNumberInput = ""
                                    newNumberPriceInput = ""
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_add_number_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add Listing")
                            }
                        }
                    }
                    items(listings, key = { it.qualifiedId }) { item ->
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(TogetherNumberEngine.formatDisplay(item.number), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text("${item.category} • ${TogetherNumberEngine.formatUsd(item.priceUsd)} • ${item.status}", style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                                }
                                IconButton(onClick = { onRemovePremiumNumber(item.number) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove listing", tint = CoralRose)
                                }
                            }
                        }
                    }
                }

                "ORDERS" -> {
                    if (orders.isEmpty()) {
                        item { GlassCard { Text("No purchase orders recorded yet.") } }
                    } else {
                        items(orders, key = { it.orderId }) { order ->
                            GlassCard {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${TogetherNumberEngine.formatDisplay(order.number)} • ${TogetherNumberEngine.formatUsd(order.priceUsd)}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text("Buyer: @${order.buyerUsername} • ${order.status}", style = MaterialTheme.typography.labelSmall, color = AmberGold)
                                    Text("Verify payment via deployed Cloud Function verifyPlayPurchaseAndAssignNumber before assigning ownership.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                "REPORTS" -> {
                    if (reports.isEmpty()) {
                        item { GlassCard { Text("No abuse reports open.") } }
                    } else {
                        items(reports, key = { it.id }) { report ->
                            GlassCard {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${report.reason} • ${report.status}", style = MaterialTheme.typography.titleSmall, color = CoralRose)
                                    Text("Reported UID: ${report.reportedUid.take(16)}", style = MaterialTheme.typography.labelSmall)
                                    if (report.details.isNotBlank()) Text(report.details, style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { onUpdateReportStatus(report, "REVIEWED") }) { Text("Mark Reviewed") }
                                        TextButton(onClick = { onUpdateReportStatus(report, "RESOLVED") }) { Text("Resolve", color = EmeraldLive) }
                                    }
                                }
                            }
                        }
                    }
                }

                "HEALTH" -> {
                    item {
                        GlassCard {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Platform Health & Registry", style = MaterialTheme.typography.titleMedium)
                                Text("Local Registered Accounts: ${accounts.size}", style = MaterialTheme.typography.bodyMedium)
                                Text("Marketplace Listings: ${listings.size}", style = MaterialTheme.typography.bodyMedium)
                                Text("Orders Logged: ${orders.size}", style = MaterialTheme.typography.bodyMedium)
                                Text("Nearby LAN P2P Peers: $lanPeersCount", style = MaterialTheme.typography.bodyMedium)
                                Text("Zero-Storage Relay Connected: ${if (relayConnected) "Yes" else "Connecting / Offline"}", style = MaterialTheme.typography.bodyMedium, color = if (relayConnected) EmeraldLive else AmberGold)
                            }
                        }
                    }
                    items(accounts, key = { it.uid }) { acc ->
                        GlassCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${acc.displayName} (@${acc.username})", style = MaterialTheme.typography.titleSmall)
                                    Text("TN: ${TogetherNumberEngine.formatDisplay(acc.togetherNumber)} • ${acc.togetherNumberCategory}", style = MaterialTheme.typography.labelSmall, color = AquaTeal)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
