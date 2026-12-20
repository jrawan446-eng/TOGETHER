package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.ElectricIndigo

enum class TogetherTab(
    val labelRes: Int,
    val icon: ImageVector,
    val tag: String
) {
    CALLS(R.string.nav_calls, Icons.Default.Call, "nav_calls"),
    CHAT(R.string.nav_chat, Icons.Default.ChatBubble, "nav_chat"),
    TOGETHER(R.string.nav_together, Icons.Default.Devices, "nav_together"),
    STATUS(R.string.nav_status, Icons.Default.DonutLarge, "nav_status"),
    WORK(R.string.nav_work, Icons.Default.Storefront, "nav_work")
}

@Composable
fun TogetherBottomBar(
    currentTab: TogetherTab,
    onSelectTab: (TogetherTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(90.dp)
    ) {
        // Bottom Bar Dock with Separate Left and Right Navigation Groups
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(68.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Group: Call + Chat (AI stays integrated inside Chat)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SideNavItem(
                            tab = TogetherTab.CALLS,
                            selected = currentTab == TogetherTab.CALLS,
                            onClick = { onSelectTab(TogetherTab.CALLS) },
                            modifier = Modifier.weight(1f)
                        )
                        SideNavItem(
                            tab = TogetherTab.CHAT,
                            selected = currentTab == TogetherTab.CHAT,
                            onClick = { onSelectTab(TogetherTab.CHAT) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Clear spacing around the central elevated Together button
                Spacer(modifier = Modifier.width(88.dp))

                // Right Group: Status + Business (Work/Catalog/Storefront/Docs)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SideNavItem(
                            tab = TogetherTab.STATUS,
                            selected = currentTab == TogetherTab.STATUS,
                            onClick = { onSelectTab(TogetherTab.STATUS) },
                            modifier = Modifier.weight(1f)
                        )
                        SideNavItem(
                            tab = TogetherTab.WORK,
                            selected = currentTab == TogetherTab.WORK,
                            onClick = { onSelectTab(TogetherTab.WORK) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Elevated Circular Floating Center Button: Together (refined calm elevation)
        val togetherSelected = currentTab == TogetherTab.TOGETHER
        val togetherLabel = stringResource(TogetherTab.TOGETHER.labelRes)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .shadow(
                        elevation = 6.dp,
                        shape = CircleShape,
                        spotColor = Color.Black.copy(alpha = 0.28f),
                        ambientColor = Color.Black.copy(alpha = 0.16f)
                    )
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(3.5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = if (togetherSelected) {
                                    listOf(MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.primary)
                                } else {
                                    listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                                }
                            )
                        )
                        .then(
                            if (togetherSelected) {
                                Modifier.border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape)
                            } else {
                                Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                            }
                        )
                        .clickable { onSelectTab(TogetherTab.TOGETHER) }
                        .testTag(TogetherTab.TOGETHER.tag),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TogetherTab.TOGETHER.icon,
                        contentDescription = togetherLabel,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = togetherLabel,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = if (togetherSelected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (togetherSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SideNavItem(
    tab: TogetherTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(tab.labelRes)
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(tab.tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
                .padding(horizontal = 10.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = label,
                tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
