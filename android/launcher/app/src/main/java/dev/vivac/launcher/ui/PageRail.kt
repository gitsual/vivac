package dev.vivac.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.core.Launcher
import dev.vivac.launcher.core.PageView
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.LineIcon

/** What the rail calls a page: its name (never a number), its glyph and the launcher's id for it. */
enum class RailPage(val named: String, val glyph: String, val page: Int) {
    PAD("Touchpad", Glyph.PAD, -1),
    PC("Ordenador", Glyph.PC, Launcher.NATIVE_PAGE),
    CAMP("Inicio", Glyph.CAMP, 0),
}

/** The rail's page for a pager page; the laderas have none. */
fun PageView.railPage(): RailPage? = when (this) {
    PageView.Pad -> RailPage.PAD
    PageView.Native -> RailPage.PC
    PageView.Puesto -> null
    PageView.Camp -> RailPage.CAMP
    is PageView.Ladera -> null
}

/**
 * The pager as a row of page glyphs, one 44 dp cell for each page that really exists ([views], in pager order). The page in
 * view is the inverted block (papel on noche) and reads as selected; a page in [needs] carries a coral dot and says so in
 * its description. A tap calls [showPage] with the launcher's id for that page.
 */
@Composable
fun PageRail(views: List<PageView>, current: PageView, needs: Set<PageView>, showPage: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().border(1.dp, Brand.noche850, RoundedCornerShape(14.dp)).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        views.mapNotNull { v -> v.railPage()?.let { v to it } }.forEach { (view, rail) ->
            val on = view == current
            val alert = view in needs
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .testTag("rail-cell")
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) Brand.papel100 else Brand.noche900)
                    .selectable(selected = on, role = Role.Tab, onClick = { showPage(rail.page) })
                    .semantics { contentDescription = "Página ${rail.named}" + if (alert) ", necesita atención" else "" },
                contentAlignment = Alignment.Center,
            ) {
                LineIcon(rail.glyph, if (on) Brand.noche900 else if (alert) Brand.frontal300 else Brand.papel300, 20.dp)
                if (alert) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset((-8).dp, 6.dp)
                            .size(8.dp)
                            .testTag("needs-dot")
                            .clip(CircleShape)
                            .background(Brand.frontal400),
                    )
                }
            }
        }
    }
}
