package com.example.ui.screens

import androidx.activity.compose.BackHandler
import coil.compose.AsyncImage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.CryptoManager
import com.example.core.NumberPriceRange
import com.example.core.NumberSortOption
import com.example.core.NumberTierFilter
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.core.TotpAndSecurityManager
import com.example.data.AuthRepository
import com.example.data.GoogleAuthIdentity
import com.example.data.GoogleCredentialSignInHelper
import com.example.data.LoginMethod
import com.example.data.LoginOutcome
import com.example.data.NumberAvailabilityResult
import com.example.data.PendingTwoFactorChallenge
import com.example.data.TogetherNumberRepository
import com.example.data.isValidEmailAddress
import com.example.data.local.LocalAccountEntity
import com.example.data.local.NumberMarketplaceEntity
import com.example.data.local.PricingConfigEntity
import com.example.data.normalizeEmailInput
import com.example.data.normalizeUsernameInput
import com.example.ui.components.GlassCard
import com.example.ui.components.LiveAvailabilityBanner
import com.example.ui.components.TogetherNumberFilterControls
import com.example.ui.components.TogetherNumberResultCard
import com.example.ui.components.TogetherNumberSearchBar
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.ObsidianDeep
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuthScreen(
    authRepository: AuthRepository,
    savedAccounts: List<LocalAccountEntity>,
    marketplaceListings: List<NumberMarketplaceEntity>,
    pricingConfigs: List<PricingConfigEntity>,
    onAuthSuccess: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isCreateAccount by remember { mutableStateOf(false) }
    var selectedLoginMethod by remember { mutableStateOf(LoginMethod.GMAIL) }
    var pendingTwoFactor by remember { mutableStateOf<PendingTwoFactorChallenge?>(null) }

    // Login inputs (NO mobile phone numbers)
    var gmailInput by remember { mutableStateOf("") }
    var usernameInput by remember { mutableStateOf("") }
    var togetherNumberInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    // Registration wizard state (Google -> Mandatory Together Number -> Username & Password)
    var regStep by remember { mutableIntStateOf(1) }
    var verifiedGoogle by remember { mutableStateOf<GoogleAuthIdentity?>(null) }
    var regManualEmail by remember { mutableStateOf("") }
    var regManualDisplayName by remember { mutableStateOf("") }
    var regNumberTier by remember { mutableStateOf("FREE") } // FREE or PREMIUM
    var freeSearchQuery by remember { mutableStateOf("") }
    var freeSortOption by remember { mutableStateOf(NumberSortOption.PATTERN) }
    var freeCheckResult by remember { mutableStateOf<NumberAvailabilityResult?>(null) }
    var premiumSearchQuery by remember { mutableStateOf("") }
    var premiumCategoryFilter by remember { mutableStateOf("ALL") }
    var premiumPriceRange by remember { mutableStateOf(NumberPriceRange.ANY) }
    var premiumSortOption by remember { mutableStateOf(NumberSortOption.PRICE_ASC) }
    var premiumCheckResult by remember { mutableStateOf<NumberAvailabilityResult?>(null) }
    var regSelectedNumber by remember { mutableStateOf("") }
    var regSelectedCategory by remember { mutableStateOf(TogetherNumberCategory.NORMAL) }
    var regSelectedPriceUsd by remember { mutableStateOf(0.0) }
    var regDisplayName by remember { mutableStateOf("") }
    var regUsername by remember { mutableStateOf("") }
    var regBio by remember { mutableStateOf("Experiencing Together") }
    var regPassword by remember { mutableStateOf("") }

    // Feedback & rate-limit countdown
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var lockedUntilMs by remember { mutableLongStateOf(0L) }
    var nowTickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showGoogleRecoverDialog by remember { mutableStateOf(false) }

    val takenNumbers = remember(savedAccounts) {
        savedAccounts.map { it.togetherNumber }.filter { it.isNotBlank() }.toSet()
    }
    val pricingMap = remember(pricingConfigs) { pricingConfigs.associateBy { it.category } }
    val resolvedPriceMap = remember(pricingMap) {
        buildMap<String, Double> {
            TogetherNumberCategory.entries.filter { it != TogetherNumberCategory.NORMAL }.forEach { cat ->
                put(cat.name, pricingMap[cat.name]?.priceUsd ?: cat.defaultPriceUsd)
            }
        }
    }
    val availableNormalListings = remember(marketplaceListings, takenNumbers, freeSearchQuery, freeSortOption, pricingMap) {
        val cleanQ = TogetherNumberEngine.normalizeDigits(freeSearchQuery).take(10)
        marketplaceListings
            .filter { item ->
                item.category.equals(TogetherNumberCategory.NORMAL.name, ignoreCase = true) &&
                    item.status == "AVAILABLE" &&
                    item.number !in takenNumbers &&
                    (cleanQ.isEmpty() || item.number.contains(cleanQ))
            }
            .map { it.copy(priceUsd = 0.0) }
            .let { list ->
                when (freeSortOption) {
                    NumberSortOption.PATTERN -> list.sortedWith(compareBy<NumberMarketplaceEntity> { it.differenceCount }.thenBy { it.number })
                    NumberSortOption.PRICE_ASC -> list.sortedBy { it.number }
                    NumberSortOption.PRICE_DESC -> list.sortedByDescending { it.number }
                }
            }
    }
    val filteredPremiumListings = remember(
        marketplaceListings,
        takenNumbers,
        premiumSearchQuery,
        premiumCategoryFilter,
        premiumPriceRange,
        premiumSortOption,
        pricingMap
    ) {
        val cleanQ = TogetherNumberEngine.normalizeDigits(premiumSearchQuery).take(10)
        marketplaceListings
            .filter { !it.category.equals(TogetherNumberCategory.NORMAL.name, ignoreCase = true) }
            .map { item ->
                val resolvedPrice = pricingMap[item.category]?.priceUsd ?: item.priceUsd
                val effectiveStatus = if (item.number in takenNumbers && item.status == "AVAILABLE") "SOLD" else item.status
                item.copy(priceUsd = resolvedPrice, status = effectiveStatus)
            }
            .filter { item ->
                val matchesCat = premiumCategoryFilter == "ALL" || item.category.equals(premiumCategoryFilter, ignoreCase = true)
                val matchesQuery = cleanQ.isEmpty() || item.number.contains(cleanQ)
                val matchesPrice = item.priceUsd >= premiumPriceRange.minUsd && item.priceUsd <= premiumPriceRange.maxUsd
                matchesCat && matchesQuery && matchesPrice
            }
            .let { list ->
                when (premiumSortOption) {
                    NumberSortOption.PRICE_ASC -> list.sortedWith(compareBy<NumberMarketplaceEntity> { it.priceUsd }.thenBy { it.number })
                    NumberSortOption.PRICE_DESC -> list.sortedWith(compareByDescending<NumberMarketplaceEntity> { it.priceUsd }.thenBy { it.number })
                    NumberSortOption.PATTERN -> list.sortedWith(compareBy<NumberMarketplaceEntity> { it.differenceCount }.thenBy { it.number })
                }
            }
    }

    LaunchedEffect(regStep) {
        if (regStep == 2) {
            authRepository.refreshNumberCatalog()
        }
    }

    LaunchedEffect(lockedUntilMs) {
        while (lockedUntilMs > System.currentTimeMillis()) {
            nowTickMs = System.currentTimeMillis()
            delay(1000L)
        }
        nowTickMs = System.currentTimeMillis()
    }

    if (pendingTwoFactor != null) {
        TwoFactorVerificationScreen(
            challenge = pendingTwoFactor!!,
            lockedUntilMs = lockedUntilMs,
            nowTickMs = nowTickMs,
            isLoading = isLoading,
            errorMessage = errorMessage,
            onVerify = { code, useRecovery, trustDevice ->
                errorMessage = null
                isLoading = true
                scope.launch {
                    val outcome = authRepository.verifyTwoFactorLogin(
                        challenge = pendingTwoFactor!!,
                        codeOrRecovery = code,
                        useRecoveryCode = useRecovery,
                        trustDevice = trustDevice
                    )
                    isLoading = false
                    when (outcome) {
                        is LoginOutcome.Success -> {
                            pendingTwoFactor = null
                            onAuthSuccess(outcome.account.uid)
                        }
                        is LoginOutcome.Failure -> {
                            errorMessage = outcome.message
                            if (outcome.lockedUntilMs > 0L) lockedUntilMs = outcome.lockedUntilMs
                        }
                        is LoginOutcome.RequiresTwoFactor -> Unit
                    }
                }
            },
            onCancel = {
                pendingTwoFactor = null
                errorMessage = null
            }
        )
        return
    }

    if (showGoogleRecoverDialog) {
        GoogleAccountRecoveryDialog(
            isLoading = isLoading,
            onDismiss = { showGoogleRecoverDialog = false },
            onRecover = { newPass, onResult ->
                scope.launch {
                    val googleRes = GoogleCredentialSignInHelper.signInWithGoogle(context)
                    googleRes.fold(
                        onSuccess = { identity ->
                            authRepository.resetPasswordWithGoogleIdentity(identity, newPass)
                                .onSuccess {
                                    showGoogleRecoverDialog = false
                                    errorMessage = null
                                    infoMessage = "Password updated for ${identity.email}. You can now log in with Gmail, Username, or Together Number."
                                }
                                .onFailure { onResult(it.localizedMessage ?: "Account recovery failed.") }
                        },
                        onFailure = { onResult(it.localizedMessage ?: "Google verification failed.") }
                    )
                }
            }
        )
    }

    val isLocked = lockedUntilMs > nowTickMs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianDeep, Color(0xFF10162B), ObsidianDeep)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Brand header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ElectricIndigo.copy(alpha = 0.22f)
                ) {
                    Text(
                        text = "TOGETHER",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ElectricIndigo,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Text(
                    text = "Global Presence Platform",
                    style = MaterialTheme.typography.labelMedium,
                    color = AquaTeal
                )
            }

            // Hero banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp)
                    .clip(RoundedCornerShape(22.dp))
            ) {
                AsyncImage(
                    model = R.drawable.img_hero_banner,
                    contentDescription = "TOGETHER presence banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, ObsidianDeep.copy(alpha = 0.88f))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp)
                ) {
                    Text(
                        text = "Your Google Account + Unique Together Number",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "No mobile number or SMS OTP required.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AquaTeal
                    )
                }
            }

            // Primary mode toggle: Login vs Register
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !isCreateAccount,
                    onClick = {
                        isCreateAccount = false
                        errorMessage = null
                        infoMessage = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("auth_tab_login")
                ) {
                    Text("Login")
                }
                SegmentedButton(
                    selected = isCreateAccount,
                    onClick = {
                        isCreateAccount = true
                        if (regManualEmail.isBlank() && gmailInput.isNotBlank()) {
                            regManualEmail = gmailInput
                        }
                        regStep = if (verifiedGoogle == null) 1 else regStep
                        errorMessage = null
                        infoMessage = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("auth_tab_register")
                ) {
                    Text("Create Account")
                }
            }

            if (!infoMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = EmeraldLive.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = infoMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldLive,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            val showInlineAuthError = (!isCreateAccount && selectedLoginMethod == LoginMethod.GMAIL) ||
                (isCreateAccount && regStep == 1 && verifiedGoogle == null)
            if (!errorMessage.isNullOrBlank() && !showInlineAuthError) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CoralRose.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = CoralRose,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (isLocked) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmberGold.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Rate limit active. Please wait ${TotpAndSecurityManager.formatLockoutRemaining(lockedUntilMs, nowTickMs)}.",
                        style = MaterialTheme.typography.labelMedium,
                        color = AmberGold,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (!isCreateAccount) {
                // --- FINAL LOGIN SCREEN: EXACTLY 3 UNIFIED OPTIONS ---
                GlassCard(accentBorder = ElectricIndigo.copy(alpha = 0.45f)) {
                    Text(
                        text = "Choose how to sign in",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "All three options open the exact same TOGETHER account and respect Two-Step Verification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    // Option 1 button selector
                    LoginMethodSelectorRow(
                        label = "1. Continue with Gmail ID",
                        subtitle = "Authenticate securely with your Google account",
                        icon = Icons.Default.Email,
                        selected = selectedLoginMethod == LoginMethod.GMAIL,
                        tag = "login_option_gmail",
                        onClick = {
                            selectedLoginMethod = LoginMethod.GMAIL
                            errorMessage = null
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    // Option 2 button selector
                    LoginMethodSelectorRow(
                        label = "2. Login with Username",
                        subtitle = "Use your @username and password",
                        icon = Icons.Default.AlternateEmail,
                        selected = selectedLoginMethod == LoginMethod.USERNAME,
                        tag = "login_option_username",
                        onClick = {
                            selectedLoginMethod = LoginMethod.USERNAME
                            errorMessage = null
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    // Option 3 button selector
                    LoginMethodSelectorRow(
                        label = "3. Login with Together Number",
                        subtitle = "Use your 10-digit Together Number and password",
                        icon = Icons.Default.Pin,
                        selected = selectedLoginMethod == LoginMethod.TOGETHER_NUMBER,
                        tag = "login_option_together_number",
                        onClick = {
                            selectedLoginMethod = LoginMethod.TOGETHER_NUMBER
                            errorMessage = null
                        }
                    )
                }

                // Active Login Form
                GlassCard {
                    when (selectedLoginMethod) {
                        LoginMethod.GMAIL -> {
                            OutlinedTextField(
                                value = gmailInput,
                                onValueChange = { gmailInput = it.trim().take(160) },
                                label = { Text("Gmail ID") },
                                placeholder = { Text("name@gmail.com") },
                                leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_gmail_input")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    errorMessage = null
                                    isLoading = true
                                    scope.launch {
                                        val expected = gmailInput.takeIf { it.isNotBlank() }
                                        val googleRes = GoogleCredentialSignInHelper.signInWithGoogle(context, expected)
                                        googleRes.fold(
                                            onSuccess = { identity ->
                                                val outcome = authRepository.authenticateWithGmail(identity)
                                                isLoading = false
                                                when (outcome) {
                                                    is LoginOutcome.Success -> onAuthSuccess(outcome.account.uid)
                                                    is LoginOutcome.RequiresTwoFactor -> pendingTwoFactor = outcome.challenge
                                                    is LoginOutcome.Failure -> {
                                                        errorMessage = outcome.message
                                                        if (outcome.lockedUntilMs > 0L) lockedUntilMs = outcome.lockedUntilMs
                                                    }
                                                }
                                            },
                                            onFailure = { err ->
                                                isLoading = false
                                                errorMessage = err.localizedMessage ?: "Google Sign-In failed."
                                            }
                                        )
                                    }
                                },
                                enabled = !isLoading && !isLocked,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("auth_continue_gmail_button")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                                } else {
                                    Icon(Icons.Default.Email, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Continue with Google One-Tap", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalDivider()
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Or login with your Gmail ID and Account Password:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            PasswordField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it.take(64) },
                                visible = passwordVisible,
                                onToggleVisible = { passwordVisible = !passwordVisible },
                                tag = "auth_gmail_password_input"
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    errorMessage = null
                                    isLoading = true
                                    scope.launch {
                                        val outcome = authRepository.authenticateWithGmailPassword(gmailInput, passwordInput)
                                        isLoading = false
                                        when (outcome) {
                                            is LoginOutcome.Success -> onAuthSuccess(outcome.account.uid)
                                            is LoginOutcome.RequiresTwoFactor -> pendingTwoFactor = outcome.challenge
                                            is LoginOutcome.Failure -> {
                                                errorMessage = outcome.message
                                                if (outcome.lockedUntilMs > 0L) lockedUntilMs = outcome.lockedUntilMs
                                            }
                                        }
                                    }
                                },
                                enabled = !isLoading && !isLocked && gmailInput.isNotBlank() && passwordInput.length >= 6,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("auth_login_gmail_password_button")
                            ) {
                                Text("Login with Gmail ID & Password")
                            }
                            if (!errorMessage.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = CoralRose.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = errorMessage.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CoralRose
                                        )
                                        TextButton(
                                            onClick = {
                                                if (regManualEmail.isBlank() && gmailInput.isNotBlank()) {
                                                    regManualEmail = gmailInput
                                                }
                                                isCreateAccount = true
                                                regStep = if (verifiedGoogle == null) 1 else regStep
                                                errorMessage = null
                                            },
                                            modifier = Modifier.testTag("auth_jump_register_direct")
                                        ) {
                                            Text("New account? Register directly with Gmail →", color = AquaTeal)
                                        }
                                    }
                                }
                            }
                        }

                        LoginMethod.USERNAME -> {
                            OutlinedTextField(
                                value = usernameInput,
                                onValueChange = { usernameInput = normalizeUsernameInput(it).take(24) },
                                label = { Text("TOGETHER Username") },
                                prefix = { Text("@") },
                                leadingIcon = { Icon(Icons.Default.AlternateEmail, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_username_input")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            PasswordField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it.take(64) },
                                visible = passwordVisible,
                                onToggleVisible = { passwordVisible = !passwordVisible },
                                tag = "auth_password_input"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    errorMessage = null
                                    isLoading = true
                                    scope.launch {
                                        val outcome = authRepository.authenticateWithUsername(usernameInput, passwordInput)
                                        isLoading = false
                                        when (outcome) {
                                            is LoginOutcome.Success -> onAuthSuccess(outcome.account.uid)
                                            is LoginOutcome.RequiresTwoFactor -> pendingTwoFactor = outcome.challenge
                                            is LoginOutcome.Failure -> {
                                                errorMessage = outcome.message
                                                if (outcome.lockedUntilMs > 0L) lockedUntilMs = outcome.lockedUntilMs
                                            }
                                        }
                                    }
                                },
                                enabled = !isLoading && !isLocked,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("auth_submit_button")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                                } else {
                                    Text("Login with Username", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }

                        LoginMethod.TOGETHER_NUMBER -> {
                            OutlinedTextField(
                                value = togetherNumberInput,
                                onValueChange = { togetherNumberInput = it.filter(Char::isDigit).take(10) },
                                label = { Text("10-Digit Together Number") },
                                placeholder = { Text("e.g. 9001234567") },
                                leadingIcon = { Icon(Icons.Default.Pin, contentDescription = null) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_together_number_input")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            PasswordField(
                                value = passwordInput,
                                onValueChange = { passwordInput = it.take(64) },
                                visible = passwordVisible,
                                onToggleVisible = { passwordVisible = !passwordVisible },
                                tag = "auth_password_input"
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    errorMessage = null
                                    isLoading = true
                                    scope.launch {
                                        val outcome = authRepository.authenticateWithTogetherNumber(togetherNumberInput, passwordInput)
                                        isLoading = false
                                        when (outcome) {
                                            is LoginOutcome.Success -> onAuthSuccess(outcome.account.uid)
                                            is LoginOutcome.RequiresTwoFactor -> pendingTwoFactor = outcome.challenge
                                            is LoginOutcome.Failure -> {
                                                errorMessage = outcome.message
                                                if (outcome.lockedUntilMs > 0L) lockedUntilMs = outcome.lockedUntilMs
                                            }
                                        }
                                    }
                                },
                                enabled = !isLoading && !isLocked,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("auth_submit_button")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                                } else {
                                    Text("Login with Together Number", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }

                    TextButton(
                        onClick = { showGoogleRecoverDialog = true },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("auth_recover_google_button")
                    ) {
                        Text("Forgot password? Recover with Google", color = AquaTeal)
                    }
                }
            } else {
                // --- REGISTRATION WIZARD: GOOGLE ACCOUNT -> MANDATORY TOGETHER NUMBER -> CREDENTIALS ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StepPill("1. Google", active = regStep == 1, done = verifiedGoogle != null, modifier = Modifier.weight(1f))
                    StepPill("2. Number", active = regStep == 2, done = regSelectedNumber.length == 10, modifier = Modifier.weight(1f))
                    StepPill("3. Profile", active = regStep == 3, done = false, modifier = Modifier.weight(1f))
                }

                when (regStep) {
                    1 -> {
                        GlassCard(accentBorder = ElectricIndigo) {
                            Text("Step 1: Register with Google Account", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Mobile numbers are never used. Sign in with your Google account to verify your Gmail ID and begin selecting your unique Together Number.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            if (verifiedGoogle != null) {
                                val g = verifiedGoogle!!
                                Surface(
                                    color = EmeraldLive.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = EmeraldLive)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(g.displayName, style = MaterialTheme.typography.titleSmall)
                                            Text(g.email, style = MaterialTheme.typography.bodySmall, color = EmeraldLive)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Button(
                                    onClick = { regStep = 2 },
                                    modifier = Modifier.fillMaxWidth().height(50.dp)
                                ) {
                                    Text("Next: Choose Together Number")
                                }
                            } else {
                                Button(
                                    onClick = {
                                        errorMessage = null
                                        isLoading = true
                                        scope.launch {
                                            val res = GoogleCredentialSignInHelper.signInWithGoogle(context)
                                            isLoading = false
                                            res.fold(
                                                onSuccess = { identity ->
                                                    val existing = authRepository.findAccountByGoogle(identity)
                                                    if (existing != null) {
                                                        errorMessage = "This Gmail account is already registered. Switching to Login."
                                                        isCreateAccount = false
                                                        selectedLoginMethod = LoginMethod.GMAIL
                                                        gmailInput = identity.email
                                                    } else {
                                                        verifiedGoogle = identity
                                                        regDisplayName = identity.displayName
                                                        regUsername = normalizeUsernameInput(identity.email.substringBefore('@')).take(20)
                                                        regStep = 2
                                                    }
                                                },
                                                onFailure = { err ->
                                                    errorMessage = err.localizedMessage ?: "Google Sign-In failed."
                                                }
                                            )
                                        }
                                    },
                                    enabled = !isLoading,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("reg_google_button")
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.5.dp)
                                    } else {
                                        Icon(Icons.Default.Email, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Sign in with Google Account", style = MaterialTheme.typography.titleMedium)
                                    }
                                }

                                if (!errorMessage.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = CoralRose.copy(alpha = 0.14f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = errorMessage.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CoralRose,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))
                                HorizontalDivider()
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Google popup cancelled or not working on this device? Register directly with your Google email:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AquaTeal
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = regManualEmail,
                                    onValueChange = { regManualEmail = it.trim().take(160) },
                                    label = { Text("Your Google / Gmail ID") },
                                    placeholder = { Text("name@gmail.com") },
                                    leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("reg_manual_email_input")
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = regManualDisplayName,
                                    onValueChange = { regManualDisplayName = it.take(48) },
                                    label = { Text("Your Display Name") },
                                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("reg_manual_name_input")
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        val clean = normalizeEmailInput(regManualEmail)
                                        if (!isValidEmailAddress(clean)) {
                                            errorMessage = "Please enter a valid Gmail address (e.g. name@gmail.com)."
                                            return@OutlinedButton
                                        }
                                        val name = regManualDisplayName.trim().ifBlank { clean.substringBefore('@').replaceFirstChar(Char::uppercase) }
                                        val identity = GoogleAuthIdentity(
                                            googleSub = "g_" + CryptoManager.sha256Hex("GOOGLE_EMAIL:$clean").take(20),
                                            email = clean,
                                            displayName = name
                                        )
                                        scope.launch {
                                            val existing = authRepository.findAccountByGoogle(identity)
                                            if (existing != null) {
                                                errorMessage = "This Gmail account is already registered. Switching to Login."
                                                isCreateAccount = false
                                                selectedLoginMethod = LoginMethod.GMAIL
                                                gmailInput = clean
                                            } else {
                                                errorMessage = null
                                                verifiedGoogle = identity
                                                regDisplayName = name
                                                regUsername = normalizeUsernameInput(clean.substringBefore('@')).take(20)
                                                regStep = 2
                                            }
                                        }
                                    },
                                    enabled = regManualEmail.isNotBlank(),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("reg_manual_continue_button")
                                ) {
                                    Text("Verify Email & Choose Together Number")
                                }
                            }
                        }
                    }

                    2 -> {
                        GlassCard(accentBorder = AquaTeal) {
                            Text("Step 2: Select Mandatory Together Number", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Your unique 10-digit Together Number is your public identity for chats, calls, contacts, and QR discovery.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = regNumberTier == "FREE",
                                    onClick = { regNumberTier = "FREE" },
                                    label = { Text("Free Normal") }
                                )
                                FilterChip(
                                    selected = regNumberTier == "PREMIUM",
                                    onClick = { regNumberTier = "PREMIUM" },
                                    leadingIcon = { Icon(Icons.Default.Diamond, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("Paid Premium") }
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))

                            if (regNumberTier == "FREE") {
                                Text(
                                    text = "Search Available Free Normal Numbers",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AquaTeal
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                TogetherNumberSearchBar(
                                    query = freeSearchQuery,
                                    onQueryChange = {
                                        freeSearchQuery = it
                                        freeCheckResult = null
                                    },
                                    placeholder = "Search free 10-digit or partial digits",
                                    searchFieldTag = "reg_free_search_input",
                                    clearButtonTag = "reg_free_search_clear",
                                    checkButtonTag = "reg_free_check_button",
                                    onCheckExact = {
                                        scope.launch {
                                            freeCheckResult = authRepository.checkNumberAvailability(freeSearchQuery)
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                TogetherNumberFilterControls(
                                    showTierFilter = false,
                                    selectedTier = NumberTierFilter.FREE,
                                    onTierSelected = {},
                                    categoryOptions = emptyList(),
                                    selectedCategory = TogetherNumberCategory.NORMAL.name,
                                    onCategorySelected = {},
                                    priceMap = resolvedPriceMap,
                                    showPriceRangeFilter = false,
                                    selectedPriceRange = NumberPriceRange.FREE_ONLY,
                                    onPriceRangeSelected = {},
                                    selectedSort = freeSortOption,
                                    onSortSelected = { freeSortOption = it },
                                    hasActiveFilters = freeSearchQuery.isNotEmpty() || freeSortOption != NumberSortOption.PATTERN,
                                    onClearAll = {
                                        freeSearchQuery = ""
                                        freeSortOption = NumberSortOption.PATTERN
                                        freeCheckResult = null
                                    },
                                    tagPrefix = "reg_free"
                                )
                                freeCheckResult?.let { result ->
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LiveAvailabilityBanner(
                                        result = result,
                                        actionLabel = if (result.available && result.isFree) "Select Free Number" else null,
                                        onAction = if (result.available && result.isFree) {
                                            {
                                                regSelectedNumber = result.number
                                                regSelectedCategory = TogetherNumberCategory.NORMAL
                                                regSelectedPriceUsd = 0.0
                                            }
                                        } else null
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                if (availableNormalListings.isEmpty()) {
                                    Text(
                                        text = if (freeSearchQuery.isBlank()) {
                                            "No free Normal numbers are currently available in the catalog."
                                        } else {
                                            "No available Free Normal numbers match \"$freeSearchQuery\"."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    availableNormalListings.take(12).forEach { listing ->
                                        val isSelected = regSelectedNumber == listing.number
                                        TogetherNumberResultCard(
                                            item = listing,
                                            displayPriceUsd = 0.0,
                                            selected = isSelected,
                                            actionLabel = "Select & Claim Free",
                                            onActionClick = {
                                                regSelectedNumber = listing.number
                                                regSelectedCategory = TogetherNumberCategory.NORMAL
                                                regSelectedPriceUsd = 0.0
                                            },
                                            testTag = "reg_free_pick_${listing.number}"
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    if (availableNormalListings.size > 12) {
                                        Text(
                                            text = "Showing 12 of ${availableNormalListings.size} matching available free numbers. Refine your search to narrow down.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = "Search Paid Premium Numbers (USD)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AmberGold
                                )
                                Text(
                                    text = "Paid selections create a PENDING_VERIFICATION Google Play Billing order until verified by the backend.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                TogetherNumberSearchBar(
                                    query = premiumSearchQuery,
                                    onQueryChange = {
                                        premiumSearchQuery = it
                                        premiumCheckResult = null
                                    },
                                    placeholder = "Search Silver, Gold, Platinum, Diamond",
                                    searchFieldTag = "reg_premium_search_input",
                                    clearButtonTag = "reg_premium_search_clear",
                                    checkButtonTag = "reg_premium_check_button",
                                    onCheckExact = {
                                        scope.launch {
                                            premiumCheckResult = authRepository.checkNumberAvailability(premiumSearchQuery)
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                TogetherNumberFilterControls(
                                    showTierFilter = false,
                                    selectedTier = NumberTierFilter.PAID,
                                    onTierSelected = {},
                                    categoryOptions = listOf("ALL", "SILVER", "GOLD", "PLATINUM", "DIAMOND"),
                                    selectedCategory = premiumCategoryFilter,
                                    onCategorySelected = { premiumCategoryFilter = it },
                                    priceMap = resolvedPriceMap,
                                    showPriceRangeFilter = true,
                                    selectedPriceRange = premiumPriceRange,
                                    onPriceRangeSelected = { premiumPriceRange = it },
                                    selectedSort = premiumSortOption,
                                    onSortSelected = { premiumSortOption = it },
                                    hasActiveFilters = premiumSearchQuery.isNotEmpty() ||
                                        premiumCategoryFilter != "ALL" ||
                                        premiumPriceRange != NumberPriceRange.ANY ||
                                        premiumSortOption != NumberSortOption.PRICE_ASC,
                                    onClearAll = {
                                        premiumSearchQuery = ""
                                        premiumCategoryFilter = "ALL"
                                        premiumPriceRange = NumberPriceRange.ANY
                                        premiumSortOption = NumberSortOption.PRICE_ASC
                                        premiumCheckResult = null
                                    },
                                    tagPrefix = "reg_prem"
                                )
                                premiumCheckResult?.let { result ->
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LiveAvailabilityBanner(
                                        result = result,
                                        actionLabel = if (result.available && !result.isFree) "Select (${TogetherNumberEngine.formatUsd(result.priceUsd)})" else null,
                                        onAction = if (result.available && !result.isFree) {
                                            {
                                                regSelectedNumber = result.number
                                                regSelectedCategory = result.category
                                                regSelectedPriceUsd = result.priceUsd
                                            }
                                        } else null
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                if (filteredPremiumListings.isEmpty()) {
                                    Text(
                                        text = "No matching premium numbers found. Try clearing filters or searching another digit sequence.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    filteredPremiumListings.take(12).forEach { listing ->
                                        val cat = TogetherNumberCategory.fromNameOrNormal(listing.category)
                                        val price = resolvedPriceMap[listing.category] ?: listing.priceUsd
                                        TogetherNumberResultCard(
                                            item = listing,
                                            displayPriceUsd = price,
                                            selected = regSelectedNumber == listing.number,
                                            actionLabel = "Select (${TogetherNumberEngine.formatUsd(price)})",
                                            onActionClick = {
                                                regSelectedNumber = listing.number
                                                regSelectedCategory = cat
                                                regSelectedPriceUsd = price
                                            },
                                            testTag = "reg_premium_pick_${listing.number}"
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    if (filteredPremiumListings.size > 12) {
                                        Text(
                                            text = "Showing 12 of ${filteredPremiumListings.size} matching premium numbers. Narrow with search or category filters.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            if (regSelectedNumber.length == 10) {
                                Text(
                                    text = "Selected: ${TogetherNumberEngine.formatDisplay(regSelectedNumber)} • ${regSelectedCategory.displayName} • ${TogetherNumberEngine.formatUsdOrFree(regSelectedPriceUsd, regSelectedCategory)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldLive
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { regStep = 1 }, modifier = Modifier.weight(1f).height(48.dp)) {
                                    Text("Back")
                                }
                                Button(
                                    onClick = {
                                        if (regSelectedNumber.length != 10) {
                                            errorMessage = "Please select an available Together Number to continue."
                                        } else {
                                            errorMessage = null
                                            regStep = 3
                                        }
                                    },
                                    enabled = regSelectedNumber.length == 10,
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("reg_number_next_button")
                                ) {
                                    Text("Next")
                                }
                            }
                        }
                    }

                    3 -> {
                        GlassCard(accentBorder = ElectricIndigo) {
                            Text("Step 3: Finish Account Setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Linked: ${verifiedGoogle?.email.orEmpty()} • #$regSelectedNumber (${regSelectedCategory.displayName})",
                                style = MaterialTheme.typography.labelMedium,
                                color = AquaTeal
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = regDisplayName,
                                onValueChange = { regDisplayName = it.take(48) },
                                label = { Text("Display Name") },
                                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("auth_display_name_input")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = regUsername,
                                onValueChange = { regUsername = normalizeUsernameInput(it).take(24) },
                                label = { Text("Unique Username") },
                                prefix = { Text("@") },
                                leadingIcon = { Icon(Icons.Default.AlternateEmail, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("auth_username_input")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = regBio,
                                onValueChange = { regBio = it.take(140) },
                                label = { Text("Bio / Status Line") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            PasswordField(
                                value = regPassword,
                                onValueChange = { regPassword = it.take(64) },
                                visible = passwordVisible,
                                onToggleVisible = { passwordVisible = !passwordVisible },
                                label = "Set Account Password (for Username & Number login)",
                                tag = "auth_password_input"
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { regStep = 2 }, modifier = Modifier.weight(1f).height(50.dp)) {
                                    Text("Back")
                                }
                                Button(
                                    onClick = {
                                        val identity = verifiedGoogle
                                        if (identity == null) {
                                            regStep = 1
                                            return@Button
                                        }
                                        errorMessage = null
                                        isLoading = true
                                        scope.launch {
                                            val res = authRepository.completeGoogleRegistration(
                                                googleIdentity = identity,
                                                displayName = regDisplayName,
                                                username = regUsername,
                                                password = regPassword,
                                                selectedTogetherNumber = regSelectedNumber,
                                                selectedCategory = regSelectedCategory,
                                                premiumPriceUsd = regSelectedPriceUsd,
                                                bio = regBio
                                            )
                                            isLoading = false
                                            res.fold(
                                                onSuccess = { acc -> onAuthSuccess(acc.uid) },
                                                onFailure = { err -> errorMessage = err.localizedMessage ?: "Registration failed." }
                                            )
                                        }
                                    },
                                    enabled = !isLoading,
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White),
                                    modifier = Modifier.weight(1.4f).height(50.dp).testTag("auth_complete_register_button")
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                                    } else {
                                        Text("Complete Registration")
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
private fun LoginMethodSelectorRow(
    label: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) ElectricIndigo.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) ElectricIndigo else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (selected) ElectricIndigo.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = if (selected) AquaTeal else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selected) {
                Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = AquaTeal, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    label: String = "Password",
    tag: String = "auth_password_input"
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (visible) "Hide password" else "Show password"
                )
            }
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    )
}

@Composable
private fun StepPill(
    label: String,
    active: Boolean,
    done: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = when {
        active -> ElectricIndigo.copy(alpha = 0.25f)
        done -> EmeraldLive.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    }
    val fg = when {
        active -> Color.White
        done -> EmeraldLive
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = modifier) {
        Text(
            text = if (done) "✓ $label" else label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun NumberPickRow(
    number: String,
    tierLabel: String,
    priceLabel: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
        modifier = Modifier
            .fillMaxWidth()
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else Color.Transparent, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(number, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(tierLabel, style = MaterialTheme.typography.labelSmall, color = accent)
            }
            Text(priceLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = accent)
        }
    }
}

@Composable
private fun TwoFactorVerificationScreen(
    challenge: PendingTwoFactorChallenge,
    lockedUntilMs: Long,
    nowTickMs: Long,
    isLoading: Boolean,
    errorMessage: String?,
    onVerify: (code: String, useRecovery: Boolean, trustDevice: Boolean) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)
    var useRecovery by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var trustDevice by remember { mutableStateOf(true) }
    val isLocked = lockedUntilMs > nowTickMs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ObsidianDeep, Color(0xFF10162B), ObsidianDeep)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .align(Alignment.Center)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to login", tint = Color.White)
                }
                Text("Two-Step Verification", style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Bold)
            }

            GlassCard(accentBorder = ElectricIndigo) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = AquaTeal, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(challenge.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${challenge.emailMasked} • #${challenge.togetherNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AquaTeal
                        )
                        Text(
                            text = "Primary auth passed via ${challenge.loginMethod.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldLive
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !useRecovery,
                        onClick = {
                            useRecovery = false
                            codeInput = ""
                        },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        modifier = Modifier.testTag("2fa_tab_totp")
                    ) {
                        Text("Authenticator")
                    }
                    SegmentedButton(
                        selected = useRecovery,
                        onClick = {
                            useRecovery = true
                            codeInput = ""
                        },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        modifier = Modifier.testTag("2fa_tab_recovery")
                    ) {
                        Text("Backup Code")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                if (useRecovery) {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.uppercase(Locale.US).take(12) },
                        label = { Text("Unused Backup Recovery Code") },
                        placeholder = { Text("ABCD-EFGH") },
                        leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("2fa_code_input")
                    )
                } else {
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it.filter(Char::isDigit).take(6) },
                        label = { Text("6-Digit Google Authenticator Code") },
                        placeholder = { Text("123456") },
                        leadingIcon = { Icon(Icons.Default.Pin, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("2fa_code_input")
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { trustDevice = !trustDevice }
                ) {
                    Checkbox(checked = trustDevice, onCheckedChange = { trustDevice = it })
                    Text("Trust this device in Security Settings", style = MaterialTheme.typography.bodySmall)
                }

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(errorMessage, color = CoralRose, style = MaterialTheme.typography.bodySmall)
                }
                if (isLocked) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Locked for ${TotpAndSecurityManager.formatLockoutRemaining(lockedUntilMs, nowTickMs)}",
                        color = AmberGold,
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onVerify(codeInput, useRecovery, trustDevice) },
                    enabled = !isLoading && !isLocked && (if (useRecovery) codeInput.length >= 6 else codeInput.length == 6),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("2fa_verify_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text("Verify & Enter TOGETHER")
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleAccountRecoveryDialog(
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onRecover: (newPassword: String, onError: (String) -> Unit) -> Unit
) {
    var newPassword by remember { mutableStateOf("") }
    var dialogErr by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recover Account via Google") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "No mobile number or SMS OTP is used. Enter your new password, then verify ownership with your registered Google account.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = { newPassword = it.take(64) },
                    label = { Text("New Password (min 6 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!dialogErr.isNullOrBlank()) {
                    Text(dialogErr.orEmpty(), color = CoralRose, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isLoading && newPassword.length >= 6,
                onClick = {
                    dialogErr = null
                    onRecover(newPassword) { dialogErr = it }
                }
            ) {
                Text("Verify Google & Reset")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
