# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What This App Does

CbrfApp displays daily foreign exchange rates from the Central Bank of Russia (CBRF). It fetches public XML feeds (no API key), caches rates in Room, and shows them in a Compose UI and two Glance home screen widgets: `RateWidget` (up to 4 currencies, laid out to fit its size; default 3×2) and `SimpleRateWidget` (plain text on the wallpaper; default 5×2).

## Build Commands

```bash
./gradlew assembleDebug          # Debug build
./gradlew assembleRelease        # Release build (requires signing config)
./gradlew installDebug           # Build and install to connected device
./gradlew test                   # Unit tests
./gradlew connectedAndroidTest   # Instrumented tests (device/emulator)
./gradlew lint                   # Lint checks
```

No code formatter plugin is configured — match the existing code style by hand.

All dependencies are declared in `gradle/libs.versions.toml` and accessed via `libs.*` aliases.

Min SDK: 31, Target SDK: 35, JDK: 17. AGP 9.5 / Gradle 9.6 / Kotlin 2.4 (requires Android Studio Rabbit 2 / 2026.2.2+).

### AGP 9 Build Constraints

- **Built-in Kotlin**: AGP 9 compiles Kotlin itself — the `org.jetbrains.kotlin.android` plugin is intentionally absent (applying it fails with "Cannot add extension with name 'kotlin'"). There is no `kotlinOptions` block; `jvmTarget` comes from `compileOptions.targetCompatibility`.
- **KSP** must stay on the Kotlin-decoupled `2.3+` line; `2.2.x-y.z` versions are incompatible with built-in Kotlin.
- **`compileOnly(libs.errorprone.annotations)`** in `app/build.gradle.kts` is required: Hilt 2.60's generated code references `@CanIgnoreReturnValue` without pulling the annotations artifact onto the compile classpath. Do not remove it as "unused".

## Architecture

Three-layer clean architecture:

```
presentation/  → Compose screens, ViewModels, Glance widgets
domain/        → Use cases, repository interface, domain models
data/          → Room DB, Retrofit + XML parsers, DataStore, repository impl
```

**Data flow**: `CbrfApi` (Retrofit, raw XML) → `CbrfXmlParser` / `CurrencyValParser` (Windows-1251 pull parsers) → `RateRepositoryImpl` (caching + date logic) → use cases → ViewModels (StateFlow) → Compose UI + Glance widgets.

**DI**: Hilt throughout. Widgets use `WidgetEntryPoint` (Hilt entry point, not `@AndroidEntryPoint`).

**Background updates**: Single `RateUpdateWorker` (WorkManager + Hilt) with configurable interval (1h/3h/6h/12h/24h). Rescheduled on settings changes. Network connectivity required.

## Key Patterns to Know

### Date Fallback
When today's rates aren't published (weekends/holidays), CBR responds to `date_req=today` with the latest published rates and their date; `RateRepositoryImpl` reads it from the `ValCurs Date` attribute and backfills the cache up to yesterday, leaving today's slot empty. `RefreshTodayRatesUseCase` then resolves the effective date via `getLatestAvailableDate` — no day-by-day walk-back. Tomorrow's rates are cached opportunistically. Data older than 60 days is auto-evicted. When a refresh fails (offline), `MainViewModel` falls back to the latest cached publication instead of showing an empty list.

### Date Selection (Main Screen)
The date changes via the DatePicker dialog, Today/Tomorrow chips, or horizontal swipe on the list (±1 day forward capped at tomorrow when its rates are published, otherwise today — same `hasTomorrow` condition as the Tomorrow chip). The top bar always shows the user-*selected* date (`displayDate`); the rates list shows the effective date's publication (latest published ≤ selected). This silent substitution on weekends/holidays is **intentional** — CBR rates stay in force on non-publication days. It applies to *past* dates only: the DatePicker bounds selection by the same `hasTomorrow` condition (tomorrow selectable only when published), and as a backstop `setDisplayDate` snaps a future date back to the effective date if its rates turn out to be missing — never mislabeling today's rates as tomorrow's. Widgets, by contrast, display the effective date itself.

Material3 `DatePicker` operates in UTC epoch millis: every conversion in `MainScreen` (initial selection, selectable-dates bound, result parsing) must use `ZoneOffset.UTC`, never the system zone — a system-zone conversion shifts the highlighted day and makes tomorrow unselectable in UTC+ timezones.

### Widget State (Glance)
Widgets use `PreferencesGlanceStateDefinition`. `WidgetUpdateHelper` calls `loadData()` → `updateAppWidgetState()` → `widget.update()`. Inside `provideGlance()`, call `loadDataAndPersistState()` once, then read `currentState<Preferences>()` reactively — never capture static data in `provideContent{}`. `DateChangedReceiver` triggers a refresh at midnight.

### Widget Layout
A single `RateWidget` / `RateWidgetReceiver` (the former Small/Medium/Large widgets were merged; their receivers are gone). It uses `SizeMode.Exact` so `LocalSize.current` returns the actual size on resize; `minResizeWidth=54dp`, `minResizeHeight=54dp`.

