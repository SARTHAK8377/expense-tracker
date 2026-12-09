# System Architecture: Expense Tracker

Package `com.upitracker.app`. Kotlin + Compose + Room, no DI framework, no network.
Build: AGP 9.4.1 (built-in Kotlin), Kotlin 2.4.21, KSP 2.3.12, Gradle 9.8.2, compileSdk 37, minSdk 26.

## Data flow
```
SmsReceiver (live) ─┐
InboxScanner ───────┼─► IngestPipeline.ingestSms ─► BankSmsParser ─┐
PaymentNotificationListener ─► NotificationParser ─────────────────┼─► IngestPipeline.ingest
                                                                   │     ├ dedupe (Deduplicator, by reference or SMS-vs-notification within 5 min)
                                                                   │     ├ Categorizer (rules → MerchantDirectory → keywords → Misc + needsReview)
                                                                   │     ├ Room insert (unique sourceKey)
                                                                   │     └ TagNotifier.promptForTag (live sources only, needsReview only)
TagActionReceiver (notification buttons / reply) ─► TransactionRepository.tag / addNote
```

## Where to change things
| Task | File |
|---|---|
| New bank / sender ID | `parse/Banks.kt` (add sender codes); add a sample SMS test in `BankSmsParserTest` |
| SMS format not parsed | `parse/BankSmsParser.kt`: payee patterns are ordered, most specific first; `IGNORE` for non-transaction SMS |
| New payment app | `parse/NotificationParser.PAYMENT_APPS` |
| Merchant → category | `categorize/MerchantDirectory.kt` (`merchants` = brands, `keywords` = shop-name words, `noteKeywords` = note text) |
| Person vs merchant | `categorize/PayeeClassifier.kt` |
| Default categories | `categorize/Categories.kt` (seeded once into Room on first launch) |
| Remembered payees | `RuleEntity`; key = `vpa:<upi id>` or `name:<normalized name>` (`Categorizer.payeeKey`) |

## Conventions
- Money is `Long` paise everywhere; format only in UI via `ui/Format.kt`.
- Debit/credit stored as `TxnType.name`; credits get category `Money In` and never count as spending.
- `sourceKey`: `sms:` + sha1(normalized sender | body); `notif:` + sha1(pkg | when | title | text). Rescans are idempotent.
- Inbox scans never post notifications; those payments wait in To Review.
- Room schema exported to `app/schemas/`. Bump `AppDatabase.version` and add a migration for any entity change.

## On-device AI (Phase 2)
LiteRT-LM `0.19.0` (`com.google.ai.edge.litertlm`), CPU backend, any `.litertlm` model.
```
IngestPipeline: needsReview && payee != PERSON && ModelManager.isReady()
   └─► AiCategorizeWorker.enqueue(promptIfUnsure = id)      (instead of posting the tag prompt)
         └─► LlmCategorizer.withModel { categorizeNote / categorizePayee }   engine loaded per batch, then closed
               ├ category → TransactionRepository.applyAiCategory  (categorySource = AI, shown with 🤖)
               └ null     → markAiChecked + TagNotifier.promptForTag
TagActionReceiver: note not matched by keywords → AiCategorizeWorker.enqueue()
```
| Task | File |
|---|---|
| Change downloadable model | `llm/ModelManager.QWEN_2_5_1_5B` (URL, size, file name) |
| Prompt wording / reply matching | `llm/LlmPrompt.kt` (pure Kotlin, tested in `LlmPromptTest`) |
| Which payments the model sees | `TransactionDao.aiPending` |
- Model file lives in `getExternalFilesDir("models")`; download via system DownloadManager (Settings polls `refresh()` every second while downloading).
- `INTERNET` permission exists only for that download.
- Payees go through two model questions (`LlmPrompt`): "Person or Business?" first, a category only for businesses. Both carry worked examples as `initialMessages`. Never let the model categorize a bare person name: v1 did and tagged first names as "Bills & Recharge".
- Bump `ExpenseApp.AI_PROMPT_VERSION` when the prompt changes materially: on next launch old AI guesses go back to review and get redone.
- Every launch re-runs `TransactionRepository.recategorizePending()` so rule improvements also sort older waiting payments.
- ICICI SMS give no UPI ID and cut names at 15 chars: `KeywordMatcher.truncatedTail` / `PayeeClassifier` treat the last word of a 14–16 char name as a prefix ("SWEE" → sweets). Shop keywords apply even to person-looking names, so keep common names/surnames out of `MerchantDirectory.keywords`.
- Review swipe-right suggestion = most common category you chose for person payments at half-to-double the amount (`suggestFromHistory`).
- DB v2 (`MIGRATION_1_2`) added `categorySource` and `aiChecked`.

