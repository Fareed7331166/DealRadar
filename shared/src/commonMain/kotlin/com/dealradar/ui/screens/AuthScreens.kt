package com.dealradar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dealradar.data.remote.SocialProvider
import com.dealradar.presentation.AuthViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp

@Composable
fun SignInScreen(reason: String?) {
    val vm = koinVm<AuthViewModel>()
    val nav = koinGet<Navigator>()
    val bus = koinGet<com.dealradar.data.repo.MessageBus>()
    val auth = koinGet<com.dealradar.data.repo.AuthRepository>()
    val s by vm.state.collectAsState()
    val welcome = tr("Signed in")
    LaunchedEffect(s.done) { if (s.done != null) { bus.show(welcome, com.dealradar.data.repo.UiMessage.Kind.Success); nav.back() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Sign in"), { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Sp.l, vertical = Sp.m), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(tr("Sign in or create an account"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
            Text(
                reason ?: tr("Browsing never needs an account. We only ask when you save, redeem or manage something."),
                style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim,
            )
            // One tap, no phone number and no code. Google on Android, Apple on iOS (see platformSocialProviders).
            s.socialProviders.forEach { provider ->
                when (provider) {
                    SocialProvider.Google -> PrimaryButton(tr("Continue with Google"), { vm.signInWith(provider) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.AccountCircle, enabled = !s.busy, loading = s.busy)
                    SocialProvider.Apple -> PrimaryButton(tr("Continue with Apple"), { vm.signInWith(provider) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Person, enabled = !s.busy, loading = s.busy)
                }
            }
            if (s.socialProviders.isEmpty()) Banner(tr("Signing in isn't available on this device."), tone = Tone.Warn)
            s.error?.let { Banner(it, tone = Tone.Error) }
            if (auth.isDemoSignIn) Banner(
                tr("Demo build: this opens a sample account. No Google or Apple account is used and nothing is sent anywhere."),
                tone = Tone.Info,
            )
        }
    }
}
