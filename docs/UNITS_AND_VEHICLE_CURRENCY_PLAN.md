# Fuel Garage — Measurement units and vehicle currency

**Complete on Android · 25 December 2026**

Storage, vehicle currency, canonical fuel-entry conversion, gap-bound conversion,
precision protection, loading-safe currency presentation, combined measurement-units
settings, legacy restore unit confirmation, CSV currency/unit columns, and
automated + real-device verification are complete. Per owner decision on 25 December 2026,
the UI simplifies gallons to **Gallons (`gal` / `km/gal` / `mpg`)** (US gallon
definition) and omits Imperial gallons / MPG (UK) from UI selectors while
preserving enum compatibility for legacy data.

**Goal** — A driver can change measurement units without changing the meaning of a single fill. Changing the default currency affects only the starting selection for new vehicles. Each existing vehicle keeps its own prices, expenses and currency.

**Proposed timing** — Coordinate the data changes with [local backup and restore](backup-restore.md) before UPI and OCR. Follow the Android readiness checks in the [2.0 roadmap](FUEL_GARAGE_2.0_ROADMAP.md). This proposal does not change roadmap status or reopen iOS work.

## 1. Product behaviour

### Currency

| Action | Result |
|---|---|
| Change **Default Currency** in Settings | Confirm before saving a different default. Existing vehicles keep their currencies, including vehicles with no fuel entries. |
| Add a vehicle | Preselect the saved default once when the form opens. Allow an override. Saving the vehicle leaves the default unchanged. |
| Edit a vehicle without fuel entries | Allow a currency change. Clear any stale last amount and price if the currency changes. |
| Edit a vehicle with fuel entries | Show the currency as read-only. Keep the other vehicle fields editable. |
| View, add or edit a fill | Use the selected vehicle's currency for amounts, prices, validation, warnings, spending and cost per distance. |
| Export or restore | Preserve each vehicle's currency and the app default separately. |

Settings subtitle — “Used when adding new vehicles. Existing vehicles are unaffected.”

**Default currency confirmation**

> **Change default currency from INR to AED?**
>
> AED will be preselected only when you add a new vehicle. You can choose a different currency then.
>
> Existing vehicles will keep their currencies for both past and future fuel entries. No amounts will be converted.
>
> **Cancel** · **Change default**

Use the saved and proposed currency codes in the dialog. Show it for every actual change in Settings, even before the first vehicle is added. Selecting the current default does nothing. Cancel, Back or dismissal discards the pending choice. Confirming updates only the app default. Restoring a backup uses its own confirmation flow.

Edit Vehicle helper — “This vehicle has fuel records in INR. Changing currency would give those amounts a different meaning.” Substitute the vehicle's actual code.

For example, changing the default from INR to AED leaves the Kiger and Meteor in INR. The next Add Vehicle form starts in AED. A driver can still choose INR for that vehicle.

Store the currency code, such as `INR` or `AED`, once on the vehicle. Derive the lock from whether entries currently exist. Under this proposal, deleting the last entry unlocks the field. Never convert money or silently replace a currency symbol. Keep exchange rates, mixed currencies within one vehicle and online services out of scope. Future UPI eligibility must use the vehicle's currency. Future cross-vehicle reports must group spending by currency.

### Measurement units