## UI ("Midnight neon", Phase 3)
- Theme: `ui/theme/Theme.kt` (`AppColors`, read with `Neon.colors`; Material scheme derived from it, dynamic colour off), `Type.kt` (Space Grotesk + Inter, bundled variable fonts, OFL in `/licenses`), `Motion.kt` (springs, `rememberHaptics()`, `Modifier.squishClickable`). Theme mode (Midnight/Light/Auto) lives in `AppSettings`.
- Shell: `ui/AppRoot.kt`: `SharedTransitionLayout` around the `NavHost` (`LocalSharedScope` / `LocalNavAnimScope`), content is a Haze source; `GlassNavBar` floats on top and blurs it. Screens pad with `screenPadding()` to clear the status bar and the floating bar.
- Routes: `home`, `payments`, `review`, `settings` (tabs), `payment/{id}`, `category/{name}` (URL-encoded).
- Shared keys: `txn-<id>` (row ↔ detail container), `avatar-<id>`, `cat-<name>` (bubble ↔ category screen). Use `Modifier.sharedContainer(key)` / `sharedPiece(key)`.
- Reusable pieces in `ui/components/`: `Odometer`, `PeriodSwitch`, `CategoryBubbles`, `PulseChart`, `TransactionRow` (+ `SwipeToAct`), `NeonCard`, `CategoryTile`, `MerchantAvatar`.
- To Review is a card deck (`ui/review/ReviewScreen.kt`): drag onto a tile, swipe right = most-used category, left = later; undo through `TransactionRepository.tagWithUndo/undo`.

## Budgets, recurring payments, money coach (Phase 4, DB v4)
- **Budget month:** `BudgetPeriod` (start day in `AppSettings.budgetStartDay`, 1–28, default 1). Key "2026-11" = month the period starts in.
- **Budget data:** `budget_plan` is versioned by effective month (past months keep their budget; `BudgetRepository.planFor`), `category_budget` is current only, `budget_adjustment` = past-month +/− applied to one target month (total only), `budget_exclusion` = "always exclude" payees. `transactions.excludeFromBudget` excludes one payment (still in spending totals).
- **Maths is pure Kotlin and tested:** `BudgetCalculator` (lines, Everything else = total − category budgets, safe to spend = (budget + adjustment − spent − upcoming recurring) ÷ days left, pace forecast), `RecurringDetector` (same payee, 26–35 or 6–8 day gaps, ±15 % amount, ≥3 payments or ≥2 for subscriptions), `Insights` (coach tips with exact numbers).
- **AI and the coach:** the model only rewords a finished tip (`CoachRepository.rewordTips`, run by `DailyCheckWorker`); `CoachText.accept` keeps a rewording only if its numbers equal the template's. Rewordings and dismissals live in `coach_tip`.
- **State:** `PlanningEngine.observe()` builds `PlanningState` (Budget tab + Home chip/coach card) from DAO flows.
- **Side effects:** `PlanningHooks.onNewPayment` (from `IngestPipeline` for live payments and from cash entries): recurring refresh/matching + budget alerts (80/100 %, once per line per month via `AppSettings` flags). `DailyCheckWorker` (~9 AM): reminders, missed nudges, recurring detection, budget alerts, monthly review notice, tip rewording.
- **Cash entries:** `TxnSource.CASH`, never deduplicated, deletable from the detail screen.

## Conventions from the code review (Oct 2026)
- **Dates:** screens that live long (Home, `PlanningEngine`) get "today" from `todayFlow()` (ui/Format.kt), never a `LocalDate.now()` captured once.
- **Threads:** view-model `combine` work and `PlanningEngine.observe()` use `flowOn(Dispatchers.Default)`; `InboxScanner.scan` runs on IO.
- **Budget suggestion:** one calculation, `BudgetCalculator.suggest` (finished months with data only), used by the editor hint and the monthly review.
- **Start-day change:** go through `BudgetRepository.setStartDay`, which moves this month's plan and adjustments if the month key changes.
- **Past-month adjustments:** a source month can be applied to one target month only (`PlanningEngine` hides it elsewhere).
- **AI worker:** returns early when nothing is pending; saves each result as it goes; inbox scans queue one pass (`IngestPipeline.afterScan`), not one per payment.
- **Duplicate merge:** `TransactionDao.fillGaps` (COALESCE, never a whole-row write), then re-sorts a still-pending payment with the merged payee.
- **Keywords:** generic shop words match whole words only (`KeywordMatcher(glued = false)`); brands may be glued but must start a word; cut-off tails need 4+ letters.
- **Navigation:** `AppRoot.settled()` ignores taps while a screen change is animating.

