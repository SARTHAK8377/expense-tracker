# Expense Tracker

An Android app that turns your bank SMS and UPI payment notifications into a clean, categorized picture of where
your money goes, with budgets, recurring-payment detection and spending insights.

**Everything runs on the phone.** There is no server and no account, and nothing is uploaded.

## What it does

- **Automatic capture:** reads bank SMS (live and the last 90 days) and Google Pay, PhonePe and Paytm
  notifications, and parses them into transactions with amount, payee, UPI ID, account and date.
- **De-duplication:** the same payment seen as both an SMS and a notification is merged, matched by reference
  number or by amount within a 5-minute window. Rescans are idempotent.
- **Money flow:** credit-card bill payments, transfers between your own accounts, refunds and reversals are
  recognised and kept out of spending.
- **Categorization pipeline:**
  1. Rules learned from your past choices
  2. A merchant directory (brands, shop-name keywords, payment notes)
  3. A person-or-business classifier
  4. An **on-device LLM** (Qwen 2.5 1.5B via LiteRT-LM) for payments that are still unclear, asked first
     whether the payee is a person or a business
  5. Anything left goes to a swipeable **To Review** deck
- **Budgets:** monthly and per-category budgets, a custom budget start day, pace forecasts, "safe to spend per
  day", and alerts at 80% and 100%.
- **Recurring payments:** detects subscriptions and bills from regular gaps between payments (weekly or monthly)
  and stable amounts (within ±15%).
- **Money coach:** insights with exact numbers. The LLM may only reword a tip, and a rewording is kept only if
  its numbers match the original.
- **Also:** cash entries, events (trips, parties) linked to your phone calendar, app lock, and CSV export.

## Tech stack

Kotlin · Jetpack Compose (Material 3) · Room (SQLite) · WorkManager · LiteRT-LM (on-device LLM) ·
JUnit

## Project structure

```
app/src/main/java/com/upitracker/app/
  parse/       bank SMS and payment-notification parsers
  ingest/      ingest pipeline, de-duplication, money-flow tagging
  categorize/  rules, merchant directory, keyword matcher, payee classifier
  llm/         on-device model download, prompts and background categorization
  budget/      budget periods and calculations
  recurring/   recurring-payment detection
  coach/       insights
  planning/    budget and reminder engine, daily check
  data/        Room entities, DAOs, repositories
  ui/          Compose screens and components
```

The core logic (parsing, de-duplication, categorization, budgets, recurring detection, insights and prompts) is
plain Kotlin covered by unit tests in `app/src/test`. See [system_architecture.md](system_architecture.md) for
the data flow and design notes.

## Build

Open in Android Studio (or use the Gradle wrapper). The app supports Android 8.0 (API 26) and newer.

```bash
./gradlew assembleDebug      # debug APK
./gradlew testDebugUnitTest  # unit tests
```

Release builds read signing details from a local `keystore.properties`, which is not in this repository.

## Author

Sarthak Singhal · [github.com/SARTHAK8377](https://github.com/SARTHAK8377)
