# Implementation Plan — UPI Expense Tracker (Android)

Personal Android app that reads bank debit SMS (plus payment-app notifications as backup),
records every payment on-device, categorizes it, and shows daily / weekly / monthly spend.
Installed by side-loading the APK (no Play Store), so SMS permissions are unrestricted. Cost: ₹0.

## Environment (verified on this laptop)
- Android Studio 2026.2 with bundled JDK 25 (`jbr`)
- Android SDK: platform `android-37`, build-tools `36.0.0`
- Gradle 9.8.2 already cached → used for the Gradle wrapper
- AGP / Kotlin / Compose versions: pick the ones already in the local Gradle cache that match Gradle 9.8.2, so the first build needs minimal downloads

## Tech stack
| Concern | Choice |
|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3 |
| Storage | Room (SQLite), all on-device |
| Background | Manifest `BroadcastReceiver` for `SMS_RECEIVED` + `NotificationListenerService` |
| Charts | Hand-drawn Compose `Canvas` bars/donut (no extra library) |
| DI | Manual (single `AppContainer`), no Hilt — keeps build simple |
| Tests | JUnit for parsers + categorizer (pure Kotlin, no device needed) |

minSdk 26 (Android 8.0), targetSdk / compileSdk 37.

## Architecture
```
 SMS_RECEIVED ──► SmsReceiver ─┐
 Inbox scan (on app open) ─────┼─► BankSmsParser ─► Deduplicator ─► Categorizer ─► Room (transactions)
 Payment-app notification ─► NotificationListener ─┘                       │
                                                                           ├─► "What was this for?" notification (quick-tag)
                                                                           └─► UI: Dashboard · Transactions · To Review · Settings
```

### 1. SMS parsing (general, multi-bank)
- `BankSmsParser` = ordered list of **bank-specific parsers** + a **generic fallback parser**.
- Sender-ID matching (`XX-SBIUPI`, `AD-HDFCBK`, `JM-ICICIT`, …) picks the bank parser; the generic parser handles any bank not listed (keywords: debited / sent / paid / spent, `Rs`/`INR`/`₹` amount, `to VPA` / `to <name>`, UPI ref no).
- First batch of banks: **SBI, HDFC, ICICI, Axis, Kotak, PNB, Bank of Baroda, Canara, Union Bank, IndusInd, IDFC First, Yes Bank**.
- Extracted fields: amount, direction (debit / credit), payee name, payee VPA, account last-4, UPI ref no, timestamp, bank.
- Ignored: OTPs, promotional SMS, failed / declined transactions, balance-only alerts, mandate/autopay setup messages.
- Credits (refunds, cashback, received money) are stored but excluded from "spend".

### 2. Notification listener (backup source)
- Listens to Paytm, GPay, PhonePe, BHIM, Amazon Pay, CRED, and bank apps.
- Parses "Paid ₹X to Y" style notifications.
- **Dedup**: same amount within ±3 min and matching payee/ref → merged with the SMS record (SMS wins).

### 3. Categorization pipeline (first match wins)
1. **Your rules**: payee VPA / name you tagged before with "Always use this for this person".
2. **Built-in merchant list**: ~150 common Indian merchants → category (Swiggy, Zomato → Food; Uber, Ola, Rapido, IRCTC → Travel; Blinkit, Zepto, BigBasket → Groceries; Jio, Airtel → Bills; …).
3. **Keyword rules** on the payee name (Medical / Pharmacy → Health, Petrol / Fuels → Fuel, …).
4. **Local LLM (optional, Phase 2)**: only for leftovers; see below.
5. Otherwise → **Miscellaneous**, and the payment goes to **To Review**.

**Person vs merchant detection**: phone-number VPAs (`98xxxxxx10@ybl`), personal-name patterns → *Person*; `paytmqr…`, `q123@ybl`, business words (Enterprises, Store, Pvt Ltd) → *Merchant*. Payments to people always land in To Review unless a rule exists for that person.

