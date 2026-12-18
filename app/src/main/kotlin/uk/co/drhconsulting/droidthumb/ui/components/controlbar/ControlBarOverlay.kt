@file:Suppress("FunctionNaming")

package uk.co.drhconsulting.droidthumb.ui.components.controlbar

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.co.drhconsulting.droidthumb.R
import uk.co.drhconsulting.droidthumb.services.controlbar.CapsuleGeometry.CAPSULE_CORNER_RADIUS_DP
import uk.co.drhconsulting.droidthumb.services.controlbar.CapsuleGeometry.CAPSULE_HEIGHT_DP
import uk.co.drhconsulting.droidthumb.services.controlbar.CapsuleGeometry.CAPSULE_HORIZONTAL_PADDING_DP
import uk.co.drhconsulting.droidthumb.services.controlbar.CapsuleGeometry.MARK_HEIGHT_DP
import uk.co.drhconsulting.droidthumb.services.controlbar.CapsuleGeometry.MARK_WIDTH_DP
import uk.co.drhconsulting.droidthumb.services.controlbar.CapsuleGeometry.ROW_GAP_DP
import uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarState
import uk.co.drhconsulting.droidthumb.services.controlbar.StatusSlot
import uk.co.drhconsulting.droidthumb.services.controlbar.statusSlotFor

private val ControlsBackground = Color(0xFF000000)
private val PanelButtonBackground = Color(0xFF1F1F24)
private val StatusRunningViolet = Color(0xFF7C4DFF)
private val PausedGrey = Color(0xFF9E9E9E)
private val CaptionColor = Color(0xFFD7D7DA)
private val Accent = Color(0xFF60C8FF)
private val DoneColor = Color(0xFF9BE39B)
private val White = Color.White

/** Which shape the single controls window currently shows - presentation state owned by the
 *  accessibility service (plan review decision 4), never part of [ControlBarState]. */
enum class ControlBarForm {
    Capsule,
    Panel,
}

/** Callbacks the control capsule/panel invoke - all delegate to
 *  [uk.co.drhconsulting.droidthumb.services.controlbar.ControlBarCoordinator]'s own methods or to
 *  the service's presentation state; this composable holds no business logic of its own. The
 *  panel's button callbacks are wrapped by the service so a press also restarts the panel's 4 s
 *  auto-collapse timer. */
data class ControlBarCallbacks(
    val onStop: () -> Unit,
    val onPauseOrResume: () -> Unit,
    val onBackToApp: () -> Unit,
    /** The Ended panel's tap-anywhere dismiss (coordinator `close`) - unchanged from the old bar. */
    val onDismiss: () -> Unit,
    /** Capsule tap: opens the panel. */
    val onOpenPanel: () -> Unit,
    /** Panel title-row tap: collapses back to the capsule (presentation only). */
    val onCollapsePanel: () -> Unit,
)

/** Dispatches to the right composable for [state] and [form] - `Hidden` renders nothing (the
 *  caller removes the window entirely while Hidden, but rendering nothing here too is a harmless,
 *  defensive no-op). Ended always renders the Done panel, whatever [form] says. */
@Composable
fun ControlBarOverlay(
    state: ControlBarState,
    form: ControlBarForm,
    cameraGapWidthDp: Float,
    callbacks: ControlBarCallbacks,
) {
    when (state) {
        is ControlBarState.Hidden -> {}

        is ControlBarState.Running -> {
            if (form == ControlBarForm.Capsule) {
                Capsule(cameraGapWidthDp, slot = statusSlotFor(state), callbacks)
            } else {
                Panel(slot = statusSlotFor(state), paused = false, caption = state.caption, callbacks)
            }
        }

        is ControlBarState.Paused -> {
            if (form == ControlBarForm.Capsule) {
                Capsule(cameraGapWidthDp, slot = statusSlotFor(state), callbacks)
            } else {
                Panel(slot = statusSlotFor(state), paused = true, caption = null, callbacks)
            }
        }

        is ControlBarState.Ended -> {
            DonePanel(state.summary, state.returnTarget.label, callbacks)
        }
    }
}

/** The collapsed capsule: a 30dp black pill in the status bar strip around the camera. The whole
 *  capsule is one touch target opening the panel; content description and button role for
 *  TalkBack (plan: "content description DroidThumb controls, role button"). */
@Composable
private fun Capsule(
    cameraGapWidthDp: Float,
    slot: StatusSlot?,
    callbacks: ControlBarCallbacks,
) {
    Row(
        modifier =
            Modifier
                .background(ControlsBackground, RoundedCornerShape(CAPSULE_CORNER_RADIUS_DP.dp))
                .height(CAPSULE_HEIGHT_DP.dp)
                .clickable(onClick = callbacks.onOpenPanel)
                .semantics {
                    contentDescription = "DroidThumb controls"
                    role = Role.Button
                }.padding(horizontal = CAPSULE_HORIZONTAL_PADDING_DP.dp),
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusSlotView(slot)
        Spacer(Modifier.width(cameraGapWidthDp.dp))
        MarkIcon()
    }
}

