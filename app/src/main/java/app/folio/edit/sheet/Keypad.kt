package app.folio.edit.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Type

/** A key shows [sign] and types [types]; [name] is what TalkBack reads instead of the sign. */
private class Key(val sign: String, val types: String = sign, val name: Int? = null, val digit: Boolean = false)

private fun digit(sign: String) = Key(sign, digit = true)

private val rows = listOf(
    listOf(digit("7"), digit("8"), digit("9"), Key("÷", "/", R.string.sheet_divide), Key("(")),
    listOf(digit("4"), digit("5"), digit("6"), Key("×", "*", R.string.sheet_multiply), Key(")"), Key(";")),
    listOf(digit("1"), digit("2"), digit("3"), Key("−", "-", R.string.sheet_minus), Key(":"), Key("%")),
    listOf(Key("="), digit("0"), digit(","), Key("+", name = R.string.sheet_plus)),
)

/** The number keypad of a cell (XlNum): digits, the signs of a formula, «Ввод и вниз». Six keys in a row. */
@Composable
fun Keypad(bar: FormulaBar, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth()) {
    rows.forEachIndexed { i, keys ->
        Row(Modifier.fillMaxWidth().weight(1f, fill = false).height(60.dp)) {
            keys.forEach { key ->
                val name = key.name?.let { stringResource(it) }
                Cap(if (key.digit) Folio.key else Folio.keyDim, name, { bar.type(key.types) }) {
                    Text(key.sign, color = Folio.text, style = Type.large, fontSize = 22.sp)
                }
            }
            if (i == 0) IconCap(Icons.Backspace, stringResource(R.string.sheet_erase), Folio.keyDim, Folio.text) { bar.erase() }
            if (i == rows.lastIndex) {
                IconCap(Icons.Enter, stringResource(R.string.sheet_accept_down), Folio.accent, Folio.onAccent, span = 2f) { bar.accept(down = true) }
            }
        }
    }
}

@Composable
private fun RowScope.Cap(ground: Color, name: String?, onClick: () -> Unit, span: Float = 1f, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        Modifier.weight(span).fillMaxHeight().padding(3.dp).clip(shape).background(ground)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (name != null) contentDescription = name },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun RowScope.IconCap(icon: ImageVector, name: String, ground: Color, ink: Color, span: Float = 1f, onClick: () -> Unit) =
    Cap(ground, null, onClick, span) { Icon(icon, name, Modifier.size(24.dp), ink) }
