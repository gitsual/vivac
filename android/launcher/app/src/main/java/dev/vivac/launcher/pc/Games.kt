package dev.vivac.launcher.pc

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type
import org.json.JSONException
import org.json.JSONObject

/**
 * A game the computer publishes for streaming: [id] is the number Moonlight starts it by. [blocked] is what keeps it
 * from being played now, as the computer says it (null when nothing does), and [why] the detail behind it.
 */
data class PcGame(val id: String, val title: String, val blocked: String? = null, val why: String? = null)

/** The games the computer publishes, and the name ([host]) Moonlight knows that computer by; null when it says none. */
data class PcGames(val host: String?, val list: List<PcGame>)

/** What the computer says about its games (`n games`, `n cover`) and its TV mode (`n tele`). */
object GamesLink {
    private val ID = Regex("""^[0-9]{1,10}$""")

    fun known(id: String): Boolean = ID.matches(id)

    /** The games of an `n games`; null for a message that makes no sense. An entry with an odd id or no title is left out. */
    fun parse(json: String): PcGames? = try {
        val o = JSONObject(json)
        o.optJSONArray("g")?.let { all ->
            val list = (0 until all.length()).mapNotNull { all.optJSONObject(it) }
                .filter { known(it.optString("id")) && it.optString("t").isNotEmpty() }
                .map {
                    val blocked = it.optString("b").ifEmpty { null }
                    PcGame(it.optString("id"), it.optString("t"), blocked, blocked?.let { _ -> it.optString("w").ifEmpty { null } })
                }
            PcGames(o.optString("host").ifEmpty { null }, list)
        }
    } catch (_: JSONException) {
        null
    }

    /** A game's number and its cover (a small picture in base64), from an `n cover`; null without either. */
    fun cover(json: String): Pair<String, String>? = try {
        val o = JSONObject(json)
        (o.optString("id") to o.optString("d")).takeIf { known(it.first) && it.second.isNotEmpty() }
    } catch (_: JSONException) {
        null
    }

    /** Whether the TV mode is on, from an `n tele`; null for a message that does not say. */
    fun tele(json: String): Boolean? = try {
        JSONObject(json).let { if (it.has("on")) it.optBoolean("on") else null }
    } catch (_: JSONException) {
        null
    }
}

