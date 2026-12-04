# NFR Verification Matrix

Status date: 2026-12-04 (branch `feat/measurable-nfrs`, uncommitted working tree).

## Summary

| NFR | Target | Status | Evidence | Notes |
|---|---|---|---|---|
| NFR1 Fault tolerance, retry on reconnect | 100% accepted offline writes delivered after reconnect, P95 ≤2 s, P99 ≤10 s | PASS | `SyncDeliveryLatencyTest` (instrumented, Firebase emulators, 30 samples): delivered 30/30, min 110 ms, P50 158 ms, P95 210 ms, P99 212 ms, max 212 ms | Measurement-only harness kept local/untracked. |
| NFR2 Fault tolerance, no blocking/freeze | 100% requests resolve/fail within 15 s, 0 ANR, 0 StrictMode main-thread violations in demo flows, nav available within 100 ms, P95 frame ≤32 ms while request pending/failed, physical device or hardware-accelerated emulator, release build + Macrobenchmark/JankStats | ENV-NOT-VALID / PARTIAL | Emulator frame run (release, JankStats-style, airplane mode, 5 scroll iterations): P95 133.03 ms, max 1372.78 ms, 71.43% janky, Settings baseline P95 200.61 ms, 71.43% janky. `awaitWithTimeout(..., 15_000L)` added for awaited Firebase requests. | Emulator rendering is not hardware-representative, so frame numbers are invalid for NFR2. Real device unavailable on ADB. Timeout/StrictMode/nav claims need physical-device release verification. |
| NFR3 Offline availability, cached content startup | 100% previously loaded data readable offline including after restart, P95 cold start to first cached content ≤2.5 s, 0 error screens for offline/timeout while cache exists | ENV-LIMITED | `reportFullyDrawn()` added in `HomeScreen.kt`. Release cold starts with local Firebase emulator hook and wifi/data off: Fully drawn 13529/1145/11732/1362/12118 ms (5 runs), `am start -W TotalTime` 4863–8825 ms. Prior real-Firebase release `am start -W` P95 ~2453 ms but did not prove first cached content. | Android emulator DNS to real Firebase is broken (`10.0.2.3`, `google.com` unresolved); real account sign-in failed with offline error. Measurements are emulator-only and unstable, cannot claim ≤2.5 s pass. |
| NFR4 User feedback, pending visibility | 100% write types expose PENDING/SYNCED/FAILED, P95 tap to visible PENDING ≤50 ms, 0 silent write requests in demo flows | PASS (debug/emulator) | Consolidated `Nfr4WriteTypesTest` (instrumented, Firebase emulators, 10 samples/type): createGroup 26, updateDetails 23, addMemberByEmail 7, removeMember 20, addExpense 27, updateExpense 22, deleteExpense 18, settleUp 24, sendReminder 21, updateProfile 23, setPushEnabled 32 ms P95. | Target is ≤50 ms because 16 ms is below one 60 Hz frame and unreliable for cross-thread Compose propagation. All measured write types pass ≤50 ms. Failed/synced in-app status banners are shown for 10 s and can be dismissed manually. |
| NFR5 User feedback, background sync notification | 100% writes pending ≥1 s or FAILED then SYNCED produce exactly one notification, 0 duplicates, P95 acknowledgement to notification ≤500 ms while app process is alive | PASS | Instrumented timing test (debug, 30 samples): delivered 30/30, min 0 ms, P50 1 ms, P95 7 ms, P99 10 ms, max 10 ms. Duplicate check: 1 notification, 0 duplicates. | Local notification only while app process is alive; FCM push is out of scope. |

## Environment Notes

- Android emulator: headless, DNS broken for external hosts during this run (`ping 8.8.8.8` ok, `google.com` unknown host, DNS `10.0.2.3`). Real Firebase sign-in could not be verified.
- Firebase Emulator Suite used for NFR1/NFR4 and for NFR3 local verification: Auth 9099, Firestore 8080.
- Real Samsung A51 unavailable on ADB, so NFR2/NFR3 cannot be validated on physical hardware.
- Measurement-only harnesses (`Nfr4WriteTypesTest.kt`, `SyncDeliveryLatencyTest.kt`) are not committed.