## Accurate numbers + auto-sort (Phase 5, DB v5)
- **Not spending:** `transactions.flow` = `CARD_BILL` / `SELF` / `REFUND` (`FlowKind`). Detection rules are pure in
  `ingest/MoneyFlow.kt`; `ingest/FlowTagger.kt` applies them on ingest (after insert, inside the pipeline lock) and once
  over history (`backfillOnce`, flag `flows-backfill:v1`). "This is spending" → `FlowTagger.countAsSpending`
  (card bills remember the payee via flag `spending:<payeeKey>`). Own-transfer halves and refunds use `linkedId`.
- **One spending number:** `TransactionEntity.spendPaise` (+purchase, −refund, 0 otherwise). Every total uses it;
  never sum `amountPaise` of debits directly. DAO `spendingSince`/`observeSpendingSince` returns purchases + refunds.
- **Budget-counted vs total:** budget = `spendPaise` of payments without `excludeFromBudget` (`toSpends`).
  Payments tab shows both and a "left out" sheet; the review card shows both.
- **Suggestion:** `BudgetCalculator.suggest` = min(median month, last month + 10%), one-offs (≥3× category median and
  ≥ ₹2,000) removed, rounded up to ₹500; same per category; `basis` + `months` drive the editor/review text.
- **Auto-sort:** `llm/AutoSortRules.kt` (pure) + `llm/AutoSortWorker.kt` (unique work "auto-sort"). Writes
  `categorySource = AUTO` (undo: `TransactionDao.undoAutoSort`), `reviewNote` UNUSUAL/UNSURE on what it leaves.
  Never touches future payments.

## Security and robustness conventions (review of 12 Nov 2026)
- **Trusted senders:** `ParsedTransaction.trustedSender` = SMS from a known bank sender ID (or a payment app). Untrusted
  SMS are stored but never prompt, alert or get flow-tagged. Promotional `-P` senders are rejected in the parser.
- **Parser rule groups:** `IGNORE` (never a payment), `NOTICES` (ignored unless money actually moved), `FAILED` (ignored
  unless it's a reversal). Debit/credit falls back to "Dr"/"Cr". Reference matches only within ±3 days.
- **Refunds follow purchases:** SQLite trigger `refunds_follow_purchase` (created in `AppDatabase` onOpen callback).
- **Card bills:** `MoneyFlow.isCardBill` + pairing of bank debit ↔ card-company credit (`canBeBillDebit`, 3-day window,
  `linkedId`). The merge path re-runs `FlowTagger.tag` with both copies' text.
- **AI model:** pinned URL + SHA-256 (`DownloadableModel.sha256`, state `ModelState.Verifying`); all engine work on the
  single "on-device-ai" thread in `LlmCategorizer`; `ModelManager.isReadyCached()` for UI code.
- **Notifications:** `VISIBILITY_PRIVATE` with a public version; actions `setAuthenticationRequired(true)`;
  `TagActionReceiver` accepts a category only from `tag:` actions and only if it exists.
- **Shared state:** `AppContainer.planningState` is the one `PlanningEngine` flow for Home and Budget.

## Beta: app lock, your data, release builds (1.0-beta1)
- **App lock:** `AppSettings.appLock`; `ui/AppLock.kt` wraps androidx.biometric with `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`
  (fingerprint/face or the phone's PIN/pattern/password). `MainActivity` is a `FragmentActivity`; it shows `LockScreen`
  instead of `AppRoot` on start and after 30 s+ in the background; hides the recents thumbnail (API 33+). If the phone's
  screen lock is removed later, unlocking turns the app lock off rather than locking the person out.
- **Your data:** `data/YourData.kt` — CSV export (UTF-8 BOM, formula-injection-safe cells) via the system file picker;
  "Delete all my data" clears Room + the `app`/`planning_flags`/`inbox_scan` prefs, then restarts (AI model kept).
- **Release:** `keystore.properties` (git-ignored) holds the signing key details; without it, release builds fall back to the
  debug key for local use only. R8 keeps LiteRT-LM (`proguard-rules.pro`). Version in `app/build.gradle.kts`.
  Tester instructions: `TESTER_GUIDE.md`.

## Smarter without the AI, smaller AI (1.0-beta3, DB v6)
- **Auto-sort** never guesses from the amount: only payees you've sorted before, or shops the AI places (never
  Personal Transfers / Miscellaneous for a shop). It runs without the model too (history only).
- **Learned payees:** `TransactionRepository.learn` — sorting a payee the same way twice (never differently) creates a
  rule with `rules.learned = 1`; a different choice later deletes a learned rule. Undo covers it.
- **UPI ID hints:** gateway/QR prefixes and business-only handles (`okbiz*`) → merchant; shop words in the UPI ID's
  local part count for both kind and category.
- **Models:** default download `ModelManager.QWEN3_0_6B` (614 MB, pinned + SHA-256); Qwen 2.5 1.5B stays as the larger
  option. Qwen3 gets "/no_think" and its `<think>` block is stripped (`LlmCategorizer`, `ModelManager.needsNoThink`).

## Events and the phone calendar (1.0-beta4, DB v7)
- **Tables:** `event` (LIVE you start/stop, MANUAL from days or picked payments, CALENDAR from the phone, YEARLY from
  `yearly_date`), `transactions.eventId` + `eventPinned`. One event per payment.
- **Pinned vs. filed:** anything the user does (live event, add, remove) sets `eventPinned = 1` and sync never moves
  it; "Remove" is `eventId = NULL, eventPinned = 1`. Calendar/yearly filing is unpinned and redone by `EventRepository.sync()`.
- **Matching** is pure (`EventMatcher.pick`): calendar/yearly only, not hidden; timed beats all-day, then shortest;
  a timed event also takes payments up to 1 h after it ends. All-day instances are UTC midnight → local date (`utcDay`).
- **Sync** runs at the daily startup sweep, in `DailyCheckWorker`, when Events opens and when calendar settings change.
  Keys: `cal:<eventId>:<begin>`, `yearly:<id>:<year>`. A failed calendar read (null) never deletes calendar events;
  turning the calendar off does. Deleting a synced event hides it (`hidden = 1`) so it doesn't come back.
- **New payments:** `PlanningHooks.onNewPayment` → `EventRepository.fileNew` (live event if running, else calendar).
- **Refunds follow their purchase's event** (trigger `refunds_follow_purchase_v2`, and `linkRefund`).
- **Budget:** `toSpends(eventsOut)` / `countsTowardBudget(eventsOut)` leave out events with `countsTowardBudget = 0`;
  used by `PlanningEngine`, `BudgetRepository.currentStatus` and the Payments budget line.
- **UI:** `ui/events` (Events list, one event, sheets). Payments folds an event's payments into one row (not while
  filtering by category or selecting); `☑ Select` → Add to event / Take out. Home shows the live event.
