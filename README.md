# Bill Simulator

An offline-first, **AI-assisted** Android utility application built with Kotlin and Jetpack Compose for tracking electricity meter readings, simulating running and projected monthly bills, maintaining an audit-safe billing ledger, and visualizing historical usage trends.

## AI-Assisted Development & Governance (`rule.md`)

This project is built through a structured **human-directed, AI-assisted** workflow governed by [`rule.md`](./rule.md):

- **Project Owner's Role (You):**
  - Sets product direction, UX flows, and domain priorities (billing dates, cycle caps, filtering, analytics ranges).
  - Authors and enforces the mandatory guardrails in `rule.md`—including financial audit safety, formula protection, and database migration safety.
  - Resolves design ambiguities before implementation and reviews all behavioral and verification reports.
- **AI Agents' Role:**
  - Implements Android Kotlin/Jetpack Compose features, Room schema migrations, Cloud Firestore sync, security rules, and automated tests within the constraints of `rule.md`.
  - **Stops on ambiguity** rather than inventing business rules or silently altering existing workflows.
  - Protects financial integrity by keeping calculation formulas intact, enforcing non-destructive Room migrations, and using void-and-reversal audit records instead of hard deletes.
  - Builds and runs available unit/Robolectric tests after changes and explicitly reports both verified checks and unverified runtime/UI limits.

## Screenshots

| Simulator | Billing Ledger | Historical Analysis |
| :---: | :---: | :---: |
| <img src="docs/screenshots/simulator.jpg" alt="Bill Simulator screen" width="240" /> | <img src="docs/screenshots/billing-ledger.jpg" alt="Billing Ledger screen" width="240" /> | <img src="docs/screenshots/historical-analysis.jpg" alt="Historical Analysis screen" width="240" /> |

## Features

- **Bill Simulator (`MainActivity.kt`)**
  - Custom numeric keypad for entering current meter readings against the latest active bill's closing kWh and effective rate.
  - Real-time running consumption (`kWh`), running bill estimate, daily average usage, and monthly projection (`Simulation Breakdown` dialog).
  - Dynamic billing cycle tracking (`BillingCycleUtils.kt`) based on the latest active bill's reading date (`28–31` calendar days, defaulting to the 1st of the current month when no bills exist yet), expanding day-by-day up to a **45-day** cap before marking an orphan cycle.
  - Quick `Add Bill` shortcut directly from the active cycle card.
- **Billing Ledger (`BillingScreen.kt`)**
  - Two-step floating **Add / Edit Bill** flow: select **Year** (`1970–2100` 3-year window), **Month**, and **Date** (`1–28/29/30/31`), then enter meter readings and total bill amount with a top banner showing the selected billing date.
  - Horizontal **Year filter chips** (`All` or specific years) and newest-first ordering while preserving accurate cross-year comparisons (e.g., January vs. prior December).
  - Audit-safe **Void & Reversal** workflow: voiding a bill keeps the original record marked `VOIDED` and inserts a negative `REVERSAL` adjustment entry while excluding both from simulator baselines and analytics charts.
  - Cycle duration, daily average kWh/cost, and projected-vs-actual variance cards between consecutive bills.
- **Historical Analysis (`AnalysisScreen.kt`)**
  - Preset range selector (**`3M`**, **`6M`**, **`1Y`**, **`All`**) across three Material 3 charts (**Bill Amount**, **Power Usage (kWh)**, and **Rate History**), with thinned X-axis labels for longer ranges.
  - Displays both **Selected Range Average** and **All-Time Average** reference lines alongside month-over-month Insights.
- **Themes & Cloud Sync (`SettingsDialog`, `ThemeState.kt`)**
  - Four color themes: **Professional**, **Ocean**, **Forest**, and **Sunset**, persisted locally and synced per account.
  - Optional **Google Sign-In** (via Jetpack Credential Manager) with **Cloud Firestore** sync that uploads un-synced local bills on sign-in and keeps records and preferences synchronized across sessions.

## Calculation Disclaimer & Limitations

> [!IMPORTANT]
> **Informational Estimates Only:** Bill Simulator produces **estimates** for personal tracking, not official utility statements. Always verify actual amounts due against your electricity provider's official invoice.

### How Estimates & Projections Are Computed
1. **Effective Rate (`/kWh`):** `Previous Bill Total Amount ÷ (Previous Current Reading − Previous Starting Reading)`
2. **Running Consumption (`kWh`):** `Current Meter Reading − Latest Closing Reading`
3. **Running Bill Estimate:** `Running Consumption × Effective Rate`
4. **Daily Average (`kWh/day`):** `Running Consumption ÷ Days Elapsed in Cycle`
5. **Projected Monthly Consumption (`kWh`):** `Daily Average × Cycle Days` (`28–31` days, progressing day-by-day up to `45` days)
6. **Projected Monthly Bill:** `Projected Monthly Consumption × Effective Rate`

