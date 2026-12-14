# Design system

Source: `shared/src/commonMain/kotlin/com/dealradar/ui/` (`theme/`, `common/`). Everything is plain Compose Multiplatform on Material 3 with
the Material Icons Extended (rounded) set; no image assets, fonts or network needed.

> The UI has been type-checked but never rendered (see README). Treat the visual descriptions below as design intent.

## Look and feel

Dark-first: an ink background with a neon **radar-green** accent, soft rounded cards with a hairline border, big bold numbers, springy press
feedback, procedural gradient artwork in place of photos, and a floating pill navigation bar. A clean, high-contrast light theme and a
"System" mode are available (Me → Theme).

## Colour tokens (`theme/Theme.kt`)

Use `Dr.c.<token>` (never hard-coded colours) so both themes and future palettes work.

| Token | Dark | Light | Min contrast dark / light (on bg, surface, surfaceHigh) |
|---|---|---|---|
| `bg` | `#0A0E14` | `#F3F5F8` | - |
| `surface` | `#121821` | `#FFFFFF` | - |
| `surfaceHigh` | `#1A222D` | `#EBEFF4` | - |
| `border` | `#273244` | `#DCE2EA` | - (decorative hairline) |
| `text` | `#F2F5F9` | `#0F1720` | 14.7 / 15.6 |
| `textDim` | `#A2ADBC` | `#515C6B` | 7.0 / 5.9 |
| `textFaint` | `#808C9C` | `#5F6B7A` | 4.7 / 4.7 |
| `accent` | `#35F0A1` | `#087A52` | 10.8 / 4.6 |
| `accentDeep` | `#12C9B0` | `#066B50` | - (gradient end) |
| `onAccent` | `#03150D` | `#FFFFFF` | 9.0 / 5.4 (on accent / accentDeep) |
| `violet` | `#8B7BFF` | `#634EE4` | 4.9 / 4.9 |
| `hot` | `#FF5D73` | `#C42A42` | 5.4 / 4.8 |
| `warn` | `#FFC24B` | `#8F5A00` | 10.0 / 5.0 |
| `info` | `#4CC2FF` | `#0A6FA8` | 8.0 / 4.7 |

Contrast was **computed** (WCAG relative luminance), not eyeballed: every text colour is ≥ 4.5:1 (AA) on all three backgrounds in both themes,
and `onAccent` is ≥ 4.5:1 on `accent` and `accentDeep`. The first draft failed this in the light theme (green text was ~2.3:1); the light
accent was darkened and its on-colour flipped to white. **If you change a colour, recompute.** Not evaluated: contrast of borders and
other non-text UI parts (3:1), and text drawn over the procedural artwork. The hero card adds a dark bottom scrim under its text, but several
palette ends are light (e.g. `#A8E063`, `#FFB347`), so white text on some tiles may be below 4.5:1; check on a device.

Derived: `accentGradient` (accent → accentDeep), `heroGradient` (violet → accent), `ok` (= accent).

## Spacing, type, shape

- **Spacing** `Sp`: `xs 4`, `s 8`, `m 12`, `l 16`, `xl 20`, `xxl 28` dp.
- **Type scale:** display 44/48, headline L 32/38, M 26/32, S 22/28, title L 20/26, M 16/22, S 14/20, body L 16/24, M 14/20, S 12/16, label L 14/18,
  M 12/16, S 11/14 (size/line-height in sp). System font; headings are ExtraBold/Bold with slightly negative tracking.
- **Shapes:** 8 / 12 / 16 / 24 / 32 dp; cards use 24 dp, pills are fully rounded.
- Bottom content padding on tab screens is `NavInset` (108 dp) so nothing hides behind the floating nav. Screens use
  `statusBarsPadding()` / `navigationBarsPadding()` / `imePadding()` for edge-to-edge.

## Motion

| Where | What |
|---|---|
| `Modifier.bounceClick` | press shrinks to 96.5 % with a bouncy spring (damping 0.55, stiffness 520); used by cards, chips, buttons, tabs |
| Loading | `Skeleton`/`shimmer()` placeholders (1.3 s sweep) instead of spinners |
| Routes | push: slides in by a third of the width over 280 ms with a fade; back: slides out over 240 ms |
| Tabs | 180 ms cross-fade; the pill nav animates its width to reveal the selected label |
| Toasts | slide down from the top; 3.2 s, or 5 s when they carry an action (Undo / View) |
| Counters, rings, gauges | `AnimatedAmount` 900 ms, `CountdownRing` 700 ms, `ScoreGauge` 1 s; `rememberPulse` drives looping pulses (e.g. the radar) |

Countdowns show real remaining time (they tick from the trusted clock); there are no invented urgency timers.

## Components (`ui/common/`)

- **Surfaces & chips:** `DrCard`, `Pill`, `DrChip` (optionally with icon/badge), `IconBubble`, `Segmented`, `Divider`, `SectionHeader`
- **Buttons:** `PrimaryButton`, `SecondaryButton`, `GhostButton`, `CircleIconButton` (with a required content description and optional badge)
- **Bars & states:** `DrTopBar`, `Banner` (`Tone`: Info / Warn / Error / Success), `OfflineBanner`, `EmptyState`, `ErrorState`, `Skeleton`
- **Inputs & rows:** `DrTextField`, `DrSwitch`, `SettingRow`, `BulletList`, `StepDots`
- **Data display:** `AnimatedAmount`, `CountdownRing`, `ScoreGauge`, `PriceChart`, `Sparkline`, `BarChart`, `QrView`
- **Deal pieces (`DealViews.kt`):** `DiscountBadge`, `TimeChip`, `ScorePill`, `SaveButton`, `PriceBlock`, `TrustRow`, and the cards
  `HeroDealCard`, `CompactDealCard`, `DealRow` (+ `DealRowSkeleton`)
