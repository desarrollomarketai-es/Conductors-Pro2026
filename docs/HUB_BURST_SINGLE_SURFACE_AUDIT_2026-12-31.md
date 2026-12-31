# HUB burst and single-surface audit — 2026-12-31

**Branch:** `fix/hub-simulation-validation`  
**Scope:** source-level audit of `FloatingHubService`, `UnifiedFloatingHubController`, and `LiveOfferAssistant`. No runtime behavior changed.

## Confirmed behavior

### One physical overlay, multiple queued offer presentations

`UnifiedFloatingHubController` owns one `hubView` and a single `pendingOffersQueue`. The controller reuses that view when rendering. Therefore the source does not establish that Android creates a new physical overlay window for every offer.

However, every newly admitted pending record can be appended to the queue. `syncPendingOfferRecords` restores records not already queued/active and not suppressed. The countdown advances queued entries and renders the selected entry. Under high demand, a growing queue can therefore produce repeated successive offer presentations in the same physical surface. This matches the driver's experience of the HUB repeatedly appearing, without proving that multiple WindowManager windows exist.

### HUB dismissal is presentation state, not source-app disappearance

The dismiss callback clears the assistant's presentation state, notifies `TripOfferAccessibilityService.onOfferDismissedFromHub`, and asynchronously rejects the app's internal offer record. The Accessibility service currently stops/reset source-presence tracking on that path. This couples the HUB action to source monitoring and must be separated.

### Suppression is not lifecycle-aware

The controller keeps both ID suppression and functional snapshots (platform, fare, distance, duration, normalized origin and destination). The snapshot collection has a `purgeSuppressed` method that is currently a no-op. The snapshot predicate is used while synchronizing pending records. This can suppress a later offer with matching attributes, even if it is a new source-app instance.

## Required behavior before implementation is considered complete

1. The central evaluator must admit one presentation per continuously visible source signal, independent of how many capture events are emitted.
2. Closing/rejecting the HUB must not stop source monitoring or release the source signal.
3. A new legitimate offer from the source app must be eligible when its own source signal is observed; route/fare snapshots must not permanently identify an instance.
4. A single physical HUB surface must remain in use. During bursts, the UI must apply a deliberate bounded presentation policy rather than replaying an unbounded backlog of stale offers.
5. The active-trip mini-HUB and its existing finalize action must remain available and unchanged.
6. No automation may accept or reject offers in Uber, DiDi or Cabify.

## Validation boundary

This is a source-level finding, not a device reproduction. No APK was built or installed for this audit. Existing CI success does not validate Android Accessibility window lifecycle or high-demand UI behavior. Required next tests are synthetic source-signal bursts, dismissal while still visible, source disappearance/reappearance, multiple legitimate offers under load, and active-trip finalization during offer bursts.
