# NFR Verification Matrix

Status date: 2026-12-04 (branch `feat/measurable-nfrs`).

## Summary

| NFR | Target | Status | Evidence | Notes |
|---|---|---|---|---|
| NFR1 Fault tolerance, retry on reconnect | 100% of offline changes sync automatically after reconnect, with 95% within 2s and 99% within 5s. | PASS | `SyncDeliveryLatencyTest` (instrumented, Firebase emulators, 30 samples): delivered 30/30, min 110 ms, P50 158 ms, P95 210 ms, P99 212 ms, max 212 ms. | Measured on local Firebase emulators. |
| NFR2 Fault tolerance, no blocking/freeze | 0 app freezes (ANRs), 0 main-thread blocking issues, every request finishes or fails within 15s, and the user can keep using the app while a request is pending or failing. | PARTIAL | `awaitWithTimeout(..., 15_000L)` added for awaited Firebase requests. Firebase startup/session restore moved to background work with cached session startup. | The 15s timeout and background startup are implemented. Frame smoothness still needs a real phone test. |
| NFR3 Offline availability, cached content startup | 100% of previously opened data is available offline (also after restart), and the first saved content appears within 2.5 s on cold start. | PARTIAL | Firestore offline persistence keeps previously loaded data. `SessionStore` restores the last signed-in user and `HomeScreen.reportFullyDrawn()` marks first real Home content. | Offline cache and saved-login restore are implemented. Final cold-start timing still needs a real phone test. |
| NFR4 User feedback, pending visibility | Pending appears within 50ms for 100% of write actions, and 100% of writes end in a visible Pending, Synced, or Failed state. Failed / Synced in-app messages stay visible for 10s. | PASS | Consolidated `Nfr4WriteTypesTest` (instrumented, Firebase emulators, 10 samples/type): createGroup 26 ms, updateDetails 23 ms, addMemberByEmail 7 ms, removeMember 20 ms, addExpense 27 ms, updateExpense 22 ms, deleteExpense 18 ms, settleUp 24 ms, sendReminder 21 ms, updateProfile 23 ms, setPushEnabled 32 ms P95. | In-app Pending / Failed / Synced messages were implemented with a 10s auto-hide and close button. If there are several messages, they appear one after another. |
| NFR5 User feedback, background sync notification | 100% of these delayed syncs create exactly one local notification, with no duplicates, and 95% appear within 200ms after sync while the app is running. | PASS | Instrumented timing test (debug, 30 samples): delivered 30/30, min 0 ms, P50 1 ms, P95 7 ms, P99 10 ms, max 10 ms. Duplicate check: 1 notification, 0 duplicates. | Local notification only while the app process is alive. |

## Environment Notes

- Android emulator: headless, DNS broken for external hosts during this run (`ping 8.8.8.8` ok, `google.com` unknown host, DNS `10.0.2.3`). Real Firebase sign-in could not be verified.
- Firebase Emulator Suite used for NFR1/NFR4 and for NFR3 local verification: Auth 9099, Firestore 8080.
- Real Samsung A51 unavailable on ADB, so NFR2/NFR3 cannot be validated on physical hardware.
- Measurement-only harnesses (`Nfr4WriteTypesTest.kt`, `SyncDeliveryLatencyTest.kt`) are not committed.