- **Calendar access** is optional (`READ_CALENDAR`, read only, `PhoneCalendar`). Users never see calendar names or
  accounts: Settings → Phone calendar has one switch per `PhoneCalendar.Kind` (HOLIDAYS, BIRTHDAYS on by default; PLANS
  off), stored in `AppSettings.calendarKinds`. The kind is per event (`PhoneCalendar.kindOf`): holiday calendar →
  HOLIDAYS; else a title with "birthday"/"bday" → BIRTHDAYS (Google keeps contacts' birthdays in the main calendar, not
  a "Birthdays" one); else PLANS. `idsFor` uses visible calendars only, and `PhoneCalendar.dedupe` merges
  the same event from duplicate calendars (several "Holidays in India" across Google accounts).

## Home budget switch, Payments redesign, full table (1.0-beta8)
- **Home All | Budget pill** (`AllBudgetPill` in the hero): `AppSettings.homeBudgetOnly`; when on, Home stats filter with
  `countsTowardBudget(eventsOut)` (same rule as the Budget tab). "Recent" always shows everything.
- **Payments:** the month row only switches months; each pager page's `MonthList` starts with `MonthSummaryCard`
  (total, budget line, `DailyBars` → jump to day via `dayIndex`, `CategoryBar` + legend chips = the category filter,
  Select / Full table). Day groups are drawn as one rounded card (`containerColor` on `TransactionRow`/`EventFolderRow`).
  Numbers come from pure `MonthSummaryData.of`.
- **Payments has its own All | Budget pill** (`AppSettings.paymentsBudgetOnly`, the shared `AllBudgetPill`) on the
  summary card: the page's list, bars and shares use `countsTowardBudget(eventsOut)`; "what's left out" still comes
  from every payment.
- **Full table:** `PaymentsTableScreen`, route `payments/table/{yyyy-MM}/{budgetOnly}`; rows from pure
  `PaymentsTable.rows(filter, sort, eventsOut)`, with a BUDGET filter (opened from the Budget view, it starts there).

## Install on a phone
Install over USB with Android Studio (Run ▶) or `adb install`. Installing the APK from a browser or file manager may be blocked by Play Protect, because the app reads SMS and notifications.
