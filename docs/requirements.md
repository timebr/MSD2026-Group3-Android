# Requirements and screens

Working copy of the design document's requirements, so agents and reviewers
can look up IDs. The design document is the original; update this file in the
same PR when the design document changes.

## Functional requirements

### Must have

| ID  | Requirement | How (from the design document) | Screens |
| --- | --- | --- | --- |
| FR1 | Create a profile with full name, phone, email, password and a default avatar / initials. | Unauthenticated users see Sign in / Register before reaching Home. | S1, S2 |
| FR2 | Update profile data (optional photo) and manage notification preferences. | Profile tab: edit name, email, phone, Change photo, Push notifications toggle, save. | S6 |
| FR3 | Create groups, add / remove participants, set group name and description. | "+ Group" action, Edit details, Members / Add member by full name and email. | S4, S7, S8, S9, S10 |
| FR4 | Add expenses with payer and amount, split among all or selected members. | Central + button: group, purpose / category, amount, Paid by, Split with (avatars). | S11 |
| FR5 | Calculate how much each person owes or is owed in a group. | Calculation engine over all group expenses; results shown on Home, Groups, Activity. | S3, S4, S5 |
| FR6 | Summary of all transactions and current balance (owed / owing) per group. | Balances on Home, Group overview, Activity with total spent, balance and chronological list. | S3, S4, S5 |
| FR7 | Notify group members of new expenses and updates. | In-app or push notification, respecting the user's push preference. | all |
| FR8 | Send reminders to members who owe you money. | Remind button next to owing members on Home (Balances) and Group overview. | S3, S4 |

### Should have

| ID  | Requirement | How |
| --- | --- | --- |
| FR9 | Authentication and security via a third-party provider (Firebase / Supabase) linked to a cloud database. | Provider stores credentials and returns a UID; the database stores profile and notification settings under that UID. Passwords are never stored locally. |

### Could have

| ID   | Requirement | How |
| ---- | --- | --- |
| FR10 | Attach receipts or invoices to expenses. | "Add receipt +" / camera upload in Add expense, linked to the expense record. |

## Non-functional requirements

The design document's NFR section is still empty. These are the Reliability QA
requirements from the assignment, numbered so we can reference them. Replace
with the design document's numbering once it exists.

| ID   | Quality attribute | Requirement | Measurable target |
| ---- | --- | --- | --- |
| NFR1 | Fault tolerance | A request that fails because the network is temporarily unavailable is retried in the background. | 100% of accepted offline writes are delivered after the connection returns, P95 ≤2 s and P99 ≤10 s after reconnect. |
| NFR2 | Fault tolerance | Failed requests never stop the user from continuing to use the app. | 100% of requests resolve or fail within 15 s, 0 ANRs and 0 StrictMode main-thread violations in the demo flows, navigation is available within 100 ms, P95 frame time ≤32 ms while a request is pending or failed, measured on a physical device or hardware-accelerated emulator with release build and Macrobenchmark/JankStats. |
| NFR3 | Offline availability | Previously retrieved data stays accessible when the device is offline. | 100% of previously loaded data is readable offline, including after restart, P95 cold start to first cached content ≤2.5 s, 0 error screens for offline or timeout while a cache exists. |
| NFR4 | User feedback | The app shows whether a request is pending, successful or failed. | 100% of write types expose PENDING / SYNCED / FAILED, P95 tap to visible PENDING ≤50 ms, 0 silent write requests in the demo flows. 50 ms is chosen because 16 ms is below one 60 Hz frame and does not reliably cover cross-thread Compose state propagation. Sync status banners for failed/synced writes are shown in-app for 10 s and can be dismissed manually. |
| NFR5 | User feedback | The user is notified when a previously failed request succeeds in the background. | 100% of writes that stayed PENDING ≥1 s or were FAILED and later reach SYNCED produce exactly one notification, 0 duplicates, P95 acknowledgement to notification ≤500 ms while the app process is alive. |

NFR5 notifications are local to the running app process, the limitation is
documented in the architecture.

## Screens (from the low-fi wireframe)

Bottom navigation: Home, Groups, + (Add expense), Activity, Profile.
S7–S11 are bottom sheets over the blurred previous screen.

| ID  | Screen | Contents |
| --- | --- | --- |
| S1  | Sign in | Sign in / Register toggle, email, password, Sign in. |
| S2  | Register (New user) | Full name, email, password, phone, Create user. |
| S3  | Home | Greeting, current group card, your balance with Add expense / Remind, Balances list per member. |
| S4  | Groups | Your groups list, "+ Group", selected group overview (members, balance, Edit details, Members). |
| S5  | Activity | Total spent, balance, list of all transactions. |
| S6  | Profile | Avatar, full name, email, phone, Push notifications toggle, save. |
| S7  | Edit group details (sheet) | Group name, description, Save. |
| S8  | Group members (sheet) | Member list with Remove, "+ Add member". |
| S9  | New group (sheet) | Group name, description, Create group. |
| S10 | Add member (sheet) | Full name, email or phone, Add to group. |
| S11 | Add expense (sheet) | Group, purpose, category, amount, Paid by, Split with, Add receipt, Split expense. |

## Decisions and open questions

- FR7 / FR8 are local notifications from Firestore listeners while the app is
  running. Real push with the app closed needs FCM plus Cloud Functions and is
  out of scope for the Spark plan.
- Only registered users can be added to a group; members are found by email or
  normalized phone.
- Amounts are DKK only, stored as whole øre.
- FR2 email is editable in the profile. The phone field is still read-only in
  the current UI; whether it should be editable is an open frontend decision.
- Is the app name final? The wireframe and design document still say
  "App name" / `APP_TITLE`.
