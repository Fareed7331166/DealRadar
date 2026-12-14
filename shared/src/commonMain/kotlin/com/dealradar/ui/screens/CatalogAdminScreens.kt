package com.dealradar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import kotlin.time.Duration.Companion.days
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.CatalogValidator
import com.dealradar.domain.logic.Fmt
import com.dealradar.domain.model.Branch
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.AuditEntry
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.Offer
import com.dealradar.domain.model.OfferState
import com.dealradar.presentation.AdminSampleDataViewModel
import com.dealradar.domain.model.SellerKind
import com.dealradar.presentation.AdminMerchantFormViewModel
import com.dealradar.presentation.AdminMerchantViewModel
import com.dealradar.presentation.BranchDraft
import com.dealradar.presentation.MerchantDetailState
import com.dealradar.presentation.PendingAction
import com.dealradar.presentation.AdminMerchantsViewModel
import com.dealradar.presentation.AdminProductFormViewModel
import com.dealradar.presentation.AdminAuditViewModel
import com.dealradar.presentation.AdminProductsViewModel
import com.dealradar.presentation.Navigator
import com.dealradar.presentation.PriceDraft
import com.dealradar.presentation.ProductFormState
import com.dealradar.presentation.Route
import com.dealradar.presentation.VariantDraft
import com.dealradar.ui.common.Banner
import com.dealradar.ui.common.DrCard
import com.dealradar.ui.common.DrChip
import com.dealradar.ui.common.DrSwitch
import com.dealradar.ui.common.DrTextField
import com.dealradar.ui.common.DrTopBar
import com.dealradar.ui.common.EmptyState
import com.dealradar.ui.common.ErrorState
import com.dealradar.ui.common.IconBubble
import com.dealradar.ui.common.Pill
import com.dealradar.ui.common.PrimaryButton
import com.dealradar.ui.common.SecondaryButton
import com.dealradar.ui.common.shortDateTime
import com.dealradar.ui.common.SectionHeader
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.common.rememberNow
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.ArtBox
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon

// DealRadar team only: add merchants and products to the catalogue.