Layout is chosen by the pure function `chooseLayout()` in `WidgetLayout.kt`: currencies always go in **a single column**, one per row (no multi-column grids — a deliberate product decision), each either `ROW` (`USD  81.50 → 81.85`) or `STACKED` (code above value). It shows as many of the configured currencies as fit vertically, in the user's order, and silently hides the rest — but with several currencies the value font never drops below 15sp (fewer, larger rows win over more tiny ones; 13sp is only for a lone currency in a tiny widget); ties are broken by room for tomorrow's rate, then font size. Loose `ROW` lists cap their row height and stay centered rather than spreading to the edges. Glance can't measure text, so fit is estimated from per-sp text metrics (scaled by the system font scale) — tune the constants there, not in the composables. Room for tomorrow is scored whether or not tomorrow's rates exist, so the layout stays put when they're published.

`SimpleRateWidget` / `SimpleRateWidgetReceiver` is a second, background-less widget styled after the launcher's At a Glance line: one `🇺🇸 USD 81.50 → 81.85` line per currency (today → tomorrow once published; en space after the code, arrow at 75% size), no trend colors, no header or buttons, top-left aligned at a fixed pitch; `simpleRowCount()` hides lines that don't fit entirely. If any `today → tomorrow` line is wider than the widget, every line shows only the most recent rate — measured exactly with a `Paint` in the row's typeface (`rowFont`), since the launcher renders with the same system fonts. Glance `Text` has no shadow, so each line is an XML row (`simple_widget_row.xml`) embedded via `AndroidRemoteViews`; the double shadow is two stacked TextViews. `android:shadowRadius`/`shadowDy` take raw px, hence the per-density `simple_widget_shadow.xml` values. Size, weight, shadows and left inset were matched against Pixel Launcher's At a Glance on a Pixel 9 Pro: 17sp, Google Sans Flex 600 (`variable-title-medium-emphasized`, picked at runtime only if the system has it — `simple_widget_row_flex.xml`), otherwise `google-sans` 600 (sans-serif off Pixel). The root is an outer `Box` with `appWidgetBackground().cornerRadius(0.dp)`: the launcher clips widgets to rounded corners unless the `android:id/background` view clips to its own outline, and this only works on the outermost view — on the `clickable` Column (which Glance wraps) the top-left glyphs still got clipped. Default 5×2: on a 4-column grid the launcher ignores `targetCellWidth` and falls back to `minWidth` (deliberately wider than the grid, so it's capped to full width).

Both widgets share `loadWidgetData()` (`WidgetDataLoader.kt`) and the Glance state format; `WidgetUpdateHelper` updates every type listed in `widgets` — a new widget type must be added there, or its settings get pruned as orphaned.

### Settings & Localization
- **Theme** (system/light/dark): DataStore, read as Flow
- **Language** (system/EN/RU): SharedPreferences (read synchronously in `attachBaseContext` via `LocaleHelper`), also mirrored to DataStore. Language changes require Activity recreation.
- **Widget preferences**: DataStore, per-widget currency selection (up to `MAX_WIDGET_CURRENCIES` = 4) via `WidgetConfigActivity`. Removed in each widget's `onDelete`; `WidgetUpdateHelper` also prunes keys of widget ids no longer bound.

### XML Parsing
CBRF returns Windows-1251 encoded XML. Two custom pull parsers handle this: `CbrfXmlParser` (daily rates) and `CurrencyValParser` (currency metadata). Retrofit uses `ScalarsConverterFactory` to get raw `ResponseBody`.

### Trend Colors
`GetRatesForDisplayUseCase` computes up/down trends by comparing to the previous available date's rates. Green = up, Red = down (invertible in settings for color-blind users). Tomorrow's rate color is relative to today. The color mapping lives in one shared helper — `trendColor()` in `presentation/theme/TrendColor.kt`, used by the Compose UI and all widgets; don't reintroduce inline hex colors.

### Rate per CBR Nominal
CBR quotes some currencies per a nominal (`Nominal`: 100 JPY, 10000 IDR…), stored as `RateEntry.nominal`. `GetRatesForDisplayUseCase` always returns values per one unit plus `nominal`; the opt-in setting `ratePerNominal` (off by default) is applied in presentation via `List<CurrencyRateUiModel>.quoted()` — in `MainViewModel` and `loadWidgetData()` — which rescales today/tomorrow/previous together (trends unchanged) and sets `perNominal`. Show the currency as `codeLabel` (`10000 IDR`, and `1 USD` too — in this mode every row carries the multiplier, for consistency), never bare `charCode`; `chooseLayout()` takes its length as `codeChars`.

### Tomorrow's Rates
CBR publishes next-day rates in advance; every refresh opportunistically caches them. `tomorrowValue` is populated when the displayed date is the *effective* current date — today, or the latest published date before it when today's rates aren't out yet (weekends/holidays). Comparing against `LocalDate.now()` alone is a known trap: on such days the rates shown (and the widget date) belong to the effective date, while the main screen header keeps the selected date.

## API Endpoints

| Endpoint | Description |
|---|---|
| `GET https://www.cbr.ru/scripts/XML_daily.asp?date_req=DD/MM/YYYY` | Daily rates |
| `GET https://www.cbr.ru/scripts/XML_val.asp` | Currency metadata |

## Database

Room database `cbrf_rates.db`, version 3, `fallbackToDestructiveMigration` enabled. To change schema: update the entity, increment `RateDatabase.version`.
