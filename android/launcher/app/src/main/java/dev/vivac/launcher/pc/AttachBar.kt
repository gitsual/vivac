package dev.vivac.launcher.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

private val Chip = RoundedCornerShape(14.dp)

internal fun mediaGlyph(kind: MediaKind): String = when (kind) {
    MediaKind.PHOTO -> Glyph.IMAGE
    MediaKind.VIDEO -> Glyph.VIDEO
    MediaKind.AUDIO -> Glyph.NOTE
    MediaKind.FILE -> Glyph.FOLDER
}

internal fun pickGlyph(what: MediaPick): String = if (what == MediaPick.CAMERA) Glyph.CAMERA else mediaGlyph(what.kind)

/** Where an attachment is, in a word or two; a failed one that can be sent again says how. */
internal fun attachLabel(a: Attachment): String = when (val s = a.state) {
    AttachState.Preparing -> "Preparando"
    is AttachState.Uploading -> "${s.pct} %"
    is AttachState.Ready -> "Listo"
    is AttachState.Failed -> if (a.file != null) "${s.why} · toca para reintentar" else s.why
}

/**
 * A long press copies [text] with [copy] (a short buzz says it was taken); a screen reader is offered the same as
 * «Copiar». Nothing without a [copy] or with nothing to copy.
 */
internal fun Modifier.copyOnLongPress(text: String, copy: ((String) -> Unit)?): Modifier = if (copy == null || text.isEmpty()) this else composed {
    val haptic = LocalHapticFeedback.current
    pointerInput(text, copy) {
        detectTapGestures(onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); copy(text) })
    }.semantics { onLongClick("Copiar") { copy(text); true } }
}

/**
 * The composer's left button: it opens the kinds of media the phone can attach, and a kind opens Android's chooser
 * for it; any file at all only with [files] (a computer that stores them). What is chosen is attached to [box] and starts uploading at once.
 */
@Composable
internal fun AttachButton(port: AttachPort, box: Attachments, enabled: Boolean, files: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(Glyph.CLIP, "Adjuntar", enabled) { open = true }
        DropdownMenu(open, { open = false }, Modifier.background(Ink.surface)) {
            MediaPick.entries.filter { files || it != MediaPick.FILES }.forEach { what ->
                DropdownMenuItem(
                    text = { Text(what.label, style = Type.body.copy(color = Ink.text)) },
                    leadingIcon = { LineIcon(pickGlyph(what), Ink.textMuted, 20.dp) },
                    onClick = { open = false; port.picker.pick(what) { got -> port.add(box, what.kind, got) } },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}

/** What is attached to the message, over its field: one chip each, then what the person should know about them. */
@Composable
internal fun AttachRow(items: List<Attachment>, notice: String?, onRetry: (Int) -> Unit, onRemove: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (items.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach { AttachChip(it, { onRetry(it.key) }, { onRemove(it.key) }) }
        }
        if (notice != null) Text(notice, style = Type.small.copy(color = Ink.accentText))
    }
}

@Composable
private fun AttachChip(a: Attachment, onRetry: () -> Unit, onRemove: () -> Unit) {
    val failed = a.state is AttachState.Failed
    val label = attachLabel(a)
    Row(
        Modifier.height(48.dp).testTag("attach-chip").clip(Chip).background(Brand.noche800).border(1.dp, if (failed) Brand.frontal400 else Ink.borderControl, Chip),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .height(48.dp)
                .clickable(enabled = failed && a.file != null, role = Role.Button, onClick = onRetry)
                .semantics(mergeDescendants = true) { contentDescription = "${a.name}: $label" }
                .padding(start = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LineIcon(mediaGlyph(a.kind), if (failed) Ink.accentText else Ink.textMuted, 18.dp)
            Column(Modifier.widthIn(max = 150.dp)) {
                Text(a.name, style = Type.small.copy(color = Ink.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(label, style = Type.cota.copy(color = if (failed) Ink.accentText else Ink.textMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.size(48.dp).clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = "Quitar ${a.name}" },
            contentAlignment = Alignment.Center,
        ) { LineIcon(Glyph.CLOSE, Ink.textMuted, 16.dp) }
    }
}
