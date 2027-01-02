package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.AppLanguage
import com.example.core.LocalAppLanguage
import com.example.core.LocalAppStrings
import com.example.core.ReaderMode
import com.example.core.ReaderSettings
import com.example.core.StoredSession
import com.example.core.SupabaseConfig
import com.example.data.remote.AuthSettingsStatus
import com.example.data.repository.SyncState
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.CardSlate
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SapphireBlue
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusEmerald

@Composable
fun ProfileScreen(
    session: StoredSession,
    isSessionLoaded: Boolean,
    syncState: SyncState,
    authSettingsStatus: AuthSettingsStatus,
    readerSettings: ReaderSettings,
    isBusy: Boolean,
    authError: String?,
    authInfoMessage: String?,
    pendingVerificationEmail: String? = null,
    otpCooldownSeconds: Int = 0,
    profileSaveError: String?,
    profileSavedToken: Int,
    onClearAuthError: () -> Unit,
    onClearAuthInfo: () -> Unit,
    onClearPendingVerification: () -> Unit = {},
    onClearProfileError: () -> Unit,
    onRetrySync: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onGoogleSignIn: (Activity) -> Unit,
    onGoogleBrowserSignIn: (Activity) -> Unit,
    onSignUp: (String, String, String, String) -> Unit,
    onVerifySignupOtp: (String) -> Unit = {},
    onVerifyConfirmationLink: (String) -> Unit = {},
    onCheckConfirmedViaEmailLink: () -> Unit = {},
    onResendSignupOtp: () -> Unit = {},
    onResetPassword: (String, String) -> Unit,
    onSignOut: () -> Unit,
    onUpdateProfile: (String, String, Uri?, String) -> Unit,
    onOpenDeveloperConsole: () -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectReaderMode: (ReaderMode) -> Unit
) {
    val strings = LocalAppStrings.current
    val currentLang = LocalAppLanguage.current
    val activity = LocalContext.current as? Activity
    val clipboard = LocalClipboardManager.current
    val previewAvatar = if (LocalInspectionMode.current) painterResource(R.drawable.img_avatar_default) else null

    var isSignUpMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var otpCode by remember(pendingVerificationEmail) { mutableStateOf("") }
    var confirmationLink by remember(pendingVerificationEmail) { mutableStateOf("") }
    var showLinkInput by remember(pendingVerificationEmail) { mutableStateOf(false) }
    var showTemplateHelp by remember(pendingVerificationEmail) { mutableStateOf(false) }
    var copiedTemplate by remember(pendingVerificationEmail) { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var displayName by remember(session.userId, session.displayName) { mutableStateOf(session.displayName) }
    var bio by remember(session.userId, session.bio) { mutableStateOf(session.bio) }
    var selectedAvatarUri by remember(session.userId, profileSavedToken) { mutableStateOf<Uri?>(null) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onClearProfileError()
            selectedAvatarUri = uri
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.navProfile, style = MaterialTheme.typography.headlineLarge)
                if (isSessionLoaded && session.isDeveloperAuthorized) {
                    ConnectionStatusPill(syncState = syncState, onRetry = onRetrySync)
                }
            }
        }

        // Auth / Profile Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                border = BorderStroke(1.dp, HairlineSlate)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = selectedAvatarUri ?: session.avatarUrl.ifBlank { R.drawable.img_avatar_default },
                        contentDescription = stringResource(R.string.cd_user_avatar),
                        placeholder = previewAvatar,
                        error = previewAvatar,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                    )

                    if (!isSessionLoaded) {
                        CircularProgressIndicator(
                            color = ElectricViolet,
                            modifier = Modifier
                                .padding(vertical = 20.dp)
                                .size(32.dp)
                                .testTag("session_restore_loading")
                        )
                    } else if (session.isSignedIn) {
                        Text(session.displayName.ifBlank { session.email }, style = MaterialTheme.typography.titleLarge)
                        Text(session.email, style = MaterialTheme.typography.bodyMedium, color = AuroraCyan)

                        if (session.isDeveloperAuthorized) {
                            StatusBadge(strings.developerMode, StatusEmerald)
                            Button(
                                onClick = onOpenDeveloperConsole,
                                colors = ButtonDefaults.buttonColors(containerColor = SapphireBlue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("profile_open_developer_console")
                            ) {
                                Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(strings.adminDashboard, fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                avatarPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("pick_avatar_button")
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.changeAvatar)
                        }
                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it; onClearProfileError() },
                            label = { Text(strings.displayName) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("profile_display_name_input")
                        )
                        OutlinedTextField(
                            value = bio,
                            onValueChange = { bio = it; onClearProfileError() },
                            label = { Text(strings.bio) },
                            modifier = Modifier.fillMaxWidth().testTag("profile_bio_input")
                        )
                        if (!profileSaveError.isNullOrBlank()) {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = StatusCrimson.copy(alpha = 0.12f)),
                                border = BorderStroke(1.dp, StatusCrimson.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("profile_save_error_banner")
                            ) {
                                Text(
                                    text = profileSaveError,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StatusCrimson,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        Button(
                            onClick = { onUpdateProfile(displayName, bio, selectedAvatarUri, session.avatarUrl) },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_profile_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(strings.saveProfile)
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            border = BorderStroke(1.dp, StatusCrimson.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = StatusCrimson)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.signOut, color = StatusCrimson)
                        }
                    } else if (!pendingVerificationEmail.isNullOrBlank()) {
                        // OTP + Confirmation Link Verification Card (blocks direct access until verified)
                        val tokenTemplateSnippet = remember {
                            """<h2>رمز تفعيل حسابك في MY MANGA</h2>
<p>أدخل الرمز التالي داخل التطبيق:</p>
<p style="font-size:24px;font-weight:bold;letter-spacing:4px;">{{ .Token }}</p>
<p>أو اضغط الرابط للتفعيل المباشر:</p>
<p><a href="{{ .ConfirmationURL }}">تفعيل الحساب</a></p>"""
                        }
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = CardSlate),
                            border = BorderStroke(1.dp, AuroraCyan.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("signup_otp_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = AuroraCyan,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = when (currentLang) {
                                        AppLanguage.AR -> "تأكيد البريد الإلكتروني"
                                        AppLanguage.FR -> "Vérification de l'e-mail"
                                        AppLanguage.EN -> "Email Verification"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when (currentLang) {
                                        AppLanguage.AR -> "تم طلب رسالة التفعيل إلى:\n$pendingVerificationEmail"
                                        AppLanguage.FR -> "E-mail de vérification envoyé à :\n$pendingVerificationEmail"
                                        AppLanguage.EN -> "Verification email requested for:\n$pendingVerificationEmail"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AuroraCyan,
                                    textAlign = TextAlign.Center
                                )
                                // Clear reminder to check Spam / Promotions / All Mail
                                Card(
                                    shape = RoundedCornerShape(12.dp),
                                    colors = CardDefaults.cardColors(containerColor = StatusAmber.copy(alpha = 0.10f)),
                                    border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("otp_spam_reminder_banner")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            Icons.Rounded.Info,
                                            contentDescription = null,
                                            tint = StatusAmber,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = when (currentLang) {
                                                AppLanguage.AR -> "تحقق من الرسائل غير المرغوب فيها (Spam) والترويجية (Promotions) و«كل البريد» (All Mail). إذا وصلتك رسالة برابط فقط دون رمز رقمي، يمكنك الضغط على الرابط أو لصقه بالأسفل؛ ولاستلام رمز رقمي يجب تضمين {{ .Token }} في قالب Confirm signup بـ Supabase."
                                                AppLanguage.FR -> "Vérifiez les Spams, Promotions et « Tous les messages ». Si l'e-mail contient uniquement un lien sans code, utilisez le lien ci-dessous ; pour recevoir un code, ajoutez {{ .Token }} au modèle « Confirm signup » dans Supabase."
                                                AppLanguage.EN -> "Check Spam, Promotions, and All Mail. If your email contains a link instead of a numeric code, tap or paste it below; to send codes, the Supabase \"Confirm signup\" template must include {{ .Token }}."
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = StatusAmber
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = otpCode,
                                    onValueChange = {
                                        otpCode = it
                                        formError = null
                                        onClearAuthError()
                                    },
                                    label = {
                                        Text(
                                            when (currentLang) {
                                                AppLanguage.AR -> "رمز التحقق (6-8 أرقام)"
                                                AppLanguage.FR -> "Code OTP (6 à 8 chiffres)"
                                                AppLanguage.EN -> "OTP Code (6–8 digits)"
                                            }
                                        )
                                    },
                                    placeholder = { Text("123456") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("signup_otp_input")
                                )
                                val otpError = formError ?: authError
                                otpError?.let { err ->
                                    Card(
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(containerColor = StatusCrimson.copy(alpha = 0.12f)),
                                        border = BorderStroke(1.dp, StatusCrimson.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("otp_error_banner")
                                    ) {
                                        Text(
                                            text = err,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = StatusCrimson,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                if (!authInfoMessage.isNullOrBlank()) {
                                    Card(
                                        shape = RoundedCornerShape(10.dp),
                                        colors = CardDefaults.cardColors(containerColor = StatusEmerald.copy(alpha = 0.10f)),
                                        border = BorderStroke(1.dp, StatusEmerald.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("otp_info_banner")
                                    ) {
                                        Text(
                                            text = authInfoMessage,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = StatusEmerald,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                                Button(
                                    onClick = {
                                        val trimmed = otpCode.trim()
                                        if (trimmed.length < 4) {
                                            formError = when (currentLang) {
                                                AppLanguage.AR -> "أدخل رمز التحقق (6-8 أرقام) أو افتح خيار رابط التأكيد بالأسفل."
                                                AppLanguage.FR -> "Entrez un code OTP valide ou utilisez le lien ci-dessous."
                                                AppLanguage.EN -> "Enter a valid 6–8 digit OTP code or use the confirmation link option below."
                                            }
                                        } else {
                                            formError = null
                                            onVerifySignupOtp(trimmed)
                                        }
                                    },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("verify_otp_button")
                                ) {
                                    if (isBusy) {
                                        CircularProgressIndicator(
                                            color = Color.White,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = when (currentLang) {
                                            AppLanguage.AR -> "تأكيد الرمز وتفعيل الحساب"
                                            AppLanguage.FR -> "Confirmer et activer"
                                            AppLanguage.EN -> "Verify & Activate Account"
                                        },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                // One-tap check for users who already clicked the confirmation link in their email
                                OutlinedButton(
                                    onClick = {
                                        formError = null
                                        onClearAuthError()
                                        onCheckConfirmedViaEmailLink()
                                    },
                                    enabled = !isBusy,
                                    border = BorderStroke(1.dp, StatusEmerald.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("check_email_link_confirmed_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.MarkEmailRead,
                                        contentDescription = null,
                                        tint = StatusEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = when (currentLang) {
                                            AppLanguage.AR -> "فعّلت عبر الرابط في البريد؟ تحقق الآن"
                                            AppLanguage.FR -> "Déjà confirmé via le lien ? Vérifier"
                                            AppLanguage.EN -> "Confirmed via email link? Check now"
                                        },
                                        color = StatusEmerald,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }

                                // Expandable fallback: paste confirmation link directly
                                TextButton(
                                    onClick = { showLinkInput = !showLinkInput },
                                    enabled = !isBusy,
                                    modifier = Modifier.fillMaxWidth().testTag("toggle_confirmation_link_button")
                                ) {
                                    Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp), tint = AuroraCyan)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = when (currentLang) {
                                            AppLanguage.AR -> "لديّ رابط تأكيد بدلاً من رمز"
                                            AppLanguage.FR -> "J'ai un lien de confirmation"
                                            AppLanguage.EN -> "I have a confirmation link instead"
                                        },
                                        color = AuroraCyan,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        if (showLinkInput) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = AuroraCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                AnimatedVisibility(visible = showLinkInput) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = confirmationLink,
                                            onValueChange = {
                                                confirmationLink = it
                                                formError = null
                                                onClearAuthError()
                                            },
                                            label = {
                                                Text(
                                                    when (currentLang) {
                                                        AppLanguage.AR -> "رابط التأكيد (mymanga:// أو رابط Supabase)"
                                                        AppLanguage.FR -> "Lien de confirmation"
                                                        AppLanguage.EN -> "Confirmation URL"
                                                    }
                                                )
                                            },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("confirmation_link_input")
                                        )
                                        Button(
                                            onClick = {
                                                val link = confirmationLink.trim()
                                                if (link.isBlank()) {
                                                    formError = when (currentLang) {
                                                        AppLanguage.AR -> "الصق رابط التأكيد كاملاً من الرسالة."
                                                        AppLanguage.FR -> "Collez le lien complet depuis l'e-mail."
                                                        AppLanguage.EN -> "Paste the full confirmation URL from the email."
                                                    }
                                                } else {
                                                    formError = null
                                                    onVerifyConfirmationLink(link)
                                                }
                                            },
                                            enabled = !isBusy,
                                            colors = ButtonDefaults.buttonColors(containerColor = SapphireBlue),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("verify_confirmation_link_button")
                                        ) {
                                            Text(
                                                text = when (currentLang) {
                                                    AppLanguage.AR -> "تفعيل عبر الرابط"
                                                    AppLanguage.FR -> "Activer via le lien"
                                                    AppLanguage.EN -> "Activate via Link"
                                                },
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }

                                // Expandable copy-paste template instruction (for admins/owners if email omits {{ .Token }})
                                TextButton(
                                    onClick = { showTemplateHelp = !showTemplateHelp },
                                    modifier = Modifier.testTag("toggle_otp_template_help_button")
                                ) {
                                    Text(
                                        text = when (currentLang) {
                                            AppLanguage.AR -> "لم يصلك رمز رقمي؟ عرض قالب Supabase"
                                            AppLanguage.FR -> "Aucun code numérique ? Voir le modèle Supabase"
                                            AppLanguage.EN -> "No numeric code? View Supabase template"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Icon(
                                        if (showTemplateHelp) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                AnimatedVisibility(visible = showTemplateHelp) {
                                    Card(
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = ObsidianBlack),
                                        border = BorderStroke(1.dp, HairlineSlate),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("otp_template_help_card")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = when (currentLang) {
                                                    AppLanguage.AR -> "في لوحة Supabase: Authentication ← Email Templates ← Confirm signup، الصق هذا القالب وأضف mymanga://auth-callback في Redirect URLs:"
                                                    AppLanguage.FR -> "Dans Supabase : Authentication → Email Templates → Confirm signup, collez ce modèle et ajoutez mymanga://auth-callback aux Redirect URLs :"
                                                    AppLanguage.EN -> "In Supabase: Authentication → Email Templates → Confirm signup, paste this template and add mymanga://auth-callback to Redirect URLs:"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = tokenTemplateSnippet,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = AuroraCyan,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(ElevatedObsidian, RoundedCornerShape(8.dp))
                                                    .padding(8.dp)
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(tokenTemplateSnippet))
                                                    copiedTemplate = true
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(48.dp)
                                                    .testTag("copy_otp_template_button")
                                            ) {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    when (currentLang) {
                                                        AppLanguage.AR -> if (copiedTemplate) "✓ تم نسخ القالب" else "نسخ قالب Confirm signup"
                                                        AppLanguage.FR -> if (copiedTemplate) "✓ Modèle copié" else "Copier le modèle"
                                                        AppLanguage.EN -> if (copiedTemplate) "✓ Template copied" else "Copy Confirm signup template"
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(color = HairlineSlate)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    TextButton(
                                        onClick = { onResendSignupOtp() },
                                        enabled = !isBusy && otpCooldownSeconds <= 0,
                                        modifier = Modifier.testTag("resend_otp_button")
                                    ) {
                                        Text(
                                            when (currentLang) {
                                                AppLanguage.AR -> if (otpCooldownSeconds > 0) "إعادة إرسال (${otpCooldownSeconds}ث)" else "إعادة إرسال الرمز"
                                                AppLanguage.FR -> if (otpCooldownSeconds > 0) "Renvoyer (${otpCooldownSeconds}s)" else "Renvoyer le code"
                                                AppLanguage.EN -> if (otpCooldownSeconds > 0) "Resend (${otpCooldownSeconds}s)" else "Resend Code"
                                            }
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            otpCode = ""
                                            confirmationLink = ""
                                            showLinkInput = false
                                            showTemplateHelp = false
                                            copiedTemplate = false
                                            formError = null
                                            isSignUpMode = true
                                            onClearPendingVerification()
                                        },
                                        enabled = !isBusy,
                                        modifier = Modifier.testTag("change_email_otp_button")
                                    ) {
                                        Text(
                                            when (currentLang) {
                                                AppLanguage.AR -> "تغيير البريد"
                                                AppLanguage.FR -> "Changer d'e-mail"
                                                AppLanguage.EN -> "Change Email"
                                            },
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            strings.signedOutHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Option 1: Google One Tap / Credential Manager
                        Button(
                            onClick = {
                                formError = null
                                onClearAuthError()
                                onClearAuthInfo()
                                if (activity == null) {
                                    formError = "تعذر فتح شاشة تسجيل الدخول عبر Google."
                                } else {
                                    onGoogleSignIn(activity)
                                }
                            },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF1F1F1F)
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("google_sign_in_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    color = SapphireBlue,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(Icons.Rounded.AccountCircle, contentDescription = null, tint = SapphireBlue)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when (currentLang) {
                                    AppLanguage.AR -> "تسجيل الدخول بـ Google (One Tap)"
                                    AppLanguage.FR -> "Connexion Google (One Tap)"
                                    AppLanguage.EN -> "Google One Tap Sign-In"
                                },
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Option 2: Chrome Custom Tabs OAuth (mymanga://auth-callback)
                        OutlinedButton(
                            onClick = {
                                formError = null
                                onClearAuthError()
                                onClearAuthInfo()
                                if (activity == null) {
                                    formError = "تعذر فتح المتصفح لتسجيل الدخول."
                                } else {
                                    onGoogleBrowserSignIn(activity)
                                }
                            },
                            enabled = !isBusy,
                            border = BorderStroke(1.dp, SapphireBlue.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("google_oauth_browser_button")
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, tint = AuroraCyan, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when (currentLang) {
                                    AppLanguage.AR -> "المتابعة عبر المتصفح (Chrome OAuth)"
                                    AppLanguage.FR -> "Continuer via Chrome OAuth"
                                    AppLanguage.EN -> "Continue via Chrome Custom Tabs"
                                },
                                color = AuroraCyan,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Text(
                            text = when (currentLang) {
                                AppLanguage.AR -> "اختر Google One Tap أو Chrome OAuth (الرابط الراجع: ${SupabaseConfig.OAUTH_REDIRECT_URI})"
                                AppLanguage.FR -> "Choisissez Google One Tap ou Chrome OAuth (${SupabaseConfig.OAUTH_REDIRECT_URI})"
                                AppLanguage.EN -> "Choose Google One Tap or Chrome OAuth (Redirect: ${SupabaseConfig.OAUTH_REDIRECT_URI})"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (!authInfoMessage.isNullOrBlank()) {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = StatusAmber.copy(alpha = 0.12f)),
                                border = BorderStroke(1.dp, StatusAmber.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_info_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = StatusAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        authInfoMessage,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StatusAmber
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), color = HairlineSlate)
                            Text(strings.orDivider, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            HorizontalDivider(modifier = Modifier.weight(1f), color = HairlineSlate)
                        }

                        if (isSignUpMode) {
                            OutlinedTextField(
                                value = displayName,
                                onValueChange = { displayName = it },
                                label = { Text(strings.displayName) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it; formError = null; onClearAuthError() },
                            label = { Text(strings.email) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("auth_email_input")
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; formError = null; onClearAuthError() },
                            label = { Text(strings.password) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("auth_password_input")
                        )

                        val displayedError = formError ?: authError
                        displayedError?.let { err ->
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = StatusCrimson.copy(alpha = 0.12f)),
                                border = BorderStroke(1.dp, StatusCrimson.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth().testTag("auth_error_banner")
                            ) {
                                Text(
                                    err,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = StatusCrimson,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        // Validates format locally then sends directly to Supabase Auth
                        Button(
                            onClick = {
                                val trimmedEmail = email.trim()
                                when {
                                    !trimmedEmail.contains("@") || !trimmedEmail.contains(".") -> formError = strings.invalidEmailError
                                    password.length < 6 -> formError = strings.shortPasswordError
                                    else -> {
                                        formError = null
                                        onClearAuthError()
                                        if (isSignUpMode) {
                                            onSignUp(trimmedEmail, password, displayName, strings.confirmEmailHint)
                                        } else {
                                            onSignIn(trimmedEmail, password)
                                        }
                                    }
                                }
                            },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("auth_submit_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp).testTag("auth_loading_indicator")
                                )
                            } else {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isSignUpMode) strings.signUp else strings.signIn, fontWeight = FontWeight.Bold)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { isSignUpMode = !isSignUpMode; formError = null }) {
                                Text(if (isSignUpMode) strings.signIn else strings.signUp)
                            }
                            TextButton(
                                onClick = {
                                    val trimmedEmail = email.trim()
                                    when {
                                        !trimmedEmail.contains("@") -> formError = strings.invalidEmailError
                                        else -> {
                                            formError = null
                                            onResetPassword(trimmedEmail, strings.resetSent)
                                        }
                                    }
                                },
                                enabled = !isBusy
                            ) {
                                Text(strings.forgotPassword)
                            }
                        }
                    }
                }
            }
        }

        // Supabase Auth Settings Status Card (Developer only, never flashed before session load)
        if (isSessionLoaded && session.isDeveloperAuthorized) {
            item {
                SupabaseAuthDiagnosticsCard(
                    status = authSettingsStatus,
                    isBusy = isBusy,
                    currentLang = currentLang,
                    onRecheck = onRetrySync
                )
            }
        }

        // Language Switcher (Arabic RTL, English LTR, French LTR)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                border = BorderStroke(1.dp, HairlineSlate)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = AuroraCyan)
                        Text(strings.language, style = MaterialTheme.typography.titleMedium)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = currentLang == lang,
                                onClick = { onSelectLanguage(lang) },
                                label = { Text(lang.nativeLabel) },
                                modifier = Modifier.weight(1f).testTag("lang_chip_${lang.code}")
                            )
                        }
                    }
                }
            }
        }

        // Reader Defaults
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
                border = BorderStroke(1.dp, HairlineSlate)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.readerDefaults, style = MaterialTheme.typography.titleMedium)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ReaderMode.VERTICAL to strings.readerVertical,
                            ReaderMode.RTL_PAGED to strings.readerRtl,
                            ReaderMode.LTR_PAGED to strings.readerLtr
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = readerSettings.mode == mode,
                                onClick = { onSelectReaderMode(mode) },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SupabaseAuthDiagnosticsCard(
    status: AuthSettingsStatus,
    isBusy: Boolean,
    currentLang: AppLanguage,
    onRecheck: () -> Unit
) {
    val host = remember {
        SupabaseConfig.url.removePrefix("https://").removePrefix("http://").trimEnd('/')
    }
    val hasIssue = status.checked && (status.isMissingKey || status.isServiceRoleKeyRejected || !status.reachable || !status.googleEnabled)
    val accent = when {
        !status.checked -> AuroraCyan
        status.isMissingKey || status.isServiceRoleKeyRejected || !status.reachable -> StatusCrimson
        !status.googleEnabled -> StatusAmber
        else -> StatusEmerald
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = ElevatedObsidian),
        border = BorderStroke(1.dp, if (hasIssue) accent.copy(alpha = 0.55f) else HairlineSlate),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("supabase_settings_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (hasIssue) Icons.Rounded.WarningAmber else Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = when (currentLang) {
                                AppLanguage.AR -> "حالة إعدادات Supabase Auth"
                                AppLanguage.FR -> "État Supabase Auth"
                                AppLanguage.EN -> "Supabase Auth Settings"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = host,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedButton(
                    onClick = onRecheck,
                    enabled = !isBusy,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("recheck_supabase_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = when (currentLang) {
                            AppLanguage.AR -> "إعادة الفحص"
                            AppLanguage.FR -> "Revérifier"
                            AppLanguage.EN -> "Recheck"
                        },
                        color = accent,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DiagnosticChip(
                    label = when {
                        !status.checked -> "..."
                        status.isServiceRoleKeyRejected -> "مفتاح مرفوض"
                        status.isMissingKey -> "المفتاح مفقود"
                        status.reachable -> "متصل ${status.latencyMs}ms"
                        else -> "غير متصل"
                    },
                    color = when {
                        !status.checked -> AuroraCyan
                        status.reachable -> StatusEmerald
                        else -> StatusCrimson
                    },
                    modifier = Modifier.weight(1f)
                )
                DiagnosticChip(
                    label = if (status.checked && status.reachable) {
                        if (status.emailEnabled) "البريد: ✓" else "البريد: ✗"
                    } else "البريد: —",
                    color = if (status.checked && status.reachable && status.emailEnabled) StatusEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                DiagnosticChip(
                    label = if (status.checked && status.reachable) {
                        if (status.googleEnabled) "Google: ✓" else "Google: معطّل"
                    } else "Google: —",
                    color = when {
                        !status.checked || !status.reachable -> MaterialTheme.colorScheme.onSurfaceVariant
                        status.googleEnabled -> StatusEmerald
                        else -> StatusAmber
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            if (status.message.isNotBlank()) {
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasIssue) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (status.checked && status.reachable && !status.googleEnabled) {
                Text(
                    text = "خطوات التفعيل: لوحة تحكم Supabase → Authentication → Providers → Google → Enable، " +
                        "وأضف ${SupabaseConfig.OAUTH_REDIRECT_URI} داخل Redirect URLs.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardSlate)
                        .padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun DiagnosticChip(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 6.dp)
    )
}
