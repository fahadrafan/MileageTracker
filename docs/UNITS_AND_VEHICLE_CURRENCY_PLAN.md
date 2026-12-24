# Fuel Garage — Measurement units and vehicle currency

**Draft for owner review · 24 December 2026 · Android**

Implementation has not started. All delivery checks below are open.

**Goal** — A driver can change measurement units without changing the meaning of a single fill. Changing the default currency affects only the starting selection for new vehicles. Each existing vehicle keeps its own prices, expenses and currency.

**Proposed timing** — Coordinate the data changes with [local backup and restore](backup-restore.md) before UPI and OCR. Follow the Android readiness checks in the [2.0 roadmap](FUEL_GARAGE_2.0_ROADMAP.md). This proposal does not change roadmap status or reopen iOS work.

## 1. Product behaviour

### Currency

| Action | Result |
|---|---|
| Change **Default Currency** in Settings | Apply immediately, without a confirmation. Leave all existing vehicles alone, including empty ones. |
| Add a vehicle | Preselect the saved default once when the form opens. Allow an override. Saving the vehicle leaves the default unchanged. |
| Edit a vehicle without fuel entries | Allow a currency change. Clear any stale last amount and price if the currency changes. |
| Edit a vehicle with fuel entries | Show the currency as read-only. Keep the other vehicle fields editable. |
| View, add or edit a fill | Use the selected vehicle's currency for amounts, prices, validation, warnings, spending and cost per distance. |
| Export or restore | Preserve each vehicle's currency and the app default separately. |

Settings subtitle — “Used when adding new vehicles. Existing vehicles are unaffected.”

Edit Vehicle helper — “This vehicle has fuel records in INR. Changing currency would give those amounts a different meaning.” Substitute the vehicle's actual code.

For example, changing the default from INR to AED leaves the Kiger and Meteor in INR. The next Add Vehicle form starts in AED. A driver can still choose INR for that vehicle.

Store the currency code, such as `INR` or `AED`, once on the vehicle. Derive the lock from whether entries currently exist. Under this proposal, deleting the last entry unlocks the field. Never convert money or silently replace a currency symbol. Keep exchange rates, mixed currencies within one vehicle and online services out of scope. Future UPI eligibility must use the vehicle's currency. Future cross-vehicle reports must group spending by currency.

### Measurement units

