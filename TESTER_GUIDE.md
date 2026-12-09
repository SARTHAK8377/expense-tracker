# Expense Tracker beta: guide

Version **1.0-beta1** · Android 8 or newer

---

## Part 1: for testers

### What this app is
It reads the payment SMS your bank sends (and Google Pay / PhonePe / Paytm notifications) and turns
them into a tidy, categorized list of where your money went, with budgets and reminders.
**Everything stays on your phone.** Nothing is uploaded; there is no account and no server.

### Install it (5 minutes)
1. Open the `.apk` file you were sent (WhatsApp / Drive / email). Tap **Install**.
2. If Android says installing from this app isn't allowed, tap **Settings → Allow from this source**, go back, tap Install.
3. If **Play Protect** warns "unknown developer" or "this app reads SMS": tap **More details → Install anyway**.
   (It warns because the app isn't on the Play Store yet, and because it reads SMS, which it needs to see your bank alerts.)
4. Open the app and follow the welcome screens:
   - **Read bank SMS → Allow.** This is the main source.
     If **Allow** is greyed out ("Restricted setting"), do the same as below: **Settings → Apps → Expense Tracker →
     ⋮ (top right) → Allow restricted settings**, confirm with your screen lock, then come back and allow SMS.
   - **Payment app notifications → Open settings → turn on Expense Tracker.**
     On Android 13 or newer this switch may be greyed out with "Restricted setting". Then:
     open **Settings → Apps → Expense Tracker → ⋮ (top right) → Allow restricted settings**, confirm with your
     screen lock, and come back to turn it on.
   - **Notifications → Allow,** so the app can ask "What was this for?" after you pay someone.
5. The app reads the last 90 days of bank SMS. Give it a minute.

### What to try
- Look at **Payments** for this month and last: are any payments **missing**, **duplicated**, or with the
  **wrong amount, wrong person/shop or wrong date**?
- Pay someone or something small. Did a notification ask what it was for? Did it appear in the app?
- **To Review**: sort a few payments (swipe, or drag onto a category).
- **Budget**: set a monthly budget. Does "counts toward your budget" look right?
- Credit card bill payments, transfers between your own accounts, and refunds should say
  "not spending". Do they?
- **Settings → App lock**: turn it on, close the app for a minute, open it again.
- **Settings → Export payments**: open the file in Google Sheets or Excel.
- **Events** (Payments → 🎉 button at the top):
  - **Start an event** (say "Friday dinner"), make a payment or add a cash one, then **Stop** it. In Payments,
    its payments should show as **one row**. Open it: swipe a payment to take it out.
  - **From dates**: pick some past days, untick what wasn't part of it, save.
  - In **Payments**, tap **☑ Select** (start of the category row), tick a few payments, **Add to event**.
  - **Settings → Phone calendar**: turn it on and allow calendar access. Birthdays and holidays should file
    payments made on those days by themselves. The app only reads your calendar; it never changes it.
  - Turn off **Counts toward budget** on an event: the Budget total should drop by that amount.

### How to report a problem
Send the person who gave you the app:
1. **What happened** and what you expected, plus a **screenshot** if you can.
2. For a **missing or wrongly read payment**: copy the bank SMS (long-press it in your Messages app → Copy),
   paste it in your message, and **replace the account number, balance and any names with X**.
   Bank wording is the thing we most need: every bank writes its SMS differently.
3. Your **phone model** and the **app version** (bottom of Settings).

### Good to know
- **Updates**: you'll get a new `.apk`. Install it over the old one; your data stays.
  **Don't uninstall** first: uninstalling deletes the app's data. Export to a spreadsheet first if you must.
- **Delete all my data** (Settings) wipes everything in the app and starts again. Your SMS are not touched.
- The **AI model** (Settings, 1.6 GB download) is optional. Use Wi-Fi.
- Supported banks so far: SBI, HDFC, ICICI, Axis, Kotak, PNB, Bank of Baroda, Canara, Union Bank,
  IndusInd, IDFC First, Yes Bank. Others may partly work: please report what you see.

---

## Part 2: for you (the developer)

### The signing key (once, and keep it forever)
1. In Android Studio: **Build → Generate Signed App Bundle or APK → APK → Next → Create new…**
2. Key store path: somewhere **outside** the project and backed up, e.g. `D:\keys\expense-tracker.jks`.
   Choose a strong password. Alias: `expense-tracker`. Validity: 25 years or more. Fill in your name. **OK**, then **Cancel**
   (the wizard only needs to create the key; the project builds it below).
3. Create `keystore.properties` in the project root (it is git-ignored; never share it):
   ```
   storeFile=D:/keys/expense-tracker.jks
   storePassword=YOUR_STORE_PASSWORD
   keyAlias=expense-tracker
   keyPassword=YOUR_KEY_PASSWORD
   ```
4. Back up the `.jks` file **and** the passwords somewhere private (password manager, encrypted drive).
   **If you lose them, testers can never update the app again** without uninstalling (and losing their data).

### Build a release for testers
```
.\gradlew.bat assembleRelease
```
The file is `app\build\outputs\apk\release\app-release.apk`. Rename it (e.g. `ExpenseTracker-1.0-beta1.apk`) and send it.
Without `keystore.properties` the build is signed with the debug key: fine for your own phone, **never share it**.

### Each new beta
Raise `versionCode` (by 1) and `versionName` (`1.0-beta2`) in `app/build.gradle.kts`, build, send.

### Your own phone
Your phone has the debug-key build. The first time you install a build signed with your new key, Android will
refuse ("signatures don't match"): **export to CSV first**, uninstall, install the new one. After that, updates install normally.
