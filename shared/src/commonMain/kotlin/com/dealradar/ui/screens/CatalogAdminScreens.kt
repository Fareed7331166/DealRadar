package com.dealradar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dealradar.domain.logic.CatalogValidator
import com.dealradar.domain.model.AdminMerchant
import com.dealradar.domain.model.AdminProduct
import com.dealradar.domain.model.Category
import com.dealradar.domain.model.ItemCondition
import com.dealradar.domain.model.SellerKind
import com.dealradar.presentation.AdminMerchantFormViewModel
import com.dealradar.presentation.AdminMerchantsViewModel
import com.dealradar.presentation.AdminProductFormViewModel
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
import com.dealradar.ui.common.SectionHeader
import com.dealradar.ui.common.Skeleton
import com.dealradar.ui.common.Tone
import com.dealradar.ui.common.koinGet
import com.dealradar.ui.common.koinVm
import com.dealradar.ui.i18n.tr
import com.dealradar.ui.theme.Dr
import com.dealradar.ui.theme.Sp
import com.dealradar.ui.theme.categoryIcon

// DealRadar team only: add merchants and products to the catalogue.

/** Shows [content] to a signed-in admin, and a sign-in prompt to anyone else. The server enforces the role regardless. */
@Composable
private fun AdminGate(signedIn: Boolean, demo: Boolean, error: String?, onDemo: () -> Unit, content: @Composable () -> Unit) {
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
        if (demo) PrimaryButton(tr("Use the demo admin"), onDemo, Modifier.fillMaxWidth())
        else PrimaryButton(tr("Sign in with phone"), { nav.push(Route.SignIn(reason)) }, Modifier.fillMaxWidth())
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
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        DrTopBar(tr("Merchants"), { nav.back() })
        AdminGate(s.signedIn, s.demo, s.error, vm::signInDemo) {
            when {
                s.loading && s.items.isEmpty() -> Column(Modifier.padding(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Skeleton(Modifier.fillMaxWidth().height(56.dp)); Skeleton(Modifier.fillMaxWidth().height(120.dp)); Skeleton(Modifier.fillMaxWidth().height(120.dp))
                }
                s.error != null && s.items.isEmpty() -> ErrorState(s.error!!, vm::reload)
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Sp.l), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item("add") { PrimaryButton(tr("Add a merchant"), { nav.push(Route.AdminNewMerchant) }, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add) }
                    if (s.items.isEmpty()) item("empty") {
                        EmptyState(Icons.Rounded.Storefront, tr("No merchants yet"), tr("Add the first one. Its owner can then sign in and create offers."))
                    }
                    items(s.items, key = { it.merchant.id }) { MerchantCard(it) }
                    item("end") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun MerchantCard(a: AdminMerchant) {
    val m = a.merchant
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBubble(categoryIcon(m.category), Dr.c.accent)
                Column(Modifier.weight(1f)) {
                    Text(m.name, style = MaterialTheme.typography.titleMedium, color = Dr.c.text, maxLines = 1)
                    Text(tr(m.category.label) + if (m.tagline.isNotBlank()) " · ${m.tagline}" else "", style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim, maxLines = 1)
                }
                if (m.verified) Pill(tr("Verified"), icon = Icons.Rounded.Verified, bg = Dr.c.accent.copy(alpha = 0.14f), fg = Dr.c.accent)
            }
            Text(
                tr("{b} branches · {o} offers ({l} live)", "b" to a.branches.size, "o" to a.offers, "l" to a.liveOffers),
                style = MaterialTheme.typography.bodySmall, color = Dr.c.textDim,
            )
            Text(
                if (a.ownerPhones.isEmpty()) tr("No sign-in number added here") else tr("Signs in with {phone}", "phone" to a.ownerPhones.joinToString(", ")),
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
        AdminGate(s.signedIn, s.demo, s.error, vm::signInDemo) {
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
                        tr("The owner signs in with {phone}.", "phone" to made.ownerPhones.joinToString(", ")) + " " +
                            if (s.demo) tr("In this demo the code is always 123456.") else tr("Firebase texts them a one-time code. If they were already signed in on their phone, they need to sign out and in again.") ,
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

                SectionHeader(tr("Who signs in"), subtitle = tr("This number receives the sign-in code. It is never shown to shoppers."))
                DrTextField(s.ownerPhone, vm::onOwnerPhone, tr("Owner's mobile number"), keyboardType = KeyboardType.Phone, placeholder = "0300 1234567", enabled = !s.busy)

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
        AdminGate(s.signedIn, s.demo, s.error, vm::signInDemo) {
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
                    items(s.items, key = { it.product.id }) { ProductCard(it) }
                    item("end") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ProductCard(a: AdminProduct) {
    val p = a.product
    DrCard(Modifier.fillMaxWidth(), padding = PaddingValues(Sp.l)) {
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
    val vm = koinVm<AdminProductFormViewModel>()
    val nav = koinGet<Navigator>()
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().imePadding()) {
        DrTopBar(tr("Add a product"), { nav.back() })
        AdminGate(s.signedIn, s.demo, s.error, vm::signInDemo) {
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

        FormProblems(s.errors, s.error)
        PrimaryButton(tr("Add product"), vm::create, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add, loading = s.busy)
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