- **Artwork (`theme/Art.kt`):** `ArtBox` paints one of 12 gradient palettes with a large glyph (pizza, coffee, shirt, dumbbell, gamepad, phone, laptop,
  headphones, leaf, cake, bread, icecream, wrap, sofa, sparkle, bag, bolt, flame; `plate` and `bottle` share the restaurant icon). Merchants choose both in the offer editor. When real photography
  exists, swap `ArtBox` for an image loader.
- **Food pictures (`art/FoodArt.kt` in `:core`, drawn by `FoodPicture` in `theme/Art.kt`):** ten hand-drawn vector illustrations (pizza, burger, fries, coffee, dish, karahi, naan, ice cream, cake, wrap), each a list of shapes (an SVG path, a fill, an optional outline) on a 100 × 100 box. They are *illustrations, not photographs*: nothing is downloaded and there is no licence to track. `ArtBox(glyph, …, picture = PicturePlace…)` draws the picture in place of the faint icon when the glyph is one of the ten. `PicturePlace` says where: `Fill` (the whole tile), `Right` (the right half of a banner, so the title stays readable on the left), `Top(fraction)` (the upper part of a tall card, above the text) or `None` (the faint icon is kept, used on the one-time-code pass because white text is drawn straight on the art). The hero card is 250 dp tall (it was 214 dp) so the picture has room above its text. The pictures use their own colours (crust, lettuce, tomato, and so on), not theme tokens, on top of the palette gradient, so they look the same in both themes. **I looked at the ten drawings rendered as SVG in a browser; I have not seen them drawn by Compose on a screen.**
- **`CardDealCard` (`common/CardViews.kt`):** the small card for the Home *Card discounts* and Explore *Trending card deals* rows: a 104 dp banner with the picture on the right and the discount badge, then the title (two lines), the merchant, the credit-card icon with the best bank and percentage (accent colour when it is a card the person holds, with a *Your card* mark), the price they would pay, and the time chip. 196 dp wide.

## Layout conventions

- Mobile-first single column, designed around ~360–430 dp wide phones. The desktop host opens a 412×860 dp window.
- Trust information sits next to every price: source, freshness, verification, and sponsored labels. Don't add a deal view without them.
- **Ads are visually distinct and always labelled.** `AdCard` (`ui/common/AdViews.kt`) has a violet border, an **Ad** pill and "Sponsored by {merchant}", a ⋮ menu
  (*Why this ad?*, *Hide this ad*) and no save button. Ad strips on the other screens use the same card (`BannerAd` draws an `AdCard`), so the desktop app and the demo look like a mobile build with a Google banner; there is no separate small version. Never reuse `DealRow` for a paid placement, and never add a way to hide the label.
- Empty, loading, error and offline states are designed for each screen; don't ship a screen with only the happy path.

## Localisation and direction

- `tr("English text", "name" to value)` returns the translation or falls back to English; `{name}` placeholders are filled by position-free name.
  `tr` is `@Composable`: call it in composition and pass the result into Canvas / effects.
- `LanguageProvider(lang)` also flips `LayoutDirection` for Urdu (right-to-left). Use `start`/`end`, not `left`/`right`; mirror directional icons
  if you add any. The Urdu table is a first pass without native-speaker review (see `i18n/Urdu.kt`).
- Dynamic strings coming from the data layer (view-model toasts, validation messages) pass through `tr` too, so adding their English text to
  `Urdu.kt` translates them.

## The web pages (`server/src/main/resources/web/site.css`)

The privacy policy and the delete page reuse the app's tokens (the dark and light colours above, picked by the browser's `prefers-color-scheme`), a system font stack, a 46 rem column, 48 px
inputs and buttons, 44 px nav targets and a visible 3 px focus ring. Measured contrast (WCAG 2.x ratios): body text 17.7 : 1 dark and 16.5 : 1 light; secondary text at least 6.2 : 1; links
13.0 : 1 dark and 4.9 : 1 light (the lowest text pair); button labels 12.7 : 1 and 5.4 : 1 (primary), 6.5 : 1 and 5.6 : 1 (the red Delete); error text at least 5.1 : 1. Input and ghost-button borders use the
secondary text colour (at least 6.2 : 1 against the page), not the faint card border, so form fields have a clear edge. The "not set" marker is white or dark text on the danger colour. Not checked:
a screen reader pass, 200 % text zoom, and the right-to-left layout (the pages are English only).

## The sign-in buttons

The sign-in screen has no phone box: it is a headline, one line of explanation and one full-width `PrimaryButton` per provider the platform supports (*Continue with Google* on Android, *Continue with Apple* on iOS, both on desktop and in the demo), each with a plain Material icon and disabled while a sign-in is in progress. The demo adds an info banner saying the buttons open a sample account. If a build has no provider the screen shows a warning banner instead of a dead button. They are **not** Google's or Apple's official branded buttons, which the store guidelines ask for: replace them before you submit. The web delete page has a matching *Continue with Google* button in its own card, in the same outlined style as the page's other secondary buttons.

## Accessibility: what is and isn't done

Done: computed AA text contrast in both themes; icon-only controls take content descriptions; 44 dp circular buttons and 48 dp tab targets;
information is never colour-only (labels accompany colour); RTL layout.

Not done / not checked: a TalkBack / VoiceOver pass, large-font (font scale 200 %) layouts, reduced-motion preferences, keyboard/focus order on
desktop, and a visual check of the right-to-left layout. Do these on the first real run.
