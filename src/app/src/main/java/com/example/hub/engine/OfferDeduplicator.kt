package com.example.hub.engine

import com.example.hub.detector.OfferTextNormalizer
import com.example.hub.model.HubOffer
import com.example.hub.model.HubPlatform
import com.example.hub.model.HubTrip
import com.example.hub.model.OfferState
import kotlin.math.abs
import kotlin.math.round

class OfferDeduplicator(
    private val tripWindowMs: Long = 60_000L,
    private val rejectionWindowMs: Long = 60_000L,
    private val visibleRejectionGapMs: Long = 12_000L,
    private val maxSignatures: Int = 10_000
) {
    private data class RejectedEntry(
        val offer: HubOffer,
        val rejectedAt: Long,
        var lastScreenSeenAt: Long
    )

    data class OfferSignature(
        val platform: HubPlatform,
        val fareCents: Long,
        val origin: String,
        val destination: String
    )

    private val seenSignatures = LinkedHashSet<OfferSignature>()
    private val seenExternalIds = LinkedHashSet<Pair<HubPlatform, String>>()
    private val rejectedEntries = mutableListOf<RejectedEntry>()

    @Synchronized
    fun signatureCount(): Int = seenSignatures.size

    @Synchronized
    fun externalIdCount(): Int = seenExternalIds.size

    @Synchronized
    fun rejectedCount(): Int = rejectedEntries.size

    @Synchronized
    fun isDuplicateOffer(candidate: HubOffer, now: Long = System.currentTimeMillis()): Boolean {
        purgeExpiredRejections(now)

        val matchingRejected = rejectedEntries.firstOrNull { sameOffer(it.offer, candidate) }
        if (matchingRejected != null) {
            matchingRejected.lastScreenSeenAt = now
            return true
        }

        val extKey = externalIdKey(candidate)
        if (extKey != null) {
            val isExtDup = seenExternalIds.contains(extKey)
            if (!isExtDup) {
                seenExternalIds.add(extKey)
                if (seenExternalIds.size > maxSignatures) {
                    val oldestExt = seenExternalIds.iterator().next()
                    seenExternalIds.remove(oldestExt)
                }
                signatureOf(candidate)?.let { sig ->
                    if (seenSignatures.add(sig) && seenSignatures.size > maxSignatures) {
                        val oldest = seenSignatures.iterator().next()
                        seenSignatures.remove(oldest)
                    }
                }
            }
            return isExtDup
        }

        val sig = signatureOf(candidate) ?: return false

        val isDup = seenSignatures.contains(sig)
        if (!isDup) {
            seenSignatures.add(sig)
            if (seenSignatures.size > maxSignatures) {
                val oldest = seenSignatures.iterator().next()
                seenSignatures.remove(oldest)
            }
        }
        return isDup
    }

    @Synchronized
    fun markRejected(offer: HubOffer, now: Long = System.currentTimeMillis()) {
        val sig = signatureOf(offer)
        if (sig != null) {
            seenSignatures.remove(sig)
        }
        val extKey = externalIdKey(offer)
        if (extKey != null) {
            seenExternalIds.remove(extKey)
        }
        val existing = rejectedEntries.firstOrNull { sameOffer(it.offer, offer) }
        if (existing != null) {
            rejectedEntries.remove(existing)
        }
        rejectedEntries.add(RejectedEntry(offer = offer, rejectedAt = now, lastScreenSeenAt = now))
        purgeExpiredRejections(now)
    }

    fun isDuplicateTrip(
        candidatePlatform: HubPlatform,
        candidateFare: Double,
        candidateOrigin: String?,
        candidateDest: String?,
        candidateTimestamp: Long,
        existingTrips: List<HubTrip>
    ): Boolean {
        val candidateCents = round(candidateFare * 100.0).toLong()
        return existingTrips.any { prev ->
            prev.platform == candidatePlatform &&
                round(prev.acceptedGrossFare * 100.0).toLong() == candidateCents &&
                abs(prev.acceptedAt - candidateTimestamp) <= tripWindowMs &&
                addressesCompatible(prev.origin, candidateOrigin) &&
                addressesCompatible(prev.destination, candidateDest)
        }
    }

    @Synchronized
    fun seed(offers: List<HubOffer>, now: Long = System.currentTimeMillis()) {
        purgeExpiredRejections(now)
        for (candidate in offers) {
            val eventTs = maxOf(candidate.detectedAt, candidate.stateUpdatedAt)
            val age = now - eventTs
            if (candidate.state == OfferState.RECHAZADA || candidate.state == OfferState.EXPIRADA) {
                if (age <= rejectionWindowMs) {
                    val already = rejectedEntries.any { sameOffer(it.offer, candidate) }
                    if (!already) {
                        rejectedEntries.add(
                            RejectedEntry(
                                offer = candidate,
                                rejectedAt = eventTs,
                                lastScreenSeenAt = eventTs
                            )
                        )
                    }
                }
            } else {
                val extKey = externalIdKey(candidate)
                if (extKey != null) {
                    seenExternalIds.add(extKey)
                    if (seenExternalIds.size > maxSignatures) {
                        val oldestExt = seenExternalIds.iterator().next()
                        seenExternalIds.remove(oldestExt)
                    }
                }
                val sig = signatureOf(candidate)
                if (sig != null) {
                    seenSignatures.add(sig)
                    if (seenSignatures.size > maxSignatures) {
                        val oldest = seenSignatures.iterator().next()
                        seenSignatures.remove(oldest)
                    }
                }
            }
        }
    }

    @Synchronized
    fun clear() {
        seenSignatures.clear()
        seenExternalIds.clear()
        rejectedEntries.clear()
    }

    private fun purgeExpiredRejections(now: Long) {
        rejectedEntries.removeAll { entry ->
            val pastBaseWindow = (now - entry.rejectedAt) > rejectionWindowMs
            val absentFromScreen = (now - entry.lastScreenSeenAt) > visibleRejectionGapMs
            pastBaseWindow && absentFromScreen
        }
    }

    fun areEquivalentOffers(a: HubOffer, b: HubOffer): Boolean = sameOffer(a, b)

    fun signatureOf(offer: HubOffer): OfferSignature? {
        val o = normalize(offer.origin)
        val d = normalize(offer.destination)
        if (o.isEmpty() || d.isEmpty()) return null
        val cents = round(offer.grossFare * 100.0).toLong()
        return OfferSignature(
            platform = offer.platform,
            fareCents = cents,
            origin = o,
            destination = d
        )
    }

    private fun externalIdKey(offer: HubOffer): Pair<HubPlatform, String>? {
        val ext = offer.externalOfferId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return offer.platform to ext.lowercase(java.util.Locale.ROOT)
    }

    private fun sameOffer(prev: HubOffer, candidate: HubOffer): Boolean {
        if (prev.platform != candidate.platform) return false

        val prevExt = prev.externalOfferId?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
        val candExt = candidate.externalOfferId?.trim()?.lowercase(java.util.Locale.ROOT).orEmpty()
        if (prevExt.isNotEmpty() && candExt.isNotEmpty()) {
            return prevExt == candExt
        }

        val prevCents = round(prev.grossFare * 100.0).toLong()
        val candidateCents = round(candidate.grossFare * 100.0).toLong()
        if (prevCents != candidateCents) return false

        val o1 = normalize(prev.origin)
        val o2 = normalize(candidate.origin)
        val d1 = normalize(prev.destination)
        val d2 = normalize(candidate.destination)

        if (o1.isEmpty() || o2.isEmpty() || d1.isEmpty() || d2.isEmpty()) {
            return false
        }

        return o1 == o2 && d1 == d2
    }

    private fun addressesCompatible(a: String?, b: String?): Boolean {
        val na = normalize(a)
        val nb = normalize(b)
        if (na.isEmpty() || nb.isEmpty()) return false
        return na == nb
    }

    private fun normalize(value: String?): String = OfferTextNormalizer.normalizeAddress(value)
}