Default categories (editable): Food, Groceries, Shopping, Travel, Fuel, Bills & Recharge, Rent, Health, Entertainment, Education, Transfers to People, Miscellaneous.

### 4. Quick-tag notification
- After a payment lands in To Review, post: "₹250 paid to Ramesh Kumar — what was this for?" with up to 3 category action buttons + an inline **reply text box** for a note.
- If the app's own notifications are off, nothing is lost; it all waits in To Review.

### 5. Screens
- **Dashboard**: today / this week / this month totals, category donut, daily bar chart for the month, "N to review" badge.
- **Transactions**: list grouped by date; filter by category / period; tap to edit category + note.
- **To Review**: cards with chips + note field, "Always use this for this person" toggle, multi-select bulk tag.
- **Settings**: permissions status (SMS, notification access, post notifications), categories editor, rescan inbox (last 90 days), rules list.
- **Onboarding**: explains and requests permissions; then runs the first inbox scan.

### 6. Local LLM (Phase 2, optional download, not in first build)
- **Gemma 3 1B** (int4, ~500 MB) via MediaPipe LLM Inference / LiteRT, downloaded only if enabled in Settings.
- Used for unknown merchant names and turning free-text notes into categories; never for payments to people.
- Kept out of Phase 1 so the base APK stays ~10 MB and the core flow is solid first.

