package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.AppLanguage
import com.example.core.LocalAppLanguage
import com.example.core.LocalAppStrings
import com.example.core.ReaderMode
import com.example.core.ReaderSettings
import com.example.core.StoredSession
import com.example.data.repository.SyncState
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.StatusBadge
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SapphireBlue
import com.example.ui.theme.StatusCrimson
import com.example.ui.theme.StatusEmerald

@Composable
fun ProfileScreen(
    session: StoredSession,
    isSessionLoaded: Boolean,
    syncState: SyncState,
    readerSettings: ReaderSettings,
    isBusy: Boolean,
    authError: String?,
    onClearAuthError: () -> Unit,
    onRetrySync: () -> Unit,
    onSignIn: (String, String) -> Unit,
    onGoogleSignIn: (Activity) -> Unit,
    onGoogleBrowserSignIn: (Activity) -> Unit,
    onSignUp: (String, String, String, String) -> Unit,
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
    val previewAvatar = if (LocalInspectionMode.current) painterResource(R.drawable.img_avatar_default) else null

    var isSignUpMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var displayName by remember(session.displayName) { mutableStateOf(session.displayName) }
    var bio by remember { mutableStateOf("") }
    var selectedAvatarUri by remember { mutableStateOf<Uri?>(null) }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) selectedAvatarUri = uri }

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
                ConnectionStatusPill(syncState = syncState, onRetry = onRetrySync)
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
                            onValueChange = { displayName = it },
                            label = { Text(strings.displayName) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = bio,
                            onValueChange = { bio = it },
                            label = { Text(strings.bio) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onUpdateProfile(displayName, bio, selectedAvatarUri, session.avatarUrl) },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                            modifier = Modifier.fillMaxWidth().testTag("save_profile_button")
                        ) {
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
                    } else {
                        Text(
                            strings.signedOutHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Google Sign-In button (Credential Manager when configured, else Supabase OAuth browser flow)
                        Button(
                            onClick = {
                                formError = null
                                onClearAuthError()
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
                            Text(strings.signInWithGoogle, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                formError = null
                                onClearAuthError()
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
                                    AppLanguage.FR -> "Continuer via le navigateur (Chrome)"
                                    AppLanguage.EN -> "Continue with Browser (Chrome OAuth)"
                                },
                                color = AuroraCyan,
                                style = MaterialTheme.typography.labelLarge
                            )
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