/** The open panel: black rounded column with the title row (tap closes it back to the capsule,
 *  plan review decision 1 - only this row), the caption and the two action buttons. The window
 *  carries the explicit panel width, so `fillMaxWidth()` fills exactly that - the window is never
 *  `WRAP_CONTENT` (round-2 touch dead-zone lesson). */
@Composable
private fun Panel(
    slot: StatusSlot?,
    paused: Boolean,
    caption: String?,
    callbacks: ControlBarCallbacks,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .shadow(elevation = 8.dp, shape = RoundedCornerShape(28.dp))
                .background(ControlsBackground, RoundedCornerShape(28.dp))
                .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = callbacks.onCollapsePanel),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusSlotView(slot)
            Text(
                if (paused) "Paused" else "Driving",
                color = White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            MarkIcon()
        }
        if (caption != null) {
            Text(
                caption,
                color = CaptionColor,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PanelActionButtons(paused, callbacks)
    }
}

/** The panel's two action buttons: Pause/Resume and Stop, each half the row, white icons over
 *  white labels; the Pause/Resume slot swaps icon and label with [paused] (plan review decision
 *  2: today's Material icons, tinted white). */
@Composable
private fun PanelActionButtons(
    paused: Boolean,
    callbacks: ControlBarCallbacks,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PanelActionButton(
            icon = { PauseResumeIcon(paused) },
            label = if (paused) "Resume" else "Pause",
            onClick = callbacks.onPauseOrResume,
            modifier = Modifier.weight(1f),
        )
        PanelActionButton(
            icon = {
                Icon(
                    Icons.Filled.Stop,
                    contentDescription = "Stop",
                    tint = White,
                    modifier = Modifier.size(22.dp),
                )
            },
            label = "Stop",
            onClick = callbacks.onStop,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PauseResumeIcon(paused: Boolean) {
    if (paused) {
        Icon(
            Icons.Filled.PlayArrow,
            contentDescription = "Resume",
            tint = White,
            modifier = Modifier.size(22.dp),
        )
    } else {
        Icon(
            Icons.Filled.Pause,
            contentDescription = "Pause",
            tint = White,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** The Done panel: today's Ended content, styled as the panel. Whole panel tap-to-dismiss except
 *  the nested "Back to <app>" label, exactly like the old Ended bar (per Compose hit-testing the
 *  nested `clickable` consumes its own tap first). */
@Composable
private fun DonePanel(
    summary: String?,
    returnTargetLabel: String,
    callbacks: ControlBarCallbacks,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .shadow(elevation = 8.dp, shape = RoundedCornerShape(28.dp))
                .background(ControlsBackground, RoundedCornerShape(28.dp))
                .clickable(onClickLabel = "Dismiss", onClick = callbacks.onDismiss)
                .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Done", color = DoneColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (summary != null) {
            Text(
                summary,
                color = CaptionColor,
                fontSize = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "Back to $returnTargetLabel",
            color = Accent,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable(onClick = callbacks.onBackToApp),
        )
    }
}

/** The status slot: Running's violet dot or Paused's two grey bars, chosen by the caller from the
 *  pure [statusSlotFor] function (unit-tested); a null slot renders nothing (defensive no-op -
 *  the slot is only ever shown for Running/Paused). */
@Composable
private fun StatusSlotView(slot: StatusSlot?) {
    if (slot == null) return
    Box(
        modifier = Modifier.width(9.dp).height(CAPSULE_HEIGHT_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (slot) {
            StatusSlot.Dot -> {
                Box(
                    modifier =
                        Modifier
                            .size(9.dp)
                            .background(StatusRunningViolet, CircleShape),
                )
            }

            StatusSlot.Bars -> {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(2) {
                        Box(
                            modifier =
                                Modifier
                                    .size(width = 3.dp, height = 10.dp)
                                    .background(PausedGrey, RoundedCornerShape(1.dp)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelActionButton(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .height(64.dp)
                .background(PanelButtonBackground, RoundedCornerShape(16.dp))
                .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon()
        Spacer(Modifier.height(4.dp))
        Text(label, color = White, fontSize = 12.sp)
    }
}

/** The DroidThumb mark, white, 16dp x 15dp, in both the capsule and the panel title row. */
@Composable
private fun MarkIcon() {
    Image(
        painter = painterResource(id = R.drawable.ic_notification),
        contentDescription = null,
        modifier = Modifier.size(width = MARK_WIDTH_DP.dp, height = MARK_HEIGHT_DP.dp),
        colorFilter = ColorFilter.tint(White),
    )
}
