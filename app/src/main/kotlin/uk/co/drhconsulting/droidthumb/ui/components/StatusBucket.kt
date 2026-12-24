package uk.co.drhconsulting.droidthumb.ui.components

import uk.co.drhconsulting.droidthumb.services.transport.TransportStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The visual states [HomeStatusIndicator] shows (plan 70 spec, plus [NOT_RUNNING]) — a many-to-one
 * mapping of [TransportStatus]'s real sub-states, not a 1:1 mirror of it: [TransportStatus.Connecting]
 * and [TransportStatus.Reconnecting] both fall under [CONNECTING], since neither is the fixed
 * "something is wrong" copy [ERROR] carries. [TransportStatus.Idle] is [NOT_RUNNING], never
 * [CONNECTING]: nothing is trying to connect, so a spinner there would never finish. [PAUSED]
 * always wins regardless of the underlying transport status — pausing is the owner's own choice,
 * not a connection outcome.
 */
enum class StatusBucket { CONNECTED, CONNECTING, NOT_RUNNING, ERROR, PAUSED }

fun statusBucket(
    status: TransportStatus,
    paused: Boolean,
): StatusBucket =
    when {
        paused -> StatusBucket.PAUSED
        status is TransportStatus.Connected -> StatusBucket.CONNECTED
        status is TransportStatus.Idle -> StatusBucket.NOT_RUNNING
        status is TransportStatus.Rejected || status is TransportStatus.Replaced -> StatusBucket.ERROR
        else -> StatusBucket.CONNECTING
    }

private const val ERROR_COPY = "We seem to be having a problem but are aware and working hard to fix it"

/** [TransportStatus.Replaced]'s own copy in the ERROR bucket — the account moved to another phone,
 *  which is not the generic "having a problem" message (the string resource with the same wording
 *  is what the composable actually shows). */
internal const val REPLACED_COPY = "This account is now used on another phone. Sign in again to use DroidThumb here."

/** [resumeAtEpochMs] only matters for [StatusBucket.PAUSED] — ignored for every other bucket. */
fun statusText(
    bucket: StatusBucket,
    status: TransportStatus,
    resumeAtEpochMs: Long?,
): String =
    when (bucket) {
        StatusBucket.CONNECTED -> {
            "Connected"
        }

        StatusBucket.CONNECTING -> {
            if (status is TransportStatus.Reconnecting) "Reconnecting…" else "Connecting…"
        }

        StatusBucket.NOT_RUNNING -> {
            "Not running – tap to connect"
        }

        StatusBucket.ERROR -> {
            if (status is TransportStatus.Replaced) REPLACED_COPY else ERROR_COPY
        }

        StatusBucket.PAUSED -> {
            if (resumeAtEpochMs == null) {
                "Paused"
            } else {
                val time =
                    DateTimeFormatter
                        .ofPattern("MMM d, HH:mm")
                        .withZone(ZoneId.systemDefault())
                        .format(Instant.ofEpochMilli(resumeAtEpochMs))
                "Paused until $time"
            }
        }
    }
