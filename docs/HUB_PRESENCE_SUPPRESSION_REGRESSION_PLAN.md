# HUB presence and suppression — regression test plan

**Branch:** `fix/hub-simulation-validation`  
**Audit base:** `a6d9cb982d8ae40a8c2f47994350f464c0a6ea69`  
**Scope:** isolated JVM regression coverage and source-level findings only. No production code changed.

## Confirmed source behavior

### 1. Closing the HUB drops the presence identity

`OfferRejectionDetector.onOfferShown(platform, ref)` stores one active reference per platform. Its `reset(platform)` removes that reference. `OfferRejectionDetector.onPresence(...)` returns `Ignored("sin oferta activa")` when no active reference exists.

The Accessibility flow calls `onOfferDismissedFromHub(ref)` when the HUB offer is dismissed. The audited implementation stops/removes the Uber watcher and resets the detector for the matching active reference. Therefore, after a HUB-only dismissal, the detector no longer has the identity needed to continue observing whether the source-app offer remains visible.

This is distinct from accepting or rejecting the offer in Uber/DiDi/Cabify. A HUB dismissal must not be treated as source-app disappearance.

### 2. UI suppression conflates an offer instance with its visible attributes

`FloatingHubService.markSuppressed(trip)` stores:
- external offer and HUB IDs;
- a row ID;
- a snapshot containing platform, exact fare cents, normalized origin and normalized destination.

`isOfferSuppressed(trip)` rejects a candidate if either an ID matches or any stored snapshot matches. `purgeSuppressed(now)` is currently a no-op, so the snapshot is retained indefinitely. The same predicate is used when presenting offers and when rehydrating pending offers.

Consequently, a later offer with a different ID but the same platform, fare and route can be suppressed as if it were the old instance. That violates the required distinction between a still-visible repeated capture and a genuinely new later offer.

### 3. Keep the three identities separate

The implementation and tests must distinguish:
1. **Capture repeat:** repeated Accessibility/OCR observations of one source-app offer instance.
2. **HUB presentation state:** whether that instance is currently queued or visible in the floating HUB.
3. **Offer instance lifecycle:** whether the source-app offer is still present, has disappeared, was explicitly rejected in the source app, or was accepted.

A HUB close/reject action only changes item 2 and the app's own record. It does not prove item 3 has ended.

## Required regression scenarios (synthetic events only)

1. **Persistent source offer after HUB dismissal**
   - Detect instance A and show it once.
   - Dismiss/close the HUB only.
   - Feed repeated synthetic observations that A remains visible.
   - Assert no new HUB presentation is emitted and A remains tracked as the same visible instance.
   - Assert no source-app acceptance/rejection action is generated.

2. **Release only after source disappearance**
   - After scenario 1, feed the required disappearance evidence.
   - Assert A's presence tracking is retired exactly once.
   - Do not use an arbitrary elapsed-time expiry as proof of disappearance.

3. **New instance with identical route and fare**
   - After A has been confirmed absent, detect instance B with a different external ID but identical platform, fare cents, origin and destination.
   - Assert B is admitted and can be shown once.
   - This must not weaken repeat suppression while A is still visible.

4. **Same route/fare while A is still visible**
   - A different capture ID alone must not create a second HUB card if evidence still identifies the same continuously visible source offer.
   - The identity decision must be tied to presence continuity, not a permanent route/fare snapshot.

5. **Existing chained-trip lifecycle**
   - Retain the current A-in-progress / B-accepted-queued / A-finished / B-promoted FIFO guarantees from `HubFullLifecycleSimulationTest`.

## Testability boundary

The current presence detector can be tested as a pure JVM class, but the suppression collections and their lookup methods in `FloatingHubService` are private and coupled to Android service/UI state. A test that merely reimplements those private rules would not be a regression test of production behavior.

Before adding green contract tests for scenarios 1–4, the production design needs a small pure-JVM presence/instance coordinator (or an equivalent existing public abstraction) that the Accessibility watcher and HUB presentation flow both use. Then tests can drive it with synthetic observations and assert emitted presentation decisions. Do not add test-only production hooks or reflection to reach private collections.

## Current validation status

- Existing synthetic full-lifecycle test covers repeated observations, acceptance and chained-trip promotion.
- It does **not** cover HUB dismissal while the source offer remains visible.
- It does **not** cover admission of a new instance with identical route and fare after confirmed disappearance.
- CI run #164 passed on the audit branch before this plan was added.
- No production code, APK behavior, or real driver-app offer has been changed or exercised by this audit.
