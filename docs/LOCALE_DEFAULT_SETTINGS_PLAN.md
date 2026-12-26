# Fuel Garage — Locale-Based Initial Settings

**Status:** Deferred (post-unit-conversion QA, pre-release)  
**Scope:** Fresh installs only (Android first; shared mapping in `commonMain`)

## Goal

Seed `AppSettings` on a **fresh install** using the device's locale/region so new users start with familiar currency and measurement units (e.g., `USD` / `mi` / `US gal` in the US, `JPY` / `km` / `L` in Japan, `GBP` / `mi` / `L` / `mpg (UK)` in the UK) without requiring network access, permissions, or Play Store APIs.

## Rules & Safeguards

1. **Fresh install only:** Apply locale defaults only when **both** the Room `app_settings` row is absent **and** the legacy `user_preferences` DataStore has no stored keys (`preferences.asMap().isEmpty()`).
2. **Never overwrite existing users:** Upgrades from older versions, existing Room settings, backup restores, and later device-region changes must never alter saved preferences.
3. **Offline & privacy-friendly:** Use only standard `java.util.Locale` / `java.util.Currency` on Android — no location permission or network calls.
4. **Safe fallback:** Any currency code not present in `Currency.entries` falls back to `Currency.INR` (or `Currency.USD` once decided); unknown regions fall back to metric (`DistanceUnit.KM`, `FuelUnit.LITRES`, `MileageUnit.AUTOMATIC`).

## Proposed Implementation

1. **Pure region-mapping helper (`commonMain`):**
   - Add `defaultSettingsForRegion(countryCode: String, currencyCode: String?): AppSettings` in `data/preferences/` (alongside `AppSettings`).
   - Map currency from `currencyCode` matching `Currency.entries`, with fallback.
   - Map units by `countryCode`:
     - `US` → `DistanceUnit.MILES`, `FuelUnit.US_GALLONS`, `MileageUnit.AUTOMATIC`
     - `GB` → `DistanceUnit.MILES`, `FuelUnit.LITRES`, `MileageUnit.MPG_UK`
     - Metric regions (e.g., `IN`, `JP`, `AE`, `DE`, etc.) → `DistanceUnit.KM`, `FuelUnit.LITRES`, `MileageUnit.AUTOMATIC`
2. **Android initialization (`DataStoreManager.kt`):**
   - In `readLegacySettings(context)`, if `preferences.asMap().isEmpty()`, resolve `Locale.getDefault()` and `runCatching { Currency.getInstance(locale).currencyCode }.getOrNull()` and pass them to `defaultSettingsForRegion(...)`.
   - Otherwise keep the existing `AppSettings.fromStoredValues(...)` path.
3. **Tests:**
   - `commonTest`: Cover `US`, `GB`, `JP`, `IN`, and an unsupported currency/country fallback.
   - `androidDeviceTest`: Verify `LegacySettingsTest` continues to preserve legacy DataStore values over locale defaults.

## Affected Files

- `shared/src/commonMain/kotlin/com/example/mileagetracker/data/preferences/UserPreferencesRepository.kt` (or a small companion file in `data/preferences/`)
- `shared/src/androidMain/kotlin/com/example/mileagetracker/data/preferences/DataStoreManager.kt`
- `shared/src/commonTest/kotlin/com/example/mileagetracker/data/preferences/LocaleDefaultSettingsTest.kt` (new)
- `shared/src/androidDeviceTest/kotlin/com/example/mileagetracker/data/database/LegacySettingsTest.kt`