/** Shows [content] to a signed-in admin, and a sign-in prompt to anyone else. The server enforces the role regardless. */
@Composable
private fun AdminGate(signedIn: Boolean, error: String?, content: @Composable () -> Unit) {
    if (signedIn) { content(); return }
    val nav = koinGet<Navigator>()
    val reason = tr("Only DealRadar's team can open this.")
    Column(
        Modifier.fillMaxSize().padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBubble(Icons.Rounded.AdminPanelSettings, Dr.c.violet, size = 88.dp)
        Text(tr("Admin sign-in"), style = MaterialTheme.typography.headlineMedium, color = Dr.c.text)
        Text(reason, style = MaterialTheme.typography.bodyLarge, color = Dr.c.textDim)
        error?.let { Banner(it, tone = Tone.Error) }
        PrimaryButton(tr("Sign in"), { nav.push(Route.SignIn(reason)) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun CategoryChips(selected: Category, onPick: (Category) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Category.entries.forEach { c -> DrChip(tr(c.label), selected == c, { onPick(c) }, icon = categoryIcon(c)) }
    }
}

@Composable
private fun FormProblems(errors: List<String>, error: String?) {
    if (errors.isNotEmpty()) Banner(errors.joinToString("\n"), tone = Tone.Error)
    error?.let { Banner(it, tone = Tone.Error) }
}

// ------------------------------------------------------------------------------------------------------------------
// Merchants
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun AdminMerchantsScreen() {
    val vm = koinVm<AdminMerchantsViewModel>()
    val sampleVm = koinVm<AdminSampleDataViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    val sample by sampleVm.state.collectAsState()
    LaunchedEffect(sample.added, sample.addedNew, sample.refreshed) { if (sample.added != null || sample.addedNew != null || sample.refreshed != null) vm.reload() }
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Merchants"), { nav.back() })
        AdminGate(s.signedIn, s.error) {
            when {
                s.loading && s.items.isEmpty() -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Skeleton(Modifier.fillMaxWidth().height(56.dp)); Skeleton(Modifier.fillMaxWidth().height(120.dp)); Skeleton(Modifier.fillMaxWidth().height(120.dp))
                }
                s.error != null && s.items.isEmpty() -> ErrorState(s.error!!, vm::reload)
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item("add") { PrimaryButton(tr("Add a merchant"), { nav.push(Route.AdminNewMerchant) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) }
                    if (sample.available && s.items.isEmpty() && !s.loading) item("sample") { SampleDataCard(sample, sampleVm::load) }
                    if (s.items.isEmpty()) item("empty") {
                        EmptyState(Icons.Rounded.Storefront, tr("No merchants yet"), tr("Add the first one. Its owner can then sign in and create offers."))
                    }
                    items(s.items, key = { it.merchant.id }) { a -> MerchantCard(a) { nav.push(Route.AdminMerchantDetail(a.merchant.id)) } }
                    if (sample.available && s.items.isNotEmpty()) item("addNew") { AddNewSampleCard(sample, sampleVm::addNew, sampleVm::refresh) }
                    item("end") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun MerchantCard(a: AdminMerchant, onClick: () -> Unit) {
    val m = a.merchant
    DrCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBubble(categoryIcon(m.category), Dr.c.accent)
                Column(Modifier.weight(1f)) {
                    Text(m.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text, maxLines = 1)
                    Text(tr(m.category.label) + if (m.tagline.isNotBlank()) " · ${m.tagline}" else "", style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim, maxLines = 1)
                }
                if (m.suspended) Pill(tr("Suspended"), icon = Icons.Rounded.Block, bg = Dr.c.hot.copy(alpha = 0.14f), fg = Dr.c.hot)
                else if (m.verified) Pill(tr("Verified"), icon = Icons.Rounded.Verified, bg = Dr.c.accent.copy(alpha = 0.14f), fg = Dr.c.accent)
            }
            Text(
                tr("{b} branches · {o} offers ({l} live)", "b" to a.branches.size, "o" to a.offers, "l" to a.liveOffers),
                style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
            )
            Text(
                if (a.ownerEmails.isEmpty()) tr("No sign-in email added here") else tr("Signs in with {email}", "email" to a.ownerEmails.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
            )
            SelectionContainer { Text(tr("Id: {id}", "id" to m.id), style = MaterialTheme.typography.labelMedium, color = Dr.c.textFaint) }
        }
    }
}

@Composable
fun AdminNewMerchantScreen() {
    val vm = koinVm<AdminMerchantFormViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Add a merchant"), { nav.back() })
        AdminGate(s.signedIn, s.error) {
            val made = s.created
            if (made != null) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    DrCard(Modifier.fillMaxWidth(), border = Dr.c.accent.copy(alpha = 0.5f), padding = PaddingValues(Sp.l)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconBubble(Icons.Rounded.CheckCircle, Dr.c.accent, size = 56.dp)
                            Text(tr("{name} was added", "name" to made.merchant.name), style = MaterialTheme.typography.headlineSmall, color = Dr.c.text)
                            Text(tr("{b} · {a}", "b" to made.branches.first().name, "a" to made.branches.first().area), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                            SelectionContainer { Text(tr("Id: {id}", "id" to made.merchant.id), style = MaterialTheme.typography.labelLarge, color = Dr.c.text) }
                        }
                    }
                    SectionHeader(tr("What happens next"))
                    Text(
                        tr("The owner signs in with {email}.", "email" to made.ownerEmails.joinToString(", ")) + " " +
                            tr("They choose Continue with Google or Apple. If they were already signed in, they need to sign out and in again."),
                        style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim,
                    )
                    Text(tr("They can then create offers. You approve each one in the Admin review queue, and add ad balance with Ad revenue → Record a payment."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                    PrimaryButton(tr("Add another merchant"), vm::another, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
                    SecondaryButton(tr("Done"), { nav.back() }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(24.dp))
                }
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader(tr("The business"))
                DrTextField(s.name, vm::onName, tr("Business name"), enabled = !s.busy)
                CategoryChips(s.category, vm::onCategory)
                DrTextField(s.tagline, vm::onTagline, tr("Tagline (optional)"), placeholder = tr("One line about what they do"), enabled = !s.busy)
                DrTextField(s.contactPhone, vm::onContactPhone, tr("Public contact number (optional)"), keyboardType = KeyboardType.Phone, enabled = !s.busy)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Show the “Verified” badge"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                        Text(tr("Only if you have checked this business yourself."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
                    }
                    DrSwitch(s.verified, vm::onVerified)
                }

                SectionHeader(tr("Who signs in"), subtitle = tr("This is the Google or Apple email the owner signs in with. It is never shown to shoppers."))
                DrTextField(s.ownerEmail, vm::onOwnerEmail, tr("Owner's Google or Apple email"), keyboardType = KeyboardType.Email, placeholder = "name@gmail.com", enabled = !s.busy)

                SectionHeader(tr("First branch"), subtitle = tr("Offers say where they are valid, so every merchant needs one branch."))
                DrTextField(s.branchName, vm::onBranchName, tr("Branch name"), placeholder = tr("For example Gulberg III"), enabled = !s.busy)
                DrTextField(s.area, vm::onArea, tr("Area"), placeholder = tr("For example Gulberg"), enabled = !s.busy)
                DrTextField(s.address, vm::onAddress, tr("Address"), enabled = !s.busy)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DrTextField(s.lat, vm::onLat, tr("Latitude"), Modifier.weight(1f), keyboardType = KeyboardType.Decimal, enabled = !s.busy)
                    DrTextField(s.lon, vm::onLon, tr("Longitude"), Modifier.weight(1f), keyboardType = KeyboardType.Decimal, enabled = !s.busy)
                }
                SecondaryButton(tr("Start from the Lahore city centre"), vm::useCityCentre, Modifier.fillMaxWidth(), icon = Icons.Rounded.MyLocation, enabled = !s.busy)
                Text(tr("To get the exact spot, press and hold it in a maps app and copy the two numbers."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                DrTextField(s.hours, vm::onHours, tr("Opening hours"), enabled = !s.busy)

                FormProblems(s.errors, s.error)
                PrimaryButton(tr("Add merchant"), vm::create, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, loading = s.busy)
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Products
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun AdminProductsScreen() {
    val vm = koinVm<AdminProductsViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Products"), { nav.back() })
        AdminGate(s.signedIn, s.error) {
            when {
                s.loading && s.items.isEmpty() -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Skeleton(Modifier.fillMaxWidth().height(56.dp)); Skeleton(Modifier.fillMaxWidth().height(100.dp)); Skeleton(Modifier.fillMaxWidth().height(100.dp))
                }
                s.error != null && s.items.isEmpty() -> ErrorState(s.error!!, vm::reload)
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item("add") { PrimaryButton(tr("Add a product"), { nav.push(Route.AdminNewProduct) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) }
                    if (s.items.isEmpty()) item("empty") {
                        EmptyState(Icons.Rounded.Inventory2, tr("No products yet"), tr("Add a product with the prices sellers charge for it, so shoppers can compare."))
                    }
                    items(s.items, key = { it.product.id }) { a -> ProductCard(a) { nav.push(Route.AdminProductEdit(a.product.id)) } }
                    item("end") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ProductCard(a: AdminProduct, onClick: () -> Unit) {
    val p = a.product
    DrCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBubble(categoryIcon(p.category), Dr.c.accent)
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text, maxLines = 2)
                    Text(p.brand + " · " + tr(p.category.label), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim, maxLines = 1)
                }
            }
            Text(
                tr("{v} variants · {n} seller prices", "v" to p.variants.size, "n" to a.sellerPrices),
                style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
            )
            Text(p.variants.joinToString(" · ") { it.label }, style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint, maxLines = 2)
            SelectionContainer { Text(tr("Id: {id}", "id" to p.id), style = MaterialTheme.typography.labelMedium, color = Dr.c.textFaint) }
        }
    }
}

@Composable
fun AdminNewProductScreen() {
    val vm = koinVm<AdminProductFormViewModel>(null as String?)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Add a product"), { nav.back() })
        AdminGate(s.signedIn, s.error) {
            val made = s.created
            if (made != null) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    DrCard(Modifier.fillMaxWidth(), border = Dr.c.accent.copy(alpha = 0.5f), padding = PaddingValues(Sp.l)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconBubble(Icons.Rounded.CheckCircle, Dr.c.accent, size = 56.dp)
                            Text(tr("{name} was added", "name" to made.product.brand + " " + made.product.name), style = MaterialTheme.typography.headlineSmall, color = Dr.c.text)
                            Text(tr("{v} variants · {n} seller prices", "v" to made.product.variants.size, "n" to made.sellerPrices), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                            SelectionContainer { Text(tr("Id: {id}", "id" to made.product.id), style = MaterialTheme.typography.labelLarge, color = Dr.c.text) }
                        }
                    }
                    Text(tr("Shoppers see it in search and Compare after their app refreshes, usually within a minute. Prices go stale after a few days, so update them regularly."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                    PrimaryButton(tr("Add another product"), vm::another, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
                    SecondaryButton(tr("Done"), { nav.back() }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(24.dp))
                }
            } else ProductForm(s, vm)
        }
    }
}

@Composable
private fun ProductForm(s: ProductFormState, vm: AdminProductFormViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(tr("The product"))
        DrTextField(s.name, vm::onName, tr("Product name"), placeholder = tr("For example Galaxy S24"), enabled = !s.busy)
        DrTextField(s.brand, vm::onBrand, tr("Brand"), placeholder = tr("For example Samsung"), enabled = !s.busy)
        CategoryChips(s.category, vm::onCategory)

        SectionHeader(
            tr("Variants and prices"),
            subtitle = tr("A variant is one exact version, such as 256 GB in black. Add what each seller charges for it."),
        )
        s.variants.forEachIndexed { vi, v -> VariantCard(vi, v, s.variants.size, s.busy, vm) }
        if (s.variants.size < CatalogValidator.MAX_VARIANTS) SecondaryButton(tr("Add another variant"), vm::addVariant, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, enabled = !s.busy)

        if (s.editing) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(tr("I have just checked these prices"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                Text(tr("Shoppers then see every price as checked now. Prices you change are always marked as checked now."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            }
            DrSwitch(s.markChecked, vm::onMarkChecked)
        }
        FormProblems(s.errors, s.error)
        if (s.editing) PrimaryButton(tr("Save changes"), vm::save, Modifier.fillMaxWidth(), icon = Icons.Rounded.Save, loading = s.busy)
        else PrimaryButton(tr("Add product"), vm::create, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, loading = s.busy)
        if (s.editing) {
            SectionHeader(tr("Delete this product"), subtitle = tr("Removes it, its prices and its price history for everyone. Offers that mention it stay, without the link."))
            if (s.confirmDelete) ConfirmCard(
                tr("Delete {name}? This can't be undone.", "name" to s.brand + " " + s.name), tr("Yes, delete it"), vm::delete, vm::cancelDelete, s.busy,
            ) else SecondaryButton(tr("Delete product"), vm::askDelete, Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete, tint = Dr.c.hot, enabled = !s.busy)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun VariantCard(vi: Int, v: VariantDraft, count: Int, busy: Boolean, vm: AdminProductFormViewModel) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Variant {n}", "n" to vi + 1), style = MaterialTheme.typography.titleSmall, color = Dr.c.text, modifier = Modifier.weight(1f))
                if (count > 1) SecondaryButton(tr("Remove"), { vm.removeVariant(vi) }, icon = Icons.Rounded.Delete, enabled = !busy)
            }
            DrTextField(v.label, { t -> vm.updateVariant(vi) { copy(label = t.take(60)) } }, tr("Variant name"), placeholder = tr("For example 256 GB, Black"), enabled = !busy)
            DrTextField(
                v.specs, { t -> vm.updateVariant(vi) { copy(specs = t.take(300)) } }, tr("Specs (optional)"),
                placeholder = tr("RAM: 8 GB, Storage: 256 GB"), enabled = !busy,
            )
            v.prices.forEachIndexed { pi, p -> PriceBlock(vi, pi, p, v.prices.size, busy, vm) }
            if (v.prices.size < CatalogValidator.MAX_PRICES_PER_VARIANT) SecondaryButton(tr("Add a seller price"), { vm.addPrice(vi) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, enabled = !busy)
        }
    }
}

@Composable
private fun PriceBlock(vi: Int, pi: Int, p: PriceDraft, count: Int, busy: Boolean, vm: AdminProductFormViewModel) {
    fun upd(f: PriceDraft.() -> PriceDraft) = vm.updatePrice(vi, pi, f)
    DrCard(Modifier.fillMaxWidth(), color = Dr.c.surfaceHigh, padding = PaddingValues(Sp.m)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Seller price {n}", "n" to pi + 1), style = MaterialTheme.typography.labelLarge, color = Dr.c.textDim, modifier = Modifier.weight(1f))
                p.checkedAt?.let { at ->
                    val now by rememberNow(60_000)
                    val stale = now - at > 7.days
                    Pill(tr("Checked {t}", "t" to Fmt.timeAgo(now - at)), bg = (if (stale) Dr.c.warn else Dr.c.accent).copy(alpha = 0.14f), fg = if (stale) Dr.c.warn else Dr.c.accent)
                    Spacer(Modifier.width(8.dp))
                }
                if (count > 1) SecondaryButton(tr("Remove"), { vm.removePrice(vi, pi) }, icon = Icons.Rounded.Delete, enabled = !busy)
            }
            DrTextField(p.seller, { t -> upd { copy(seller = t.take(60)) } }, tr("Seller"), placeholder = tr("For example Daraz or Hafeez Centre shop"), enabled = !busy)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SellerKind.entries.forEach { k -> DrChip(tr(k.label), p.kind == k, { upd { copy(kind = k) } }) }
            }
            DrTextField(p.price, { t -> upd { copy(price = t.filter(Char::isDigit).take(8)) } }, tr("Price"), keyboardType = KeyboardType.Number, prefix = "Rs ", enabled = !busy)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DrTextField(p.delivery, { t -> upd { copy(delivery = t.filter(Char::isDigit).take(6)) } }, tr("Delivery (optional)"), Modifier.weight(1f), keyboardType = KeyboardType.Number, prefix = "Rs ", enabled = !busy)
                DrTextField(p.fees, { t -> upd { copy(fees = t.filter(Char::isDigit).take(6)) } }, tr("Other fees (optional)"), Modifier.weight(1f), keyboardType = KeyboardType.Number, prefix = "Rs ", enabled = !busy)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ItemCondition.entries.forEach { c -> DrChip(tr(c.label), p.condition == c, { upd { copy(condition = c) } }) }
            }
            DrTextField(p.warranty, { t -> upd { copy(warranty = t.take(80)) } }, tr("Warranty (optional)"), placeholder = tr("For example 1 year"), enabled = !busy)
            DrTextField(p.url, { t -> upd { copy(url = t.take(300)) } }, tr("Link to the product (optional)"), placeholder = "https://", keyboardType = KeyboardType.Uri, enabled = !busy)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("In stock"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text, modifier = Modifier.weight(1f))
                DrSwitch(p.inStock) { on -> upd { copy(inStock = on) } }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Changing a product
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun AdminEditProductScreen(productId: String) {
    val vm = koinVm<AdminProductFormViewModel>(productId)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    LaunchedEffect(s.deleted) { if (s.deleted) nav.back() }
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(s.name.ifBlank { tr("Edit product") }, { nav.back() })
        AdminGate(s.signedIn, s.error) {
            when {
                s.loading && s.name.isEmpty() -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Skeleton(Modifier.fillMaxWidth().height(56.dp)); Skeleton(Modifier.fillMaxWidth().height(160.dp)); Skeleton(Modifier.fillMaxWidth().height(160.dp))
                }
                s.loadError != null && s.name.isEmpty() -> ErrorState(s.loadError!!, vm::load)
                else -> ProductForm(s, vm)
            }
        }
    }
}

/** The "are you sure?" step in front of anything that can't be undone. */
@Composable
private fun ConfirmCard(text: String, confirm: String, onConfirm: () -> Unit, onCancel: () -> Unit, busy: Boolean) {
    DrCard(Modifier.fillMaxWidth(), border = Dr.c.hot.copy(alpha = 0.6f), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Banner(text, tone = Tone.Error)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(tr("Cancel"), onCancel, Modifier.weight(1f), enabled = !busy)
                SecondaryButton(confirm, onConfirm, Modifier.weight(1f), icon = Icons.Rounded.Delete, tint = Dr.c.hot, enabled = !busy)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Changing a merchant
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun AdminMerchantDetailScreen(merchantId: String) {
    val vm = koinVm<AdminMerchantViewModel>(merchantId)
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    LaunchedEffect(s.deleted) { if (s.deleted) nav.back() }
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(s.merchant?.merchant?.name ?: tr("Merchant"), { nav.back() })
        AdminGate(s.signedIn, s.error) {
            val a = s.merchant
            when {
                s.loading && a == null -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Skeleton(Modifier.fillMaxWidth().height(56.dp)); Skeleton(Modifier.fillMaxWidth().height(200.dp)); Skeleton(Modifier.fillMaxWidth().height(120.dp))
                }
                a == null -> ErrorState(s.loadError ?: tr("Something went wrong."), vm::load)
                else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (a.merchant.suspended) Banner(
                        tr("Suspended: none of this merchant's offers are public, and it can't publish new ones."), tone = Tone.Warn, icon = Icons.Rounded.Block,
                    )
                    Text(
                        tr("{b} branches · {o} offers ({l} live)", "b" to a.branches.size, "o" to a.offers, "l" to a.liveOffers),
                        style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim,
                    )
                    SelectionContainer { Text(tr("Id: {id}", "id" to a.merchant.id), style = MaterialTheme.typography.labelMedium, color = Dr.c.textFaint) }

                    SectionHeader(tr("The business"))
                    MerchantDetailsForm(s, vm)

                    SectionHeader(tr("Status"))
                    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                if (a.merchant.suspended) tr("This merchant is suspended. Reinstating puts back the offers that were live, except any the merchant had paused. Boosts that ended stay ended.")
                                else tr("Suspending takes all of this merchant's offers off the shop window and stops it publishing new ones. Boosts on those offers end and the unspent budget returns to its balance. Nothing is deleted."),
                                style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim,
                            )
                            if (a.merchant.suspended) PrimaryButton(tr("Reinstate merchant"), { vm.setSuspended(false) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow, loading = s.busy)
                            else SecondaryButton(tr("Suspend merchant"), { vm.setSuspended(true) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Block, tint = Dr.c.hot, enabled = !s.busy)
                        }
                    }

                    SectionHeader(tr("Offers"), subtitle = tr("Post an offer for this merchant. It goes live for everyone at once."))
                    if (a.branches.isEmpty()) Text(tr("Add a branch first: an offer has to say where it is valid."), style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim)
                    else PrimaryButton(tr("Post an offer"), { nav.push(Route.MerchantEditor(null, a.merchant.id)) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, enabled = !s.busy && !a.merchant.suspended)
                    s.offersError?.let { Banner(it, tone = Tone.Error) }
                    s.offers.forEach { o -> AdminOfferRow(o, busy = s.offerBusyId == o.id, onEdit = { nav.push(Route.MerchantEditor(o.id, a.merchant.id)) }, onPause = { p -> vm.setOfferPaused(o.id, p) }) }

                    SectionHeader(tr("Branches ({n})", "n" to a.branches.size), subtitle = tr("Offers say which branches they are valid at."))
                    a.branches.forEach { b -> BranchCard(b, s, vm) }
                    val draft = s.branch
                    if (draft != null) BranchForm(draft, s, vm)
                    else SecondaryButton(tr("Add a branch"), vm::addBranch, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, enabled = !s.busy)

                    SectionHeader(tr("Delete this merchant"), subtitle = tr("Removes it with its branches, offers and sign-in email. Only possible if no customer has claimed a code from it and it has no ad balance or boosts. Otherwise suspend it."))
                    if (s.pending == PendingAction.DeleteMerchant) ConfirmCard(
                        tr("Delete {name}? This can't be undone.", "name" to a.merchant.name), tr("Yes, delete it"), vm::confirm, vm::cancelPending, s.busy,
                    ) else SecondaryButton(tr("Delete merchant"), vm::askDeleteMerchant, Modifier.fillMaxWidth(), icon = Icons.Rounded.Delete, tint = Dr.c.hot, enabled = !s.busy)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun MerchantDetailsForm(s: MerchantDetailState, vm: AdminMerchantViewModel) {
    val a = s.merchant ?: return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DrTextField(s.name, vm::onName, tr("Business name"), enabled = !s.busy)
        CategoryChips(s.category, vm::onCategory)
        DrTextField(s.tagline, vm::onTagline, tr("Tagline (optional)"), enabled = !s.busy)
        DrTextField(s.contactPhone, vm::onContactPhone, tr("Public contact number (optional)"), keyboardType = KeyboardType.Phone, enabled = !s.busy)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(tr("Show the “Verified” badge"), style = MaterialTheme.typography.titleSmall, color = Dr.c.text)
                Text(tr("Only if you have checked this business yourself."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            }
            DrSwitch(s.verified, vm::onVerified)
        }
        Text(
            if (a.ownerEmails.isEmpty()) tr("No sign-in email added here") else tr("Signs in with {email}", "email" to a.ownerEmails.joinToString(", ")),
            style = MaterialTheme.typography.titleSmall, color = Dr.c.text,
        )
        DrTextField(
            s.ownerEmail, vm::onOwnerEmail, tr("New sign-in email (leave empty to keep)"), keyboardType = KeyboardType.Email, placeholder = "name@gmail.com", enabled = !s.busy,
        )
        Text(tr("A new email replaces the old one straight away: the old email becomes an ordinary shopper account."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
        FormProblems(s.errors, s.error)
        PrimaryButton(tr("Save changes"), vm::save, Modifier.fillMaxWidth(), icon = Icons.Rounded.Save, loading = s.busy)
    }
}

/** 31.52041234 -> 31.5204, without String.format (not available in shared code). */
private fun round4(d: Double): String = (kotlin.math.round(d * 10_000) / 10_000.0).toString()

@Composable
private fun BranchCard(b: Branch, s: MerchantDetailState, vm: AdminMerchantViewModel) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(b.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
            Text(b.area + " · " + b.address, style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim)
            Text(b.hours + " · " + "${round4(b.geo.lat)}, ${round4(b.geo.lon)}", style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
            val removing = (s.pending as? PendingAction.RemoveBranch)?.takeIf { it.id == b.id }
            if (removing != null) ConfirmCard(tr("Remove the branch {name}?", "name" to b.name), tr("Yes, remove it"), vm::confirm, vm::cancelPending, s.busy)
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(tr("Edit"), { vm.editBranch(b.id) }, Modifier.weight(1f), icon = Icons.Rounded.Edit, enabled = !s.busy)
                SecondaryButton(tr("Remove"), { vm.askRemoveBranch(b.id) }, Modifier.weight(1f), icon = Icons.Rounded.Delete, tint = Dr.c.hot, enabled = !s.busy)
            }
        }
    }
}

@Composable
private fun BranchForm(d: BranchDraft, s: MerchantDetailState, vm: AdminMerchantViewModel) {
    DrCard(Modifier.fillMaxWidth(), border = Dr.c.accent.copy(alpha = 0.5f), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (d.id == null) tr("Add a branch") else tr("Edit branch"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
            DrTextField(d.name, vm::onBranchName, tr("Branch name"), placeholder = tr("For example Gulberg III"), enabled = !s.busy)
            DrTextField(d.area, vm::onBranchArea, tr("Area"), placeholder = tr("For example Gulberg"), enabled = !s.busy)
            DrTextField(d.address, vm::onBranchAddress, tr("Address"), enabled = !s.busy)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DrTextField(d.lat, vm::onBranchLat, tr("Latitude"), Modifier.weight(1f), keyboardType = KeyboardType.Decimal, enabled = !s.busy)
                DrTextField(d.lon, vm::onBranchLon, tr("Longitude"), Modifier.weight(1f), keyboardType = KeyboardType.Decimal, enabled = !s.busy)
            }
            SecondaryButton(tr("Start from the Lahore city centre"), vm::useCityCentre, Modifier.fillMaxWidth(), icon = Icons.Rounded.MyLocation, enabled = !s.busy)
            DrTextField(d.hours, vm::onBranchHours, tr("Opening hours"), enabled = !s.busy)
            FormProblems(s.branchErrors, s.error)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(tr("Cancel"), vm::cancelBranch, Modifier.weight(1f), enabled = !s.busy)
                PrimaryButton(if (d.id == null) tr("Add branch") else tr("Save branch"), vm::saveBranch, Modifier.weight(1f), loading = s.busy)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------------------------
// Activity log
// ------------------------------------------------------------------------------------------------------------------

@Composable
fun AdminAuditScreen() {
    val vm = koinVm<AdminAuditViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Activity log"), { nav.back() })
        AdminGate(s.signedIn, s.error) {
            when {
                s.loading && s.entries.isEmpty() -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Skeleton(Modifier.fillMaxWidth().height(72.dp)); Skeleton(Modifier.fillMaxWidth().height(72.dp)); Skeleton(Modifier.fillMaxWidth().height(72.dp))
                }
                s.error != null && s.entries.isEmpty() -> ErrorState(s.error!!, vm::reload)
                s.entries.isEmpty() -> EmptyState(Icons.Rounded.History, tr("Nothing yet"), tr("Every change the team makes to merchants, products, offers and payments will be listed here, with who made it and when."))
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Sp.l), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(s.entries, key = { it.id }) { AuditRow(it) }
                    item("more") {
                        if (s.hasMore) {
                            if (s.error != null) Text(s.error!!, style = MaterialTheme.typography.bodySmall, color = Dr.c.hot)
                            SecondaryButton(if (s.loadingMore) tr("Loading…") else tr("Show older"), { vm.loadMore() }, Modifier.fillMaxWidth(), enabled = !s.loadingMore)
                        } else Text(tr("That is everything on record."), style = MaterialTheme.typography.bodySmall, color = Dr.c.textFaint)
                    }
                    item("end") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun AuditRow(e: AuditEntry) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(e.summary, style = MaterialTheme.typography.bodyMedium, color = Dr.c.text)
            val who = when (e.actor) { AuditEntry.SYSTEM -> tr("DealRadar (automatic)"); AuditEntry.FORMER_MEMBER -> tr("Former team member"); else -> e.actor }
            SelectionContainer { Text(who + " · " + shortDateTime(e.at), style = MaterialTheme.typography.labelMedium, color = Dr.c.textFaint) }
        }
    }
}


@Composable
private fun AdminOfferRow(o: Offer, busy: Boolean, onEdit: () -> Unit, onPause: (Boolean) -> Unit) {
    val c = stateColor(o.state)
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                ArtBox(o.art, Modifier.size(48.dp), RoundedCornerShape(14.dp), glyphSize = 34.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(o.title, style = MaterialTheme.typography.titleSmall, color = Dr.c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Pill(stateLabel(o.state), fg = c, bg = c.copy(alpha = 0.14f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(tr("Edit"), onEdit, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.Edit)
                when (o.state) {
                    OfferState.Active, OfferState.Approved -> SecondaryButton(tr("Pause"), { onPause(true) }, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.Pause, enabled = !busy)
                    OfferState.Paused -> PrimaryButton(tr("Resume"), { onPause(false) }, Modifier.weight(1f).height(44.dp), icon = Icons.Rounded.PlayArrow, loading = busy)
                    else -> {}
                }
            }
        }
    }
}


/** No-server mode, Firestore that already has data: adds only the sample documents it is missing, so new restaurants and offers reach a database loaded earlier. */
@Composable
private fun AddNewSampleCard(state: com.dealradar.presentation.SampleDataState, onAdd: () -> Unit, onRefresh: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Add what's new in the sample data"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
            Text(
                tr("Adds any sample merchants, products and offers your database does not have yet. It never changes or deletes anything that is already there. Sample offers are made-up examples, apart from the restaurant card offers, which are second-hand copies of a bank's published offers and may be out of date."),
                style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim,
            )
            state.error?.let { Banner(it, tone = Tone.Error) }
            state.addedNew?.let { n ->
                Banner(if (n == 0) tr("Nothing new: your database already has all of it.") else tr("Added {n} documents.", "n" to n), tone = Tone.Info)
            }
            SecondaryButton(if (state.busy) tr("Adding…") else tr("Add what's new"), onAdd, Modifier.fillMaxWidth(), enabled = !state.busy)
            state.refreshed?.let { n ->
                Banner(if (n == 0) tr("Nothing to refresh: your database already matches the sample.") else tr("Refreshed {n} documents.", "n" to n), tone = Tone.Info)
            }
            if (confirming) {
                Banner(
                    tr("This rewrites every sample merchant, product, price and offer in your database with the latest sample, and brings back any you deleted. Edits you made to those sample documents are lost. Anything you created yourself is not touched. It uses up to about 650 of the free plan's 20,000 daily writes."),
                    tone = Tone.Error,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton(tr("Cancel"), { confirming = false }, Modifier.weight(1f), enabled = !state.busy)
                    SecondaryButton(tr("Refresh"), { confirming = false; onRefresh() }, Modifier.weight(1f), tint = Dr.c.hot, enabled = !state.busy)
                }
            } else {
                SecondaryButton(if (state.busy) tr("Refreshing…") else tr("Refresh all sample data"), { confirming = true }, Modifier.fillMaxWidth(), enabled = !state.busy)
            }
        }
    }
}

/** No-server mode, empty Firestore: one tap puts the built-in sample merchants, products and offers into it so the app has something to show. */
@Composable
private fun SampleDataCard(state: com.dealradar.presentation.SampleDataState, onLoad: () -> Unit) {
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Your Firebase database is empty"), style = MaterialTheme.typography.titleMedium, color = Dr.c.text)
            Text(
                tr("You can put the built-in sample merchants, products and offers into it to try the app. Every phone then shows them. This only works while the database is empty."),
                style = MaterialTheme.typography.bodyMedium, color = Dr.c.textDim,
            )
            state.error?.let { Banner(it, tone = Tone.Error) }
            PrimaryButton(tr("Put the sample data into Firebase"), onLoad, Modifier.fillMaxWidth(), loading = state.busy)
        }
    }
}