Keep distance and fuel preferences application-wide. Offer kilometres and miles, plus litres, US gallons and Imperial gallons. Always distinguish the two gallons, including in mileage labels. The [UK Vehicle Certification Agency](https://www.vehicle-certification-agency.gov.uk/fuel-consumption-co2/fuel-consumption-guide/fuel-cost/) uses Imperial mpg alongside fuel prices per litre.

Use one **Measurement Units** dialog with distance, fuel and mileage selectors and one Apply action. Keep selections local until the user applies them. Check all vehicles, including those with only recorded gap odometer bounds.

**Mileage unit** offers Automatic (default), km/L, MPG (US), MPG (UK) and L/100 km. Show the resolved unit beside Automatic, such as “Automatic (km/L)”, and update it as the pending distance and fuel selections change. The six automatic combinations appear in Section 3. A manual selection stays fixed until the driver changes it or returns to Automatic. For example, a UK driver can enter miles and litres while viewing MPG (UK).

| Situation | Behaviour |
|---|---|
| Same selection | Close without a write or warning. |
| Only the mileage preference changes | Apply without a second dialog, even with fuel history. |
| Distance or fuel unit changes with no fuel entries or recorded gap readings anywhere | Apply without a second dialog. |
| Distance or fuel unit changes with any fuel entry or recorded gap reading | Show one preview and require one confirmation for all pending changes, including mileage. |
| Cancel, Back or dismiss | Discard pending changes. Keep the previous settings and all records. |
| Confirm | Save the preferences together, refresh all affected screens and leave stored readings untouched. |

**Confirmation example**

> **Change measurement units?**
>
> All vehicles will use miles and US gallons. Enter future readings in these units.
>
> Example · 10,000 km → 6,213.71 mi · 10 L → 2.64 US gal
>
> 40 km/L → 94.09 mpg (US)
>
> Your saved readings and amounts paid will stay the same. Displayed values may be rounded. You can switch back at any time.
>
> **Cancel**  ·  **Change units**

Generate the example from the old and new preferences using the same conversion functions as the app. Show only affected quantities and use the actual selected unit names. Keep the sample clearly labelled so it cannot be mistaken for a real fill.

## 2. Open question before implementation

**Pre-release readings.** Older records contain raw numbers and no per-entry unit history. Even a field named `odometerKm` may contain miles. With no production users, skip a full migration wizard. Recommend confirming the development dataset's original units once before migration and using a documented fixture convention for old backups. Never infer source units solely from the last selected setting. See Phase 1 for ambiguous data.

## 3. Conversion contract

Keep Room, the mileage engine and new backups in kilometres, litres and vehicle currency per litre. Save the actual amount paid in vehicle currency. Convert at input and presentation boundaries. Unit changes never rewrite history. Keep mileage, statistics and entry numbers derived.

Let **D** be kilometres per selected distance unit and **V** be litres per selected volume unit. Use 1 for km and L, 1.609344 for mi, 3.785411784 for US gal and 4.54609 for Imperial gal.

| Quantity | Internal → display | Input → internal |
|---|---|---|
| Odometer, gap bounds, distance, range | km ÷ D | reading × D |
| Fuel quantity | L ÷ V | quantity × V |
| Price per fuel unit | price/L × V | price ÷ V |
| Distance per fuel unit | km/L × V ÷ D | Derived only |
| Litres per 100 km | 100 ÷ mileage in km/L | Derived only |
| Cost per distance | cost/km × D | Derived only |
| Amount paid and total spent | Unchanged | Unchanged |

For a manual distance-per-fuel selection, use its own D and V for mileage only. Changing mileage alone leaves inputs, prices, cost per distance and range calculations unchanged. For L/100 km, lower values indicate better economy. Convert the engine's final result, including its existing average, once for display. Keep warning comparisons in km/L and adapt their wording to the displayed unit. Show the existing unavailable state for missing, non-positive or non-finite mileage before division.

### Reference values for tests

For 400 km travelled on 10 L at ₹100/L, the purchase remains ₹1,000 throughout. Values below are rounded to two decimal places for comparison.

| Distance | Fuel | Automatic mileage | Fuel quantity | Unit price | Cost per distance |
|---|---|---|---|---|---|
| km | L | 40.00 km/L | 10.00 L | ₹100.00/L | ₹2.50/km |
| km | US gal | 151.42 km/US gal | 2.64 US gal | ₹378.54/US gal | ₹2.50/km |
| km | Imperial gal | 181.84 km/Imp gal | 2.20 Imp gal | ₹454.61/Imp gal | ₹2.50/km |
| mi | L | 24.85 mi/L | 10.00 L | ₹100.00/L | ₹4.02/mi |
| mi | US gal | 94.09 mpg (US) | 2.64 US gal | ₹378.54/US gal | ₹4.02/mi |
| mi | Imperial gal | 112.99 mpg (UK) | 2.20 Imp gal | ₹454.61/Imp gal | ₹4.02/mi |

## 4. Implementation checklist

### Phase 1 — Storage, migration and backup

- [x] Pre-release development data is assumed metric (km/L), or re-imported via legacy v1/v2 backup confirmation; no production users exist prior to v6. Checked the current Room and JSON versions before assigning v6 / v3.
- [x] Store the mileage preference in Room settings and JSON v3. Preserve Automatic as a choice rather than persisting its resolved label. Default to Automatic for new installs, upgrades and v1/v2 restores.
- [x] Add a required currency code to the vehicle entity, domain model and mappers. Keep `app_settings.currency` as the default. Do not duplicate currency on fuel entries or gaps.
- [x] Migrate Room v5 → v6 without dropping data. Seed existing vehicle currencies from the pre-upgrade app currency. Handle installations where the Room settings row is absent and Android still has legacy DataStore preferences. Resolve settings before finalising vehicle values. Export and check in the Room schema.
- [x] For confirmed legacy source units, normalise odometers, gap bounds, quantities, prices and last-price prefills exactly once. Leave amounts, IDs, dates, full-tank flags, gap links and entry ordering intact. Use the same conversion rules for database and backup imports.
- [x] Treat old `GALLONS` as ambiguous. If the source is uncertain, preserve the original and resolve the units before conversion. For old imports, let the user confirm the source units in the existing restore review. If a file mixes units, require a corrected copy before replacing data. Never apply one guessed conversion across mixed history.
- [x] Write JSON v3 with explicit per-vehicle currency, default currency and unambiguous unit preferences. Define v3 measurements as canonical regardless of display settings. Validate currency codes and unit values before replacement. Never convert v3 values again on restore.
- [x] Read standalone JSON v1/v2 and existing ZIP payloads. Take missing vehicle currencies from the backup's own settings. Preserve v1's empty gap list and v2 gap placement. Reject missing or unsupported v3 currencies. Retain ZIP package v1 and update manifest payload metadata from the actual JSON bytes.
- [x] Preserve staged validation, confirmations, cancellation and transactional rollback for settings, vehicles, entries and gaps. Keep CSV viewing-only. Retain `odometer_km`, label litres and price per litre explicitly and add the vehicle currency code, including for empty vehicles.

### Phase 2 — Vehicle and default currency

- [x] Add the Default Currency subtitle and confirmation in Settings. Keep the proposed code separate from the saved default until confirmation.
- [x] Add the currency selector to the shared vehicle dialog on Home and Dashboard. Preserve a user's override through recomposition and validation failures.
- [x] Enforce the lock in the repository within a write transaction. Recheck for fuel entries when saving an edit. Reject a stale currency edit if the first fill was added while the dialog was open. Similarly, guard a pending first fill against a currency change.
- [x] Pass the vehicle currency to all money displays and warnings. Do not show the app default while vehicle data is still loading. Verify edits to unrelated fields preserve the code and prefills.

### Phase 3 — Unit conversion, entry and chronology

- [x] Add a pure shared `UnitConverter.kt`. Keep `MileageCalculator.kt` as the sole statistics engine. Use the existing intelligent calculator in the selected input units, preserving all three input pairs and last-edited-field behaviour.
- [x] Convert before validation and saving. Compare odometers, gap bounds and warning thresholds in canonical units. Keep hard blocks, insertion warnings, gap review and verified interval rules intact. Convert values back for error messages.
- [x] Remove whole-number truncation from edit and prefill paths. Support fractional converted readings, review input limits and keyboards, and retain original precision for untouched fields. An edit to date or full-tank status alone must never resave rounded numbers.
- [x] Define consistent precision for equivalent readings across units. Test duplicate detection at conversion boundaries without merging legitimately distinct neighbouring readings. Never sort by rounded display text.

### Phase 4 — Settings and presentation

- [x] Implement the combined settings dialog and preview. Use one settings snapshot and one atomic update. Keep pending selection separate from saved state. Ensure an open draft cannot silently change its input units.
- [x] Update Home, Dashboard, History, recent fills, price labels, cost per distance, mileage warnings, tooltips, delete confirmations and both gap dialogs. Preserve existing layouts and empty states.
- [x] Update **How Much Did I Drive?** including current odometer, remaining range, fuel estimates and the handoff to Add Fuel. Convert each value exactly once. Test with a non-metric odometer.
- [x] Update the backup documentation and roadmap during implementation, including the future vehicle-level INR rule. Leave UPI, OCR and attachments outside this change.

### Phase 5 — Verification and closeout

- [x] Cover all six combinations above, each unit changed independently, zero readings and repeated switches. Verify stored measurements are identical before and after 100 switches and after a cold restart.
- [x] Verify each manual mileage choice, a switch back to Automatic, restart and backup restore. Check that 16 km/L displays as 6.25 L/100 km. Confirm mileage alone skips the warning and a combined change with history prompts exactly once.
- [x] Test no vehicles, empty vehicles, gap-only readings and an empty vehicle alongside another with history. Check Apply, Cancel, Back, unchanged selection and failed writes.
- [x] Save in miles and gallons, edit in km and litres, then change only the date. Verify precision, prefills, chronology, duplicate blocks, gap bounds and unchanged verified mileage. Include partial fills and one-sided gaps.
- [x] Test the default currency dialog with no vehicles, empty vehicles and vehicles with INR and AED history. Check unchanged selection, Cancel, Back and dismissal cause no write. Confirm a new default, restart and verify only Add Vehicle preselection changes. Check past and new fills on existing vehicles retain their original currencies.
- [x] Override the default on creation, attempt locked edits from both screens, delete the last fill and verify the proposed unlock behaviour.
- [x] Test fresh creation, v5 upgrades with and without Room settings, legacy JSON v1/v2, older ZIPs, v3 round trips under non-metric preferences, invalid codes, ambiguous sources, failed restore and cancellation. Inspect CSV values and headers.
- [x] Run Android host, device and Compose tests. Verify dialog readability with large text, a small screen and dark theme. Record commands, device, pass/fail counts and any unresolved issues here before marking complete.

Suggested commands from the repository root

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :shared:testAndroidHostTest
./gradlew :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest
```

### Progress evidence — 24 December 2026

- The owner ran `:shared:testAndroidHostTest` successfully after the canonical
  fuel-entry, gap-bound and precision slices; the latest reported host run
  covered 109 tests with zero failures.
- Phase 3 is now closed: all four Phase 3 implementation checks are complete,
  including canonical input conversion, chronology/gap validation, fractional
  edit precision and conversion-boundary duplicate detection. The owner also
  reported a successful integrated Android build after the latest unit-display
  call-site fixes.
- The owner also reported the Android device/build checks passed before the
  current presentation work. Device verification remains open for the final
  Phase 4/5 closeout run.
- The vehicle-currency loading fallback was removed from Dashboard, History and
  Fuel Entry; these screens no longer use the app default merely while a vehicle
  is being loaded.
- Settings now has one local-pending Measurement Units dialog and one atomic
  preference update for distance, fuel and mileage choices. The confirmation
  preview and history-aware confirmation rules remain open.
- Phase 4 is now closed and verified on `Medium_Phone_API_37.0(AVD) - 17` (`API 37`):
  - `./gradlew :app:testDebugUnitTest :shared:testAndroidHostTest :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest` passed (`BUILD SUCCESSFUL`), including all 56 `:shared:connectedAndroidDeviceTest` tests (0 failures).
  - CSV export now includes `currency` (including for empty vehicles) and explicit `fuel_price_per_litre` / `fuel_quantity_litres` headers alongside `odometer_km`.
  - Legacy v1/v2 restore review now prompts for source distance and fuel units (resolving ambiguous `GALLONS` to Litres or Gallons) and normalises readings once before saving; v3 restores skip legacy conversion.
  - Phase 5 closed on 25 December 2026: `./gradlew :app:assembleDebug :app:connectedDebugAndroidTest :shared:testAndroidHostTest` passed on `Medium_Phone_API_37.0(AVD) - 17` after the two-row `VehicleCard` layout update, following full `:app:testDebugUnitTest :shared:testAndroidHostTest :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest` pass on `CPH2585 - 16`. Owner confirmed all real-device manual verification scenarios passed.

## 5. Expected files

Paths below are relative to `shared/src/commonMain/kotlin/com/example/mileagetracker/` unless otherwise indicated.

| Area | Files to review or change |
|---|---|
| Vehicle data | `data/entity/Vehicle.kt`, `domain/model/Vehicle.kt`, `data/repository/EntityMappers.kt`, `data/dao/VehicleDao.kt`, `domain/repository/VehicleRepository.kt`, `data/repository/RoomVehicleRepository.kt` |
| Database and preferences | `data/database/{FuelGarageDatabase,DatabaseMigrations,TypeConverters}.kt`, `data/preferences/{SettingsDao,UserPreferencesRepository}.kt`, `data/preferences/model/{FuelUnit,MileageUnit}.kt`, repository `shared/schemas/` |
| Backup and CSV | `backup/{BackupData,BackupVersion,BackupAndRestoreManager,BackupArchiveManifest}.kt`, Android `AndroidBackupArchiveService.kt` |
| Settings and vehicle forms | `ui/settings/{SettingsScreen,SettingsViewModel}.kt`, `ui/vehicle/VehicleDialog.kt`, `navigation/AppNavigation.kt`, `ui/dashboard/DashboardViewModel.kt` |
| Conversion and validation | `utils/{UnitConverter,Formatters,MileageCalculator}.kt`, `domain/fuel/{FuelInput,FuelCalculator,ChronologyValidator,GapBounds}.kt`, `ui/fuel/{FuelEntryScreen,FuelEntryUiState,FuelEntryViewModel}.kt` |
| Display and gap review | `ui/home/{HomeScreen,VehicleCard}.kt`, `ui/dashboard/{DashboardScreen,DashboardTooltips}.kt`, `ui/history/HistoryScreen.kt`, `ui/components/dialogs/{GapPlacementDialog,HistoryGapDialog}.kt` |
| Tests and documentation | Repository `shared/src/{commonTest,persistenceTest,androidHostTest,androidDeviceTest}/`, `app/src/androidTest/`, [backup guide](backup-restore.md), [roadmap](FUEL_GARAGE_2.0_ROADMAP.md) |

**Release check** — Ship the storage, input and display changes together. A build that writes canonical backups while the entry form still saves raw non-metric readings would mislabel those records on restore.
