package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.NumberPriceRange
import com.example.core.NumberSortOption
import com.example.core.NumberTierFilter
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.data.NumberAvailabilityResult
import com.example.data.local.NumberMarketplaceEntity
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive

/**
 * Reusable flexible digit search bar for both Free Normal and Paid Premium Together Numbers.
 * Supports searching complete 10-digit numbers or any partial digit sequence (start, middle, end).
 */
@Composable
fun TogetherNumberSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    searchFieldTag: String,
    clearButtonTag: String,
    modifier: Modifier = Modifier,
    onCheckExact: (() -> Unit)? = null,
    checkButtonTag: String? = null
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { raw ->
                    onQueryChange(raw.filter(Char::isDigit).take(10))
                },
                placeholder = {
                    Text(
                        text = placeholder,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = "Search Together Numbers")
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier.testTag(clearButtonTag)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (query.length == 10) onCheckExact?.invoke()
                    }
                ),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag(searchFieldTag)
            )
            if (onCheckExact != null && query.length == 10) {
                Button(
                    onClick = onCheckExact,
                    modifier = Modifier
                        .height(54.dp)
                        .testTag(checkButtonTag ?: "number_check_exact_button")
                ) {
                    Text("Check")
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (query.isEmpty()) {
                "Matches digits anywhere inside the 10-digit number (start, middle, or end)."
            } else {
                "Filtering for \"$query\" (${query.length}/10 digits) • ${if (query.length == 10) "Exact 10-digit lookup ready" else "Partial match active"}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (query.length == 10) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Filter & sort chip strip for Together Number search results.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TogetherNumberFilterControls(
    showTierFilter: Boolean,
    selectedTier: NumberTierFilter,
    onTierSelected: (NumberTierFilter) -> Unit,
    categoryOptions: List<String>,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    priceMap: Map<String, Double>,
    showPriceRangeFilter: Boolean,
    selectedPriceRange: NumberPriceRange,
    onPriceRangeSelected: (NumberPriceRange) -> Unit,
    selectedSort: NumberSortOption,
    onSortSelected: (NumberSortOption) -> Unit,
    hasActiveFilters: Boolean,
    onClearAll: () -> Unit,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showTierFilter) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Type:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                NumberTierFilter.entries.forEach { tier ->
                    FilterChip(
                        selected = selectedTier == tier,
                        onClick = { onTierSelected(tier) },
                        label = { Text(tier.label) },
                        modifier = Modifier.testTag("${tagPrefix}_tier_${tier.name}")
                    )
                }
            }
        }

        if (categoryOptions.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                categoryOptions.forEach { cat ->
                    val label = if (cat == "ALL") {
                        "All Categories"
                    } else if (cat == TogetherNumberCategory.FREE.name || cat == "NORMAL") {
                        "Free (PKR 0)"
                    } else {
                        val resolved = TogetherNumberCategory.fromNameOrNormal(cat)
                        "${resolved.displayName} (${TogetherNumberEngine.formatPkr(resolved.defaultPricePkr)})"
                    }
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onCategorySelected(cat) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("${tagPrefix}_cat_$cat")
                    )
                }
            }
        }

        if (showPriceRangeFilter) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.FilterList, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                NumberPriceRange.entries.forEach { range ->
                    FilterChip(
                        selected = selectedPriceRange == range,
                        onClick = { onPriceRangeSelected(range) },
                        label = { Text(range.label) },
                        modifier = Modifier.testTag("${tagPrefix}_price_${range.name}")
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Sort, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            NumberSortOption.entries.forEach { opt ->
                FilterChip(
                    selected = selectedSort == opt,
                    onClick = { onSortSelected(opt) },
                    label = { Text(opt.label) },
                    modifier = Modifier.testTag("${tagPrefix}_sort_${opt.dbKey}")
                )
            }
            if (hasActiveFilters) {
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.testTag("${tagPrefix}_clear_filters")
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }
    }
}

/**
 * Displays live backend availability check output for an exact 10-digit Together Number.
 */