Keep distance and fuel preferences application-wide. Offer kilometres and miles, plus litres, US gallons and Imperial gallons. Always distinguish the two gallons, including in mileage labels. The [UK Vehicle Certification Agency](https://www.vehicle-certification-agency.gov.uk/fuel-consumption-co2/fuel-consumption-guide/fuel-cost/) uses Imperial mpg alongside fuel prices per litre.

Propose one **Measurement Units** dialog with distance and fuel selectors and one Apply action. Keep selections local until the user applies them. Check all vehicles, including those with only recorded gap odometer bounds.

| Situation | Behaviour |
|---|---|
| Same selection | Close without a write or warning. |
| No vehicles, or no fuel entries and no recorded gap readings anywhere | Apply immediately. |
| Any fuel entry or recorded gap reading exists | Show a preview and require confirmation. |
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

## 2. Choices to settle before implementation

1. **Mileage display.** Start with automatic mileage based on both selectors. An optional independent override would let UK drivers enter litres and miles while viewing Imperial mpg. Recommend offering **Automatic** plus an explicit mileage choice if that workflow is wanted. Decide before finalising the schema, settings and backup fields. The two-selector design below works without an override.
2. **Pre-release readings.** Older records contain raw numbers and no per-entry unit history. Even a field named `odometerKm` may contain miles. With no production users, skip a full migration wizard. Recommend confirming the development dataset's original units once before migration and using a documented fixture convention for old backups. Never infer source units solely from the last selected setting. See Phase 1 for ambiguous data.

## 3. Conversion contract

Keep Room, the mileage engine and new backups in kilometres, litres and vehicle currency per litre. Save the actual amount paid in vehicle currency. Convert at input and presentation boundaries. Unit changes never rewrite history. Keep mileage, statistics and entry numbers derived.

Let **D** be kilometres per selected distance unit and **V** be litres per selected volume unit. Use 1 for km and L, 1.609344 for mi, 3.785411784 for US gal and 4.54609 for Imperial gal.

| Quantity | Internal → display | Input → internal |
|---|---|---|
| Odometer, gap bounds, distance, range | km ÷ D | reading × D |
| Fuel quantity | L ÷ V | quantity × V |
| Price per fuel unit | price/L × V | price ÷ V |
| Mileage | km/L × V ÷ D | Derived only |
| Cost per distance | cost/km × D | Derived only |
| Amount paid and total spent | Unchanged | Unchanged |

For an independent mileage override, take D and V for the mileage row from that override alone. Never change fuel input, fuel price or odometer units as a side effect.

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

- [ ] Confirm the two open choices. Check the current Room and JSON versions again before assigning new ones. Retain an untouched copy of development data for comparison.
- [ ] Add a required currency code to the vehicle entity, domain model and mappers. Keep `app_settings.currency` as the default. Do not duplicate currency on fuel entries or gaps.
- [ ] Migrate Room v5 → v6 without dropping data. Seed existing vehicle currencies from the pre-upgrade app currency. Handle installations where the Room settings row is absent and Android still has legacy DataStore preferences. Resolve settings before finalising vehicle values. Export and check in the Room schema.
- [ ] For confirmed legacy source units, normalise odometers, gap bounds, quantities, prices and last-price prefills exactly once. Leave amounts, IDs, dates, full-tank flags, gap links and entry ordering intact. Use the same conversion rules for database and backup imports.
- [ ] Treat old `GALLONS` as ambiguous. If the source is uncertain, preserve the original and resolve the units before conversion. For old imports, let the user confirm the source units in the existing restore review. If a file mixes units, require a corrected copy before replacing data. Never apply one guessed conversion across mixed history.
- [ ] Write JSON v3 with explicit per-vehicle currency, default currency and unambiguous unit preferences. Define v3 measurements as canonical regardless of display settings. Validate currency codes and unit values before replacement. Never convert v3 values again on restore.
- [ ] Read standalone JSON v1/v2 and existing ZIP payloads. Take missing vehicle currencies from the backup's own settings. Preserve v1's empty gap list and v2 gap placement. Reject missing or unsupported v3 currencies. Retain ZIP package v1 and update manifest payload metadata from the actual JSON bytes.
- [ ] Preserve staged validation, confirmations, cancellation and transactional rollback for settings, vehicles, entries and gaps. Keep CSV viewing-only. Retain `odometer_km`, label litres and price per litre explicitly and add the vehicle currency code, including for empty vehicles.

### Phase 2 — Vehicle and default currency

- [ ] Add the default subtitle and currency selector to the shared vehicle dialog on Home and Dashboard. Preserve a user's override through recomposition and validation failures.
- [ ] Enforce the lock in the repository within a write transaction. Recheck for fuel entries when saving an edit. Reject a stale currency edit if the first fill was added while the dialog was open. Similarly, guard a pending first fill against a currency change.
- [ ] Pass the vehicle currency to all money displays and warnings. Do not show the app default while vehicle data is still loading. Verify edits to unrelated fields preserve the code and prefills.

### Phase 3 — Unit conversion, entry and chronology

- [ ] Add a pure shared `UnitConverter.kt`. Keep `MileageCalculator.kt` as the sole statistics engine. Use the existing intelligent calculator in the selected input units, preserving all three input pairs and last-edited-field behaviour.
- [ ] Convert before validation and saving. Compare odometers, gap bounds and warning thresholds in canonical units. Keep hard blocks, insertion warnings, gap review and verified interval rules intact. Convert values back for error messages.
- [ ] Remove whole-number truncation from edit and prefill paths. Support fractional converted readings, review input limits and keyboards, and retain original precision for untouched fields. An edit to date or full-tank status alone must never resave rounded numbers.
- [ ] Define consistent precision for equivalent readings across units. Test duplicate detection at conversion boundaries without merging legitimately distinct neighbouring readings. Never sort by rounded display text.

### Phase 4 — Settings and presentation

- [ ] Implement the combined settings dialog and preview. Use one settings snapshot and one atomic update. Keep pending selection separate from saved state. Ensure an open draft cannot silently change its input units.
- [ ] Update Home, Dashboard, History, recent fills, price labels, cost per distance, mileage warnings, tooltips, delete confirmations and both gap dialogs. Preserve existing layouts and empty states.
- [ ] Update **How Much Did I Drive?** including current odometer, remaining range, fuel estimates and the handoff to Add Fuel. Convert each value exactly once. Test with a non-metric odometer.
- [ ] Update the backup documentation and roadmap during implementation, including the future vehicle-level INR rule. Leave UPI, OCR and attachments outside this change.

### Phase 5 — Verification and closeout

- [ ] Cover all six combinations above, each unit changed independently, zero readings and repeated switches. Verify stored measurements are identical before and after 100 switches and after a cold restart.
- [ ] Test no vehicles, empty vehicles, gap-only readings and an empty vehicle alongside another with history. Check Apply, Cancel, Back, unchanged selection and failed writes.
- [ ] Save in miles and gallons, edit in km and litres, then change only the date. Verify precision, prefills, chronology, duplicate blocks, gap bounds and unchanged verified mileage. Include partial fills and one-sided gaps.
- [ ] Test INR and AED vehicles together. Change the default, override it on creation, attempt locked edits from both screens, delete the last fill and verify the agreed unlock behaviour.
- [ ] Test fresh creation, v5 upgrades with and without Room settings, legacy JSON v1/v2, older ZIPs, v3 round trips under non-metric preferences, invalid codes, ambiguous sources, failed restore and cancellation. Inspect CSV values and headers.
- [ ] Run Android host, device and Compose tests. Verify dialog readability with large text, a small screen and dark theme. Record commands, device, pass/fail counts and any unresolved issues here before marking complete.

Suggested commands from the repository root

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :shared:testAndroidHostTest
./gradlew :shared:connectedAndroidDeviceTest :app:connectedDebugAndroidTest
```

## 5. Expected files

Paths below are relative to `shared/src/commonMain/kotlin/com/example/mileagetracker/` unless otherwise indicated.

| Area | Files to review or change |
|---|---|
| Vehicle data | `data/entity/Vehicle.kt`, `domain/model/Vehicle.kt`, `data/repository/EntityMappers.kt`, `data/dao/VehicleDao.kt`, `domain/repository/VehicleRepository.kt`, `data/repository/RoomVehicleRepository.kt` |
| Database and preferences | `data/database/{FuelGarageDatabase,DatabaseMigrations,TypeConverters}.kt`, `data/preferences/{SettingsDao,UserPreferencesRepository}.kt`, `data/preferences/model/FuelUnit.kt`, repository `shared/schemas/` |
| Backup and CSV | `backup/{BackupData,BackupVersion,BackupAndRestoreManager,BackupArchiveManifest}.kt`, Android `AndroidBackupArchiveService.kt` |
| Settings and vehicle forms | `ui/settings/{SettingsScreen,SettingsViewModel}.kt`, `ui/vehicle/VehicleDialog.kt`, `navigation/AppNavigation.kt`, `ui/dashboard/DashboardViewModel.kt` |
| Conversion and validation | `utils/{UnitConverter,Formatters,MileageCalculator}.kt`, `domain/fuel/{FuelInput,FuelCalculator,ChronologyValidator,GapBounds}.kt`, `ui/fuel/{FuelEntryScreen,FuelEntryUiState,FuelEntryViewModel}.kt` |
| Display and gap review | `ui/home/{HomeScreen,VehicleCard}.kt`, `ui/dashboard/{DashboardScreen,DashboardTooltips}.kt`, `ui/history/HistoryScreen.kt`, `ui/components/dialogs/{GapPlacementDialog,HistoryGapDialog}.kt` |
| Tests and documentation | Repository `shared/src/{commonTest,persistenceTest,androidHostTest,androidDeviceTest}/`, `app/src/androidTest/`, [backup guide](backup-restore.md), [roadmap](FUEL_GARAGE_2.0_ROADMAP.md) |

**Release check** — Ship the storage, input and display changes together. A build that writes canonical backups while the entry form still saves raw non-metric readings would mislabel those records on restore.
