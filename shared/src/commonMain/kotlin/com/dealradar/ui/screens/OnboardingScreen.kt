package com.dealradar.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.City
import com.dealradar.domain.model.Cities
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.OnboardingStep
import com.dealradar.presentation.OnboardingViewModel
import com.dealradar.ui.common.CircleIconButton
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.GhostButton
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.StepDots
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon
import kotlinx.datetime.Clock

@Composable
fun OnboardingScreen() {
    val vm = koinVm<OnboardingViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    LaunchedEffect(vm) { vm.finished.events.collect { nav.finishOnboarding() } }

    Column(Modifier.fillMaxSize().background(Dr.c.bg).statusBarsPadding().navigationBarsPadding().padding(Sp.l)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.step != OnboardingStep.Welcome) CircleIconButton(Icons.Rounded.ArrowBack, tr("Back"), vm::back) else Spacer(Modifier.size(44.dp))
            Spacer(Modifier.weight(1f))
            StepDots(OnboardingStep.entries.size, s.stepIndex)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(44.dp))
        }
        AnimatedContent(
            s.step, Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut()) }, label = "onboarding",
        ) { step ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (step) {
                    OnboardingStep.Welcome -> Welcome()
                    OnboardingStep.City -> CityStep(s.city, s.waitlisted, vm::pickCity, vm::joinWaitlist)
                    OnboardingStep.Interests -> InterestsStep(s.interests, vm::toggleInterest)
                    OnboardingStep.Location -> LocationStep()
                }
            }
        }
        when (s.step) {
            OnboardingStep.Location -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(tr("Use my location"), { vm.finish(true) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.MyLocation, loading = s.requestingLocation)
                SecondaryButton(tr("Not now, use the city centre"), { vm.finish(false) }, Modifier.fillMaxWidth(), enabled = !s.requestingLocation)
            }
            OnboardingStep.Interests -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PrimaryButton(if (s.interests.isEmpty()) tr("Skip for now") else tr("Continue"), vm::next, Modifier.fillMaxWidth())
            }
            else -> PrimaryButton(if (s.step == OnboardingStep.Welcome) tr("Get started") else tr("Continue"), vm::next, Modifier.fillMaxWidth(), enabled = s.canContinue)
        }
    }
}

@Composable
private fun Welcome() {
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().aspectRatio(1.1f), contentAlignment = Alignment.Center) {
        RadarCanvas(emptyList(), 1.0, null, Clock.System.now(), {}, Modifier.fillMaxSize(), mini = true)
    }
    Text(tr("Real deals, right around you."), style = MaterialTheme.typography.headlineLarge, color = Dr.c.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Text(
        tr("DealRadar finds offers nearby, shows where each one comes from and how fresh it is, and compares prices honestly, including delivery."),
        style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill(tr("No fake countdowns"), icon = Icons.Rounded.CheckCircle, fg = Dr.c.accent, bg = Dr.c.accent.copy(alpha = 0.12f))
        Pill(tr("Sponsored is labelled"), icon = Icons.Rounded.CheckCircle, fg = Dr.c.accent, bg = Dr.c.accent.copy(alpha = 0.12f))
        Pill(tr("Works offline"), icon = Icons.Rounded.CheckCircle, fg = Dr.c.accent, bg = Dr.c.accent.copy(alpha = 0.12f))
    }
}

@Composable
private fun CityStep(selected: City, waitlisted: Set<String>, onPick: (City) -> Unit, onWaitlist: (City) -> Unit) {
    Text(tr("Where are you?"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
    Text(tr("We launch city by city so every deal can be checked locally."), style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
    Cities.all.forEach { c ->
        val sel = c.id == selected.id
        DrCard(Modifier.fillMaxWidth(), onClick = { onPick(c) }, border = if (sel) Dr.c.accent else Dr.c.border, padding = androidx.compose.foundation.layout.PaddingValues(Sp.l)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
                    Text(if (c.launched) tr("Live now") else tr("Coming soon"), style = MaterialTheme.typography.bodySmall, color = if (c.launched) Dr.c.accent else Dr.c.textDim)
                }
                if (c.launched) { if (sel) Icon(Icons.Rounded.CheckCircle, null, tint = Dr.c.accent) }
                else if (c.id in waitlisted) Pill(tr("On the waitlist"), icon = Icons.Rounded.CheckCircle, fg = Dr.c.accent, bg = Dr.c.accent.copy(alpha = 0.12f))
                else GhostButton(tr("Notify me"), { onWaitlist(c) })
            }
        }
    }
    if (!selected.launched) Text(tr("We're not in {c} yet. Join the waitlist, or pick Lahore to explore the app with real-looking demo data.", "c" to selected.name), style = MaterialTheme.typography.bodyMedium, color = Dr.c.warn)
}

@Composable
private fun InterestsStep(selected: Set<Category>, onToggle: (Category) -> Unit) {
    Text(tr("What do you like?"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
    Text(tr("Pick a few. They only change the order of deals; you still see everything."), style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Category.entries.forEach { c -> DrChip(tr(c.label), c in selected, { onToggle(c) }, icon = categoryIcon(c)) }
    }
}

@Composable
private fun LocationStep() {
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { IconBubble(Icons.Rounded.MyLocation, Dr.c.accent, size = 96.dp) }
    Text(tr("Find deals near you"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Text(tr("Your location is optional. If you say no, everything still works from the city centre."), style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Fact(Icons.Rounded.MyLocation, tr("Why we ask"), tr("To show exact distances and what's within walking distance."))
        Fact(Icons.Rounded.Shield, tr("What happens to it"), tr("It stays on this device. We don't upload or sell it."))
        Fact(Icons.Rounded.Tune, tr("Your control"), tr("Turn it off any time in Me → Location."))
    }
}

@Composable
private fun Fact(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Dr.c.surface).border(1.dp, Dr.c.border, RoundedCornerShape(20.dp)).padding(Sp.m), verticalAlignment = Alignment.CenterVertically) {
        IconBubble(icon); Spacer(Modifier.width(12.dp))
        Column { Text(title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text); Text(body, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim) }
    }
}