/** Starts a game of the computer in Moonlight, the app that shows the stream and sends the gamepad back. */
class GameStart(private val context: Context) {
    /** Asks Moonlight for game [id] on the computer it knows as [host]; false when Moonlight is not on this phone. */
    fun start(host: String, id: String): Boolean = try {
        context.startActivity(
            Intent(Intent.ACTION_DEFAULT).setComponent(ComponentName("com.limelight", "com.limelight.ShortcutTrampoline"))
                .putExtra("Name", host).putExtra("AppId", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

private val Field = RoundedCornerShape(12.dp)
private val Card = RoundedCornerShape(16.dp)

/** The page's entry to the games. */
@Composable
internal fun GamesButton(open: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Card).border(1.dp, Ink.borderControl, Card)
            .clickable(role = Role.Button, onClick = open).semantics { contentDescription = "Juegos del ordenador" }.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(Glyph.PC, Ink.text, 20.dp)
        Text("Juegos", style = Type.body, modifier = Modifier.weight(1f))
        LineIcon(Glyph.CHEV, Ink.textMuted, 20.dp)
    }
}

/**
 * The computer's games, to play on the phone: the list it publishes, each with its cover. A game starts in Moonlight
 * ([start], with the computer's name and the game's number), once the computer's TV mode is on: the screen turns it on
 * first ([send] takes the orders) and waits for the computer to say it is. With the mode on, it can be turned off here.
 */
@Composable
fun GamesScreen(model: Workspaces, online: Boolean, send: (String) -> Unit, start: (String, String) -> Boolean, onBack: () -> Unit) {
    val hasTele = model.caps?.tele == true
    val asked = remember { mutableSetOf<String>() }
    var waiting by remember { mutableStateOf<PcGame?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    // The blocked game whose reason is unfolded, by its number.
    var unfolded by remember { mutableStateOf<String?>(null) }
    val play = { game: PcGame ->
        val host = model.games?.host
        note = when {
            host == null -> "El ordenador no dice con qué nombre lo conoce Moonlight"
            start(host, game.id) -> null
            else -> "Falta Moonlight en el móvil, o no está emparejado con el ordenador"
        }
    }
    LaunchedEffect(online) {
        if (online) { send(Pad.gamesRequest()); if (hasTele) send(Pad.tele(null)) }
    }
    LaunchedEffect(model.games, online) {
        if (online) model.games?.list?.forEach { game -> if (asked.add(game.id)) Pad.cover(game.id)?.let(send) }
    }
    LaunchedEffect(model.teleN) {
        waiting?.let { game ->
            waiting = null
            if (model.tele == true) play(game) else note = "El modo tele no se encendió en el ordenador"
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(Field).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
                contentAlignment = Alignment.Center,
            ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
            Text("Juegos", Modifier.weight(1f), style = Type.section, maxLines = 1)
            if (hasTele && model.tele == true) Box(
                Modifier.heightIn(min = 48.dp).clip(Field).background(Brand.noche800).border(1.dp, Ink.borderControl, Field)
                    .clickable(enabled = online, role = Role.Button) { send(Pad.tele(false)) }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Apagar el modo tele", style = Type.label) }
        }
        val games = model.games
        val status = when {
            waiting != null -> "Encendiendo el modo tele…"
            games == null || (hasTele && model.tele == null) -> "Preguntando al ordenador…"
            games.list.isEmpty() -> "El ordenador no publica ningún juego"
            else -> note
        }
        if (status != null) Text(status, Modifier.padding(horizontal = 16.dp), style = Type.small)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            games?.list?.forEach { game ->
                val ready = online && waiting == null && (!hasTele || model.tele != null)
                val launch = { if (!hasTele || model.tele == true) play(game) else { note = null; waiting = game; send(Pad.tele(true)) } }
                val open = game.blocked != null && unfolded == game.id
                Column(Modifier.fillMaxWidth().clip(Card).border(1.dp, Ink.borderControl, Card)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 72.dp)
                            .then(
                                // A blocked game unfolds what blocks it instead of starting; that needs no computer.
                                if (game.blocked != null) Modifier.clickable(role = Role.Button) { unfolded = if (open) null else game.id }
                                    .semantics { contentDescription = "${game.title}, bloqueado: ${if (open) "ocultar el motivo" else "ver por qué"}" }
                                else Modifier.clickable(enabled = ready, role = Role.Button, onClick = launch),
                            )
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.alpha(if (game.blocked != null) 0.4f else 1f)) { Cover(model.covers[game.id]) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(game.title, style = Type.body, color = if (game.blocked != null) Ink.textMuted else Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (game.blocked != null) Text("Bloqueado · ${game.blocked}", style = Type.small, color = Ink.textMuted)
                        }
                        if (game.blocked != null) LineIcon(Glyph.CHEV, Ink.textMuted, 20.dp, Modifier.rotate(if (open) -90f else 90f))
                    }
                    if (open) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        game.why?.let { Text(it, style = Type.small) }
                        Box(
                            Modifier.heightIn(min = 48.dp).clip(Field).background(Brand.noche800).border(1.dp, Ink.borderControl, Field)
                                .clickable(enabled = ready, role = Role.Button, onClick = launch).padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text("Abrir igualmente", style = Type.label) }
                    }
                }
            }
        }
    }
}

/** A game's cover, 3:4 as the computer cuts it; an empty plate until it comes, or when it is no picture. */
@Composable
private fun Cover(data: String?) {
    val picture = remember(data) {
        data?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
    }
    val plate = Modifier.size(42.dp, 56.dp).clip(RoundedCornerShape(8.dp)).background(Brand.noche800)
    if (picture != null) Image(picture, null, plate, contentScale = ContentScale.Crop) else Box(plate)
}
