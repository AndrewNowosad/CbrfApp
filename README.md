# CBRF Rates

Android app that shows daily foreign exchange rates from the [Central Bank of the Russian Federation](https://www.cbr.ru/).

<!-- Screenshots: add images here once available -->

## Features

**Main screen**
- Full list of CBRF currency rates for today (and tomorrow when published); on weekends and holidays the latest published rates are shown, as they stay in force until the next publication
- Color-coded trend indicators — green/red (invertible for color-blind users)
- Date picker and horizontal swipe for historical rate lookup
- Pull-to-refresh

**Home screen widgets** (Jetpack Glance)

One resizable widget (3×2 by default) showing up to 4 currencies. The layout adapts to the size — a single large rate or a one-column list — and when not all currencies fit, the first ones in the configured order are shown. Each widget instance is individually configurable (currency selection, ordering) and auto-refreshes in the background.

A second, *Simple* widget (5×2 by default) shows the same currencies as plain white text right on the wallpaper, styled after the launcher's At a Glance line: `🇺🇸 USD 81.50 → 81.85` per line (today → tomorrow once tomorrow's rates are published; only the latest rate when the widget is too narrow); lines that don't fit are hidden.

**Settings**
- Update interval: 1 h / 3 h / 6 h / 12 h / 24 h
- Decimal places: 2 or 4
- Rate per CBR nominal: e.g. `10000 IDR 48.12` instead of `IDR 0.00` (and `1 USD` alongside) (off by default)
- Invert trend colors
- Language: system / English / Russian
- Theme: system / light / dark
- Widget background mode, transparency and corner radius

## Tech stack

| Layer | Libraries |
|-------|-----------|
| UI | Jetpack Compose (BOM 2024.09), Glance 1.1, Material 3 |
| DI | Hilt 2.60 |
| Data | Room 2.8, DataStore 1.1, Retrofit 2.11 + OkHttp 4.12, kotlinx.serialization |
| Background | WorkManager 2.9 |
| Language | Kotlin 2.4, Coroutines 1.8 |

## Architecture

Three-layer clean architecture:

```
presentation/   — Compose screens, ViewModels, Glance widgets
domain/         — use cases, repository interfaces, UI models
data/           — Room DB, Retrofit API, DataStore preferences, XML parsers
```

Dependency injection via Hilt with entry points for widgets and workers.

## Build

**Requirements:** Android Studio Rabbit 2 (2026.2.2)+, JDK 17, min SDK 31, target SDK 35. Built with AGP 9.5 / Gradle 9.6 / Kotlin 2.4.

```bash
# debug
./gradlew assembleDebug

# release (requires signing config)
./gradlew assembleRelease
```

## API

Rates are fetched from the CBRF public XML feed — no API key required.

| Endpoint | Description |
|----------|-------------|
| `GET https://www.cbr.ru/scripts/XML_daily.asp?date_req=DD/MM/YYYY` | Daily rates (omit param for today) |
| `GET https://www.cbr.ru/scripts/XML_val.asp` | Currency list |
| `GET https://www.cbr.ru/scripts/XML_val.asp?d=1` | Currency list (D1) |