### Known Limitations
- **Fixed & Non-kWh Charges Can Skew the `/kWh` Rate:** Because the effective rate divides your **entire** previous bill amount by consumed kWh, any non-usage items—such as fixed customer/metering fees, minimum charges, taxes/VAT, late payment penalties, reconnection fees, arrears, or one-time surcharges/rebates—are averaged directly into the `/kWh` rate. A sudden spike or credit in other charges on one bill will skew the computed rate and inflate or understate the next cycle's running and projected estimates.
- **Monthly Tariff & Tier Changes:** Utility generation rates, fuel/system-loss adjustments, and progressive kWh tier brackets frequently change from month to month. The simulator assumes the previous bill's blended rate scales linearly.
- **Early-Cycle Sensitivity:** Projecting from `Running Consumption ÷ Days Elapsed` during the first few days of a billing period magnifies temporary usage spikes or quiet days across the whole month until more days elapse.
- **45-Day Orphan Safeguard:** If more than `45` days have passed since your last recorded reading, projections pause automatically (`Orphan Cycle`) until a newer bill is added so stale readings do not extrapolate indefinitely.

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material Design 3, Navigation Compose
- **Architecture:** MVVM (`ViewModel`, `StateFlow`, `collectAsStateWithLifecycle`)
- **Local Persistence:** Room (`AppDatabase` v3 with non-destructive `MIGRATION_1_2` and `MIGRATION_2_3`), `SharedPreferences`
- **Cloud & Auth:** Firebase Authentication (Google Sign-In via Credential Manager), Cloud Firestore (`firestore_database_id` named database)
- **Testing:** JUnit 4, Robolectric, Roborazzi, Node.js (`@firebase/rules-unit-testing`)

## Project Structure

```text
.
├── .github/workflows/android.yml     # GitHub Actions CI (Debug APK + Unit Tests)
├── app/src/main/java/com/example/
│   ├── MainActivity.kt               # Scaffold, NavigationBar, SettingsDialog, Simulator UI
│   ├── BillingScreen.kt              # Billing ledger cards, Year filters, Void/Reversal, 2-step dialog
│   ├── AnalysisScreen.kt             # Custom Canvas charts (3M/6M/1Y/All) & dual-average insights
│   ├── BillingViewModel.kt           # Billing state, Room writes, and Firestore sync orchestration
│   ├── cloud/
│   │   ├── BillingSyncClient.kt      # Cloud sync abstraction for testability & decoupling
│   │   ├── GoogleAuthHelper.kt       # Credential Manager Google Sign-In & clean sign-out
│   │   ├── FirestoreModels.kt        # Firestore document data classes
│   │   ├── FirestoreSyncRepository.kt# User-scoped Firestore listeners & writes
│   │   └── FirestoreErrorHandler.kt  # Structured Firestore error logging (PII redacted in release)
│   ├── data/
│   │   ├── Billing.kt                # Room @Entity
│   │   ├── BillingDao.kt             # Parameterized queries & transactional void/reversal
│   │   ├── AppDatabase.kt            # Room DB v3 + explicit migrations
│   │   ├── BillingRepository.kt      # Local Room & cloud merge operations
│   │   └── BillingCycleUtils.kt      # Calendar-aware cycle & 45-day orphan utilities
│   └── ui/theme/
│       ├── Color.kt                  # Theme color palettes
│       ├── Theme.kt                  # M3 light/dark scheme mapping
│       ├── ThemeState.kt             # ThemeProfile & SharedPreferences persistence
│       └── Type.kt                   # Plus Jakarta Sans & Inter typography
├── app/google-services.json.example  # Sanitized Firebase Android config template
├── app/schemas/                      # Exported Room database schema snapshots
├── app/src/test/java/com/example/    # Unit, Robolectric, migration, sync, and Roborazzi tests
├── docs/screenshots/                 # Stripped app screenshots used in README
├── firestore.rules                   # Zero-trust per-user Firestore security rules
├── firestore.test.js                 # Firestore security rules emulator tests
├── firebase-blueprint.json           # Firestore schema & index blueprint
├── package.json                      # Node devDependencies for Firestore rules tests
├── rule.md                           # Mandatory project development & financial integrity rules
└── walkthrough.md                    # Security audit summary & verified safeguards
```

## Getting Started (Local Build & Firebase Setup)

- **Application ID:** `com.aistudio.billsimulator.xqmlyc`
- **SDK Levels:** `minSdk 24` · `compileSdk 36` · `targetSdk 36`
- **JDK:** Java 21

### 1. Offline / Local-Only Build
The app works offline using Room without Firebase configured (`MissingGoogleServicesStrategy.WARN` allows Gradle builds without `google-services.json`):

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

### 2. Optional: Enable Cloud Sync with Your Own Firebase Project
1. Create a Firebase project in the [Firebase Console](https://console.firebase.google.com/), add an Android app with package name `com.aistudio.billsimulator.xqmlyc`, and register your debug/release **SHA-1** certificate fingerprint.
2. Enable **Authentication → Google Sign-In** and create a **Cloud Firestore** database.
3. Download your `google-services.json` into `app/google-services.json` (see `app/google-services.json.example` for reference — `app/google-services.json` is gitignored).
4. Set `firestore_database_id` in `app/src/main/res/values/firebase_applet_config.xml` (and `firebase.json` if deploying rules via CLI) to match your Firestore database ID (use `(default)` for the standard database).
5. Deploy `firestore.rules` to your Firestore database.

### 3. Firestore Security Rules Tests
With the Firebase Firestore Emulator running on `127.0.0.1:8085`:

```bash
npm install
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" npm run test:rules
```

## Contributing, Rules, & Security

- Follow `rule.md` for all changes (human-approved requirements, ambiguity stops, financial audit preservation, formula protection, non-destructive Room migrations, and reporting requirements).
- See `walkthrough.md` for the security audit summary and release-hardening notes.