### 6a. Phase 2 detail (on-device AI), researched 2026-10-30
- **Runtime**: Google LiteRT-LM, `com.google.ai.edge.litertlm:litertlm-android:0.19.0` (latest on Google Maven). Runs `.litertlm` models on CPU (GPU optional).
- **Model options** (from Google's `litert-community` on Hugging Face):
  | Model | File | Size | Download |
  |---|---|---|---|
  | Qwen 2.5 1.5B Instruct | `…_multi-prefill-seq_q8_ekv4096.litertlm` | 1.6 GB | Ungated, Apache-2.0, direct URL |
  | Gemma 3 1B IT | `Gemma3-1B-IT_…litertlm` | ~585 MB | **Gated**: free HF login + accept Gemma licence |
- **Getting the model**: in-app download through Android's DownloadManager (system notification, resumes, survives app close) and/or **Import model file** (any `.litertlm` picked from phone storage).
- **When it runs**: never inside the SMS receiver. A payment saves instantly as now; if it's an unknown **merchant** (never a person), a WorkManager job asks the model. If the model picks a category, the payment is marked 🤖 *AI guess* (still editable). If not, the "What was this for?" prompt is posted as before.
- **Notes**: if a note ("for Diwali diyas") doesn't match the keyword list, the model categorizes the note too.
- **Prompt**: list of your category names + payee name + UPI ID (+ note). The model must answer with one category name or `Unknown`; the reply is matched strictly against the list, so odd output falls back to To Review.
- **Memory**: engine loaded per batch and closed right after, so ~1.5 GB of RAM is not held in the background.
- **DB**: version 2 migration adds `categorySource` (RULE / MERCHANT / KEYWORD / AI / USER / NONE) and `aiChecked`.

Phase 2 files:
```
[MODIFY] gradle/libs.versions.toml, app/build.gradle.kts   + litertlm-android 0.19.0, work-runtime-ktx 2.12.0
[MODIFY] AndroidManifest.xml          + INTERNET (only if in-app download is chosen), GPU native-lib entries
[NEW]    llm/ModelManager.kt          model state, DownloadManager download, file import, delete
[NEW]    llm/LlmCategorizer.kt        LiteRT-LM engine, prompt, strict reply matching
[NEW]    llm/AiCategorizeWorker.kt    batch job over unchecked merchant payments; posts tag prompt if still unknown
[MODIFY] data/Entities.kt, Daos.kt, AppDatabase.kt (v2 migration), TransactionRepository.kt
[MODIFY] ingest/IngestPipeline.kt     defer prompt to worker when AI is ready
[MODIFY] ui/settings/SettingsScreen.kt  "Smart categorization" section
[MODIFY] ui/components/Common.kt      🤖 AI-guess marker
[NEW]    test/.../LlmReplyParserTest.kt
```

### 6b. Phase 3: UI redesign (proposed 2026-10-30)
Goal: feel like a premium fintech app (CRED / Jupiter / Fold class), not a stock Material list app.
Skills used: `compose-animations`, `mobile-android-design`, `edge-to-edge` (installed in `.claude/skills`).

**Look**
- Own colour system instead of the phone's wallpaper colours (dynamic colour off): direction picked below.
- Bundled display font (Space Grotesk for numbers/headlines, Inter for body; both OFL) instead of Roboto.
- Merchant avatars: gradient monogram circles, colour from category.
- Floating **glass navigation pill** (real background blur with Haze 2.0.1 on Android 12+), content scrolls underneath.

**Signature interactions**
1. **Home hero**: giant spend number that **rolls like an odometer** when you switch **Today / Week / Month** on a sliding pill switch; background glow shifts with pace vs last month ("₹2,340 less than this time last month").
2. **Category bubbles**: categories as floating circles sized by spend (gentle idle motion). Tap one and it **expands into the category screen** (shared-element transition) with that category's payments and trend.
3. **Spending pulse**: daily bars you can **scrub with your finger**; a tooltip follows with that day's total, with haptic ticks.
4. **Review as a card stack**: To Review becomes swipeable cards. Swipe right = accept the suggested category, swipe left = skip, or **drag the card onto a category tile**; cards fly off with spring physics, haptic thump, and Undo.
5. **Payments**: swipe left/right to change month (pager), search bar that expands from an icon, sticky day headers, staggered entrance, swipe a row to recategorize. Tapping a row **morphs into a full-screen detail** (shared element), not a bottom sheet.
6. **Everywhere**: press-to-squish cards (spring scale), haptics on key actions, animated empty states, shimmer while loading, edge-to-edge with status-bar scrim.
7. **Onboarding**: full-screen swipeable intro (3 pages) with animated shapes, then permission cards that tick themselves off.

**Unchanged**: parsing, database, AI, notifications, data.

**Files**
```
[MODIFY] gradle/libs.versions.toml, app/build.gradle.kts   + haze 2.0.1
[NEW]    res/font/  space_grotesk_*.ttf, inter_*.ttf
[REWRITE] ui/theme/Theme.kt (+ Type.kt, Motion.kt: springs, haptics, press-scale modifier)
[NEW]    ui/components/  GlassNavBar, Odometer, CategoryBubbles, PulseChart, MerchantAvatar, SwipeCardStack, PeriodSwitch
[REWRITE] ui/AppRoot.kt (SharedTransitionLayout + nav transitions), ui/home/, ui/transactions/, ui/review/, ui/OnboardingScreen.kt
[NEW]    ui/category/CategoryScreen.kt, ui/detail/PaymentDetailScreen.kt
[RESTYLE] ui/settings/ (grouped glass cards)
```

### 6c. Phase 4: Budgets, recurring payments, money coach (agreed 2026-10-30)

**Budget period**
- A budget month runs from a start day (default **1st**, editable 1–28 in budget settings) to the day before it next month.

**Budget page** (new **Budget** tab in the floating nav; 5 tabs total)
- **Total monthly budget**, plus optional **category budgets**: "Set category budgets" opens the category tiles; pick one or more, enter an amount for each. **Everything else** = total − sum of category budgets, recomputed live. If category budgets exceed the total, show a warning with "Raise total to ₹X".
- **Ring** for total spent vs budget; a bar per category budget and one for Everything else; amber at 80 %, red past 100 %.
- **Safe to spend today** = (budget + this month's adjustment − spent − upcoming recurring still due this month) ÷ days left.
- **Pace forecast**: spent so far ÷ days elapsed × days in the month, with the over/under amount.
- **Past months** (optional, **total budget only**): under the budget editor, the last 3 completed months each show their result (budget − spent): **+₹5,000** unspent → *Add to this month*, **−₹2,000** overspent → *Subtract from this month*. Each can be applied or removed for the current month only; nothing carries over automatically. Hidden for months without a budget.
- **Alerts**: one notification per budget (total, each category, Everything else) at 80 % and at 100 %, once per month each.
- Budgets are optional: with no budget set, the page invites you to set one and the rest of the app is unchanged.

**What counts**
- Every debit counts, **including Personal Transfers and Investments**, unless excluded.
- **Exclude from budget** switch on the payment detail screen, with an **"Always exclude payments to <payee>"** tick. Excluded payments still count in spending totals and charts, just not in budgets, and show a small ⊘ mark in lists.

**Recurring payments**
- **Detection** (runs after each new payment and daily): same payee; ≥ 3 payments (≥ 2 for known subscriptions such as Netflix, Spotify, Jio, Airtel, rent apps); gaps of 26–35 days (monthly, paid around the same date ±5 days) or 6–8 days (weekly); amounts within ±15 % of the typical amount.
- **Suggestion** as a card on the Budget page and a notification: "You pay RAMESH KUMAR ~₹8,000 around the 5th every month. Rent? **Remind me** / **Not recurring**."
- **Confirmed recurring payments**:
  - **Upcoming** list on the Budget page (paid ✓ / due), reserved out of Safe to spend.
  - **Reminder** 1 day before (changeable: same day, 1, 2 or 3 days).
  - **Missed nudge** if 2 days past due with no matching payment.
  - A payment from that payee within the due window marks it paid and moves it to the next due date.

**Money coach: the 7 steps**
1. **Track**: existing SMS + notification capture, plus **cash entries** (a "+ Cash" button on Payments).
2. **Categorise**: existing rules, AI suggestions and To Review.
3. **Analyse**: trend vs last month per category, **top merchants** (orders, total, average), pace forecast, and **unusual payments** shown as coach cards (no push alerts): much larger than usual for the category, or the same amount to the same payee twice within 10 minutes.
4. **Budget**: the Budget page above.
5. **Find savings**: tips worked out in code with exact numbers, for example frequent food delivery (savings from cooking a third of those nights), many small quick-commerce orders (batching saves fees), overlapping subscriptions with their yearly cost, many small payments adding up, late-night spending, unspent budget to move to a goal.
6. **Goals**: savings goals (name, emoji, target, optional date) with progress and "₹X a month to get there"; money added manually or from unspent budget.
7. **Review and adjust**: on each new budget month, a **monthly review** card: last month's spend vs budget, biggest changes, savings found, and a suggested budget for next month (category budgets from the 3-month average, rounded to ₹500) with **Apply** / **Move unspent to a goal**.
- **AI's role**: the code produces every tip with exact numbers; the on-device model (if installed) only rewrites a tip into friendly wording. Its text is used only if every number from the facts appears unchanged; otherwise the plain template is shown. Without the model everything still works.
- Coach tips appear as a card on Home and in a **Coach** section on the Budget page; each can be dismissed.

**Data (Room v4)**
```
[MODIFY] transactions + excludeFromBudget (default 0)
[NEW]    budget_plan(effectiveMonth PK, totalPaise)          total budget, versioned so past months keep their own budget
[NEW]    category_budget(category PK, amountPaise)
[NEW]    budget_adjustment(targetMonth, sourceMonth, amountPaise)  past-month adds/subtracts
[NEW]    budget_exclusion(payeeKey PK, label)                  "always exclude" payees
[NEW]    recurring(id, payeeKey, label, category, amountPaise, cadence, anchorDay, status, nextDue, remindDaysBefore, lastPaidAt)
[NEW]    goal(id, name, emoji, targetPaise, savedPaise, deadline)
[NEW]    coach_tip(key PK, text, createdAt, dismissed)
[NEW]    cash entries are ordinary transactions with source = CASH
```

**Code**
```
[NEW]    budget/BudgetPeriod.kt, BudgetCalculator.kt (pure Kotlin)   period maths, spent/remaining/safe-to-spend/pace
[NEW]    recurring/RecurringDetector.kt (pure Kotlin)              pattern detection + due-window matching
[NEW]    coach/Insights.kt (pure Kotlin), CoachWriter.kt (LLM rewrite + number check)
[NEW]    work/DailyCheckWorker.kt                                  reminders, missed nudges, detection, monthly review, tips (daily ~9 AM)
[NEW]    notify/BudgetNotifier.kt                                  budget, recurring and review notifications (own channels)
[NEW]    ui/budget/BudgetScreen.kt, BudgetEditorSheet.kt, GoalsSection.kt, CoachCard.kt, MonthlyReviewCard.kt
[MODIFY] IngestPipeline (apply always-exclude, budget alerts, recurring match), PaymentDetailScreen (exclude switch),
         TransactionRow (⊘ mark), TransactionsScreen (+ Cash), HomeScreen (coach card, budget chip), AppRoot (Budget tab)
[NEW]    tests: BudgetPeriodTest, BudgetCalculatorTest, RecurringDetectorTest, InsightsTest, CoachWriterTest
```

### 6d. Phase 5: Accurate numbers + better budget suggestion (proposed 2026-11-01)

**Why the numbers disagreed.** October showed ₹52,771 on Payments but "You spent ₹22k" on the review.
Payments counts every debit; the budget and review count only debits not marked "not in budget"
(about ₹30k of October is marked). The ₹47k suggestion averaged Aug–Oct, and the earlier months still
contain money that isn't spending: credit card bill payments (the card purchases were already counted),
transfers between your own accounts, and one-off big payments.

**1. Money that moves but isn't spending** (new column `transactions.flow`, DB v5)
- `CARD_BILL`: paying a credit card bill from a bank account. Detected from the SMS/payee: "credit card",
  "card bill", "cc payment", "towards your card", CRED / cred.club, BBPS card-bill wording. The card
  purchases themselves stay counted. The card company's "payment received" credit is tagged too, so it
  doesn't look like income.
- `SELF`: money between your own accounts. A debit from one of your accounts and a credit of the same
  amount into a different account of yours (both accounts seen in your bank SMS) within 10 minutes;
  both halves are tagged.
- `REFUND`: a credit with refund/reversal wording, matched to an earlier purchase from the same payee
  (or a failed-payment reversal of the same amount) within 60 days. Stored as `linkedId` on the refund.
  The refund is subtracted from spending in the purchase's category, in the month the refund arrives.
- Tagged payments: never go to To Review, never get AI prompts, are left out of every spending total
  (Home, Payments, Category, Budget, coach, recurring detection). They stay visible in lists with a
  small "↔ card bill" / "↔ own transfer" / "↩ refund of …" label, and the detail screen has a switch
  "This is spending" to undo a wrong guess (remembered for that payee).
- Existing history is checked once after the update (backfill), not just new payments.

**2. "Counts toward budget" total** (Payments tab, under the month total)
- One line: "₹22,140 counts toward your budget · ₹30,631 left out" — tap to see what's left out
  (excluded payments, card bills, own transfers, refunds) as a filter.
- Budget tab without a budget set shows the same number for this month.

**3. Suggestion that keeps spending in check**
- Built from the last 3 finished months with data, after removing card bills, own transfers, refunds,
  excluded payments and one-off big payments (≥ 3× that category's usual and ≥ ₹2,000).
- Typical month = median of those months (one odd month can't drag it up).
- Suggested = the lower of: typical month, or last month + 10%. Rounded up to ₹500.
  So after a ₹22k month you're never told to budget ₹47k; after a big month you're nudged back to
  your usual. Same rule per category (rounded up to ₹500).
- The hint explains itself: "Suggested ₹24,500 · Aug ₹31k · Sep ₹28k · Oct ₹22k. Last month plus a
  10% cushion." The monthly review's "Apply" uses the same number.

**4. Review card + budget editor**
- Review: "You spent ₹52,771 · ₹22,140 counted toward the budget" with what was left out, the 3-month
  strip, and the suggestion with its reason. Category lines show last month vs suggestion.
- Editor: month strip under the total, per-category "usual / last month" hints, "Use all suggestions"
  (fills total + chosen categories in one tap), and a warning when the budget is below last month's
  fixed costs (rent, active repeating payments).

**5. "Auto-sort all waiting payments" (one-time, with the on-device AI)**
- Button on the To Review screen (next to "Tag several at once") and in Settings › Smart categorization.
- Tapping it first shows a warning: "This sorts the N payments waiting right now by guessing from the
  ones you've already sorted. It only runs once: new payments still come to To Review as usual. Unusual
  payments are left for you. You can undo it afterwards." → Cancel / Sort N payments.
- How each payment is guessed, strongest first:
  1. you've sorted this payee before → your most common category for them;
  2. a person with no history → what you usually pick for people at that amount;
  3. otherwise the AI, prompted with your own sorted payments as worked examples (your picks, not
     generic ones), so it follows your habits.
- Left for you (stays in To Review, with a "left for you: unusual" or "not sure" note on the card):
  - unusual amount: ≥ 3× what you usually pay that payee or that category, and ≥ ₹2,000;
  - big payments to people: ≥ ₹10,000; or a first-time payee with ≥ ₹5,000;
  - the guesses disagree (your history says one thing, the AI another) or the AI isn't sure;
  - anything already flagged as a card bill / own transfer / refund (those don't need a category).
- Runs in the background (the model takes a minute to load) with progress on the To Review screen,
  then a summary: "Sorted 41 · 11 left for you (6 unusual, 5 not sure)". Snackbar + Settings button
  "Undo auto-sort" puts every auto-sorted payment back in To Review.
- Sorted payments are marked `categorySource = AUTO` (shown as "Auto-sorted" on the detail screen),
  create no "always use" rules, and change nothing about how future payments are handled.
- Without the AI model installed, the button explains that it needs the model (Settings › download).

**Code**
```
[NEW]    llm/AutoSortWorker.kt (one-off unique work: guess, skip unusual, write AUTO, progress + summary)
[NEW]    review/AutoSortRules.kt (pure Kotlin: history guess, unusual checks, agree/disagree; tested)
[MODIFY] llm/LlmPrompt + LlmCategorizer (examples from your own sorted payments)
[MODIFY] ui/review/ReviewScreen (button, warning dialog, progress, summary, undo), SmartCategorizationSection (button, undo)
[MODIFY] data/Entities.kt (+flow, +linkedId), AppDatabase.kt (v5, MIGRATION_4_5), Daos.kt (flow queries, backfill)
[NEW]    ingest/MoneyFlow.kt (pure Kotlin: card-bill words, self-transfer pairing, refund matching)
[MODIFY] parse/BankSmsParser.kt + ParsedTransaction (isRefund, card-bill hints), IngestPipeline (tag flow, link refunds)
[MODIFY] spending totals: isDebit → countsAsSpend in Home, Payments, Category, BudgetRepository.toSpends,
         PlanningEngine, PlanningHooks, RecurringRepository; refunds net against their category
[MODIFY] budget/BudgetCalculator.suggest (outliers, median, last-month cap, reasons)
[MODIFY] ui: TransactionsScreen (budget line + left-out filter), Common.TransactionRow (flow label),
         PaymentDetailScreen (flow switch), BudgetSheets (strip, hints, use all), BudgetScreen ReviewCard
[NEW]    tests: MoneyFlowTest, suggestion tests, parser tests for card-bill/refund SMS
```
Not built or installed until you say so; unit tests only.

### 6e. Events: folders of payments, live events, yearly occasions (proposed 2026-11-15)

**Decisions (from you):** payments keep their category *and* sit in the event folder; event spending counts toward
the budget unless you switch that event off; you set an occasion's days yourself each time; payments made while a live
event runs still get the "What was this for?" prompt; every payment in an event can be removed from it.

**What an event is.** A named folder with an emoji and dates (e.g. 🎪 NSUT Fest, 14–16 Nov). Optionally part of a
**yearly occasion** (🪔 Diwali, 🎂 Mom's birthday) so years can be compared. A payment belongs to at most one event.

**Three ways to fill one**
1. **Start / Stop (live).** Payments → Events → *Start event* → name, emoji, optional occasion. While it runs,
   every new payment (bank SMS, app notification or cash entry; not card bills / own transfers) goes into it. A card on
   Home shows "🎪 NSUT Fest is on · ₹2,400 so far · Stop". Only one live event at a time.
2. **Pick dates.** *New event → choose days* (past or now). The app lists every payment in those days, all ticked;
   untick the ones that don't belong (e.g. a personal transfer), then save. This is how Diwali/birthdays are added each year.
3. **Select payments.** In Payments, long-press a payment to start selecting, tick more, then *Add to event* (an existing
   one or a new one).
Every payment in an event has *Remove from event* (on its detail screen, and by swipe on the event screen).

**How it shows**
- **Payments list:** an event's payments collapse into one row ("🎪 NSUT Fest · ₹6,000 · 3 payments") on the day of its
  last payment; tap to open the event. Category totals, budgets and charts still count each payment in its own category.
- **Event screen:** total, days, by-category split, by-day bars, top places, the payments (swipe to remove), "Counts
  toward budget" switch, rename, stop, delete (deleting an event only removes the folder, never the payments).
- **Occasions (yearly comparison):** e.g. Diwali — a bar per year (2025 ₹20,000 → 2026 ₹30,000, +50%), and this year vs
  last by category and top places. A reminder a few days before a dated occasion ("Diwali is coming: start the event?")
  only if you add the date.

**Phone calendar (optional, read-only)**
- Settings › Phone calendar: turn on → calendar permission → tick calendars ("Holidays in India" and "Birthdays" ticked
  by default, others off so meetings don't become events).
- Every event in those calendars becomes an app event; payments during it are filed in automatically (all-day events:
  the whole day(s); timed events: their time plus an hour). Repeating events (birthdays, anniversaries) and holidays
  become yearly occasions automatically. Events with no spending stay hidden. Nothing is written to the calendar.
- One event per payment: your own (live / chosen) wins, then the shorter calendar event, then an all-day one.
  A payment you remove from an event, or put in one yourself, is never moved by the calendar again.
- Your own yearly dates (a birthday not in your calendar) can be added in the app; they repeat every year.

**Code**
```
[NEW]    data: EventEntity(id, name, emoji, start, end?, occasion?, countsTowardBudget, source, calendarKey?, hidden),
         YearlyDateEntity(name, emoji, month, day, days), transactions.eventId + eventPinned;
         events/EventSync.kt (calendar + yearly dates → events, files unpinned payments), events/EventMatcher.kt (pure);
         AppDatabase v7 + MIGRATION_6_7; EventDao (live event, events with totals, payments of an event)
[NEW]    events/EventRepository.kt (start/stop/create-from-dates/add/remove/delete), events/OccasionStats.kt (pure; tested)
[MODIFY] IngestPipeline + cash entries: attach the live event; budget maths skips payments of events switched out of the budget
[NEW]    ui/events/EventsScreen.kt (list, start, occasions), EventScreen.kt (one event), EventSheets.kt (start / pick dates / pick event)
[MODIFY] TransactionsScreen (folder rows, long-press multi-select, Events button), PaymentDetailScreen (event row + remove),
         HomeScreen (live-event card), AppRoot (routes), YourData (CSV "Event" column; delete-all clears events)
[NEW]    tests: OccasionStatsTest, event budget filtering, folder grouping
```

### 6f. Home "budget only" switch, Payments redesign, full payments table (proposed 2026-11-30)
Your choices: the switch is a small pill in the big total; the full view is one table of every payment;
Payments gets a summary card and day cards.

**Home: All / Budget pill**
- The line above the big number becomes `Spent this month   [ All | Budget ]`. "Budget" shows only payments that count
  toward the budget: not marked "not in budget", and not in an event you took out of the budget.
- It changes the big total, the "more/less than last month" line, the bubbles and the daily chart. "Recent" still shows
  every payment. The choice is remembered.

**Payments tab**
- Month arrows stay at the top. Under them, a **summary card** that scrolls with the list:
  - The total, and what counts toward the budget ("see what's left out ›" as now).
  - A mini daily bar chart. Tap a day's bar and the list jumps to that day.
  - A colour bar of the month's categories by share, with the top ones named ("Food 38% · Rent 22%"). Tap one to
    filter, tap again to clear. Replaces today's row of plain filter pills.
  - Two actions: "☑ Select" (as now) and "Full table ›".
- Each day becomes its own rounded card (day name and total above it); event folders and swipe-to-sort stay.

**Full table (new page)**
- Opened from "Full table ›". One row per payment: date + time, to whom, category, amount.
- A month switcher; sort by newest, biggest amount or name; filter All / Spending / Money in; the total at the bottom.
- The column headings stay on screen while you scroll; tap a row to open that payment.

```
[MODIFY] AppSettings (homeBudgetOnly), HomeScreen (pill, filtered stats via countsTowardBudget + events out of budget)
[MODIFY] TransactionsScreen (summary card with daily bars + category bar, day cards, jump to day, "Full table" action)
[NEW]    ui/transactions/PaymentsTableScreen.kt (table, sort, filter, month switcher)
[MODIFY] AppRoot (route "payments/table")
[NEW]    tests: budget-only filtering of Home stats, table sorting
```

## Files

```
[NEW] settings.gradle.kts, build.gradle.kts, gradle.properties, gradle/libs.versions.toml
[NEW] gradle/wrapper/gradle-wrapper.properties (+ wrapper jar/scripts generated by Gradle)
[NEW] app/build.gradle.kts, app/proguard-rules.pro
[NEW] app/src/main/AndroidManifest.xml          permissions: RECEIVE_SMS, READ_SMS, POST_NOTIFICATIONS; receiver + listener service
[NEW] app/src/main/java/com/upitracker/app/
      ExpenseApp.kt, AppContainer.kt, MainActivity.kt
      parse/  ParsedTransaction.kt, BankSmsParser.kt, BankParsers.kt (12 banks), GenericParser.kt, NotificationParser.kt, AmountUtils.kt
      data/   AppDatabase.kt, TransactionEntity.kt, TransactionDao.kt, CategoryRule.kt, RuleDao.kt, TransactionRepository.kt
      categorize/  Categorizer.kt, MerchantDirectory.kt, PayeeClassifier.kt, Category.kt
      ingest/ SmsReceiver.kt, InboxScanner.kt, PaymentNotificationListener.kt, IngestPipeline.kt, Deduplicator.kt
      notify/ TagNotifier.kt, TagActionReceiver.kt
      ui/     theme/, nav/AppNav.kt, dashboard/, transactions/, review/, settings/, onboarding/, components/Charts.kt
[NEW] app/src/main/res/  strings, themes, launcher icon (vector)
[NEW] app/src/test/java/com/upitracker/app/
      BankSmsParserTest.kt (sample SMS per bank + negatives: OTP, failed, promo)
      CategorizerTest.kt, PayeeClassifierTest.kt, DeduplicatorTest.kt
[NEW] system_architecture.md  (save-state notes after build)
```

## Verification
1. `gradlew testDebugUnitTest`: parser tests for all 12 banks + generic fallback, categorizer, dedup.
2. `gradlew assembleDebug`: produces `app-debug.apk`.
3. You install the APK on your phone (USB + Android Studio Run, or copy the APK) and grant permissions; check the inbox scan picks up your recent payments.

## Known limitations (by design)
- UPI Lite and below-threshold payments (e.g. HDFC < ₹100) may have no SMS; the notification listener covers some of these.
- UPI payment notes are not in bank SMS, so you add notes via the quick-tag notification or To Review.
- Sample SMS formats are based on known public formats; real-world variants will need tweaks once it runs on your messages.