@Composable
fun LiveAvailabilityBanner(
    result: NumberAvailabilityResult,
    onAction: (() -> Unit)? = null,
    actionLabel: String? = null
) {
    val accent = when {
        !result.valid -> CoralRose
        result.available && result.isFree -> AquaTeal
        result.available -> EmeraldLive
        result.status == "UNLISTED" -> AmberGold
        else -> CoralRose
    }
    GlassCard(accentBorder = accent.copy(alpha = 0.7f)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (result.valid) result.qualifiedDisplay.ifBlank { TogetherNumberEngine.formatDisplay(result.number) } else "Invalid Number",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                StatusPill(
                    text = if (result.available) "AVAILABLE" else result.status,
                    color = accent
                )
            }
            Text(
                text = result.message,
                style = MaterialTheme.typography.bodySmall,
                color = accent
            )
            if (result.valid) {
                val pkrText = if (result.isFree) "FREE (PKR 0)" else "${TogetherNumberEngine.formatPkr(result.pricePkr)} / ${TogetherNumberEngine.formatUsd(result.priceUsd)} USD"
                Text(
                    text = "${result.category.displayName} • $pkrText • ${result.patternLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (result.available && onAction != null && !actionLabel.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    modifier = Modifier.height(48.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

/**
 * Unified result card showing country-qualified Together Number, Category, exact PKR & USD Price,
 * Free/Paid status, Availability status, and duplicate-tap-safe SELECT / Claim / Purchase action.
 */
@Composable
fun TogetherNumberResultCard(
    item: NumberMarketplaceEntity,
    displayPriceUsd: Double,
    displayPricePkr: Long = item.pricePkr,
    selected: Boolean = false,
    isLoading: Boolean = false,
    actionLabel: String,
    onActionClick: () -> Unit,
    testTag: String
) {
    val cat = TogetherNumberCategory.fromNameOrNormal(item.category)
    val isFree = cat == TogetherNumberCategory.FREE || displayPriceUsd <= 0.0
    val resolvedPkr = if (isFree) 0L else displayPricePkr.takeIf { it > 0L } ?: cat.defaultPricePkr
    val accent = parseHexColorSafe(cat.badgeColorHex, ElectricIndigo)
    val isAvailable = item.status == "AVAILABLE"
    val borderColor = if (selected) EmeraldLive else accent.copy(alpha = 0.55f)
    val displayNumber = item.qualifiedDisplay.ifBlank {
        com.example.core.CountryCodes.formatQualified(item.countryIso, item.countryDialCode, item.number)
    }

    GlassCard(accentBorder = borderColor) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!isFree) {
                            Icon(
                                imageVector = Icons.Default.Diamond,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = displayNumber,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(text = cat.displayName.uppercase(), color = accent)
                        StatusPill(
                            text = if (isFree) "FREE" else "PAID",
                            color = if (isFree) AquaTeal else AmberGold
                        )
                        StatusPill(
                            text = if (isAvailable) "AVAILABLE" else item.status,
                            color = if (isAvailable) EmeraldLive else CoralRose
                        )
                    }
                    Text(
                        text = item.patternLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (isFree) "FREE" else TogetherNumberEngine.formatPkr(resolvedPkr),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isFree) AquaTeal else EmeraldLive,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isFree) "PKR 0 • $0.00" else "${TogetherNumberEngine.formatUsd(displayPriceUsd)} USD",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isAvailable) {
                Button(
                    onClick = { if (!isLoading) onActionClick() },
                    enabled = !isLoading,
                    colors = if (selected) {
                        ButtonDefaults.buttonColors(containerColor = EmeraldLive, contentColor = Color.Black)
                    } else if (isFree) {
                        ButtonDefaults.buttonColors(containerColor = AquaTeal, contentColor = Color.Black)
                    } else {
                        ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(testTag)
                ) {
                    if (isLoading) {
                        Text("Checking availability...")
                    } else {
                        if (selected) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(if (selected) "Selected" else actionLabel)
                    }
                }
            } else {
                OutlinedButton(
                    onClick = {},
                    enabled = false,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(testTag)
                ) {
                    Text("Unavailable (${item.status})")
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}
