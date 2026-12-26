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

| ID | Requirement | How | Measurable criterion |
| --- | --- | --- | --- |
| NFR1 | If a change fails because there is no internet, the app should try again by itself. | The app saves the change locally and syncs it in the background when the internet comes back. For adding a member (which needs an online check), the request is saved in a small local queue and retried with short delays. | Target: 100% of offline changes sync automatically after reconnect, with 95% within 2s and 99% within 5s. Measured: In a 30-sample test, 30/30 offline changes synced after reconnect (95% within 210 ms, 99% within 212 ms).. |
| NFR2 | Failed requests must not prevent the user from continuing to use the app. | Network and Firebase work runs in the background, not on the main screen thread. Requests that wait for Firebase stop after 15s, and app startup / login restore also happens in the background. | Target: 0 app freezes (ANRs), 0 main-thread blocking issues, every request finishes or fails within 15s, and the user can keep using the app while a request is pending or failing. Measured: The 15s timeout and background startup are implemented. |
| NFR3 | Previously retrieved data must remain accessible when the device is offline. | Firebase offline storage keeps previously loaded groups, expenses, and balances on the device. The app also remembers the last signed-in user so it can open the right screen quickly. | Target: 100% of previously opened data is available offline (also after restart), and the first saved content appears within 2.5 s on cold start. Measured: Offline cache and saved-login restore are implemented. |
| NFR4 | The application must indicate whether a request is pending, successful or failed. | When the user saves something, the app marks it as Pending right away. The app shows a small in-app status message for Pending / Failed / Synced. Failed and synced messages stay for 10s and can be closed. If there are several, they appear the one after the other. | Target: Pending appears within 50ms for 100% of write actions, and 100% of writes end in a visible Pending, Synced, or Failed state. Failed / Synced in-app messages stay visible for 10s. Measured: In a 10 sample per action test, all checked actions showed Pending within 7–32ms (95% within 32ms). The in-app Pending / Failed / Synced messages were also implemented with a 10s auto-hide and close button. |
| NFR5 | The user must be notified when a previously failed request eventually succeeds in the background. | The app watches sync changes. If a change was pending for at least 1s, or had failed before and then synced, the app sends a local notification. | Target: 100% of these delayed syncs create exactly one local notification, with no duplicates, and 95% appear within 200ms after sync while the app is running. Measured: In a 30 sample test, 30 / 30 notifications were sent (95% within 7ms), and the duplicate check showed 1 notification with 0 duplicates. |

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
