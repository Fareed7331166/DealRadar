package com.dealradar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dealradar.data.remote.AppMode
import com.dealradar.data.remote.MockBackend
import com.dealradar.data.remote.SocialProvider
import com.dealradar.presentation.AuthStep
import com.dealradar.presentation.AuthViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.DrTextField
import com.dealradar.ui.common.Divider
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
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
    val s by vm.state.collectAsState()
    val welcome = tr("Signed in")
    LaunchedEffect(s.done) { if (s.done != null) { bus.show(welcome, com.dealradar.data.repo.UiMessage.Kind.Success); nav.back() } }

    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Sign in"), { nav.back() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Sp.l, vertical = Sp.m), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val headline = when {
                s.step == AuthStep.Code -> tr("Enter the 6-digit code")
                s.socialProviders.isNotEmpty() -> tr("Sign in or create an account")
                else -> tr("What's your mobile number?")
            }
            Text(headline, style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
            Text(
                reason ?: if (s.step == AuthStep.Phone) tr("We only ask when you need a one-time code. Browsing never needs an account.") else tr("We sent a code to {p}.", "p" to s.phone),
                style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim,
            )
            if (s.step == AuthStep.Phone) {
                DrTextField(s.phone, vm::onPhone, tr("Mobile number"), leading = Icons.Rounded.Phone, keyboardType = KeyboardType.Phone, prefix = "", placeholder = "0300 1234567", error = s.error)
                PrimaryButton(tr("Send code"), vm::sendCode, Modifier.fillMaxWidth(), icon = Icons.Rounded.Sms, enabled = s.phoneValid, loading = s.busy)
                if (s.socialProviders.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Divider(Modifier.weight(1f))
                        Text(tr("or"), style = MaterialTheme.typography.labelLarge, color = Dr.c.textFaint)
                        Divider(Modifier.weight(1f))
                    }
                    s.socialProviders.forEach { provider ->
                        when (provider) {
                            SocialProvider.Google -> SecondaryButton(tr("Continue with Google"), { vm.signInWith(provider) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.AccountCircle, enabled = !s.busy)
                            SocialProvider.Apple -> SecondaryButton(tr("Continue with Apple"), { vm.signInWith(provider) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Person, enabled = !s.busy)
                        }
                    }
                }
            } else {
                DrTextField(s.code, vm::onCode, tr("Code"), leading = Icons.Rounded.Lock, keyboardType = KeyboardType.NumberPassword, placeholder = "123456", error = s.error)
                PrimaryButton(tr("Verify"), vm::verify, Modifier.fillMaxWidth(), icon = Icons.Rounded.CheckCircle, enabled = s.codeValid, loading = s.busy)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GhostButton(tr("Change number"), vm::editPhone)
                    Spacer(Modifier.weight(1f))
                    if (s.resendIn > 0) Text(tr("Resend in {s}s", "s" to s.resendIn), style = MaterialTheme.typography.labelLarge, color = Dr.c.textFaint)
                    else GhostButton(tr("Resend code"), vm::sendCode)
                }
            }
            if (koinGet<AppMode>().demo) Banner(
                tr("Demo build: no SMS is sent. Use code {code}. Merchant demo number: {m}.", "code" to MockBackend.DEMO_OTP, "m" to MockBackend.DEMO_MERCHANT_PHONE),
                tone = Tone.Info,
            )
        }
    }
}
