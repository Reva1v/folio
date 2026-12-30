@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.folio.edit.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.ToolDock
import app.folio.ui.Chip
import app.folio.ui.EditTokens
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Type
import app.folio.ui.glass
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/**
 * What stands at the bottom of the Excel editor, a whole `Editor.Tools()`: the explanation of an error, the formula bar
 * with hints and suggestions, and the keypad in the keyboard's place. [below] goes into the bar's card, for the tools
 * and the sheet tabs.
 */
@Composable
fun FormulaDock(
    bar: FormulaBar, modifier: Modifier = Modifier, other: (@Composable ColumnScope.() -> Unit)? = null,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val keypad = bar.editing && bar.numberPad
    LaunchedEffect(bar.editing, keypad, other != null) { if (!bar.editing || keypad || other != null) keyboard?.hide() }
    val panel: (@Composable ColumnScope.() -> Unit)? = if (keypad) {
        { Keypad(bar, Modifier.weight(1f)) }
    } else {
        other
    }
    ToolDock(modifier, panel) {
        if (other == null) bar.error?.let { ErrorCard(it) { bar.start() } }
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp))) {
            if (bar.editing) Hint(bar)
            BarRow(bar)
            if (bar.editing) Suggestions(bar)
            below()
        }
    }
}

@Composable
private fun BarRow(bar: FormulaBar) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) {
    Box(
        Modifier.widthIn(min = 46.dp).height(32.dp).clip(RoundedCornerShape(10.dp)).background(Folio.accentSoft).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(bar.label, color = Folio.accentText, style = Type.body, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    val name = stringResource(R.string.sheet_content)
    val shape = RoundedCornerShape(15.dp)
    val style = Type.body.copy(color = Folio.text, fontSize = 17.sp, lineHeight = 24.sp, fontFeatureSettings = "tnum")
    if (bar.editing) {
        Typing(
            bar, style,
            Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(Folio.surface).border(1.5.dp, Folio.accentText, shape)
                .padding(horizontal = 8.dp, vertical = 10.dp).semantics { contentDescription = name },
        )
        IconButton(Icons.Close, stringResource(R.string.sheet_cancel)) { bar.cancel() }
        IconButton(Icons.Check, stringResource(R.string.sheet_accept), Modifier.background(Folio.accent, RoundedCornerShape(16.dp)), Folio.onAccent) {
            bar.accept()
        }
    } else {
        Box(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).clickable(role = Role.Button) { bar.start() }
                .semantics { contentDescription = name }.padding(horizontal = 8.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) { Text(bar.display, style = style, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        bar.summary?.let {
            Text(it, Modifier.padding(end = 8.dp), Folio.text, style = Type.small, textAlign = TextAlign.End)
        }
    }
}

@Composable
private fun Typing(bar: FormulaBar, style: androidx.compose.ui.text.TextStyle, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val keypad = bar.numberPad
    val light = Folio.light
    val colouring = remember(bar, light) {
        OutputTransformation {
            bar.formulas.ranges(asCharSequence()).forEachIndexed { i, reference ->
                val colour = EditTokens.ranges[i % EditTokens.ranges.size]
                val look = if (light) {
                    SpanStyle(color = colour, background = colour.copy(alpha = .14f), fontWeight = FontWeight.SemiBold)
                } else {
                    SpanStyle(color = Color.White, background = colour, fontWeight = FontWeight.SemiBold)
                }
                addStyle(look, reference.start, reference.end)
            }
        }
    }
    // «Ввод» of a keyboard: one new line typed. Pasted lines stay, a cell may hold several
    val enter = remember(bar) {
        InputTransformation {
            val cursor = selection.min
            if (length == originalText.length + 1 && cursor > 0 && charAt(cursor - 1) == '\n') {
                revertAllChanges()
                bar.accept(down = true)
            }
        }
    }
    LaunchedEffect(keypad) {
        focus.requestFocus()
        if (!keypad) {
            // The input connection is made anew first
            delay(100)
            keyboard?.show()
        }
    }
    // With the keypad the field keeps its cursor and the system keyboard is never asked for
    InterceptPlatformTextInput({ request, next -> if (keypad) awaitCancellation() else next.startInputMethod(request) }) {
        BasicTextField(
            bar.input, modifier.focusRequester(focus), textStyle = style, inputTransformation = enter,
            outputTransformation = colouring, lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = !bar.formulas.isFormula(bar.input.text), showKeyboardOnFocus = !keypad),
            cursorBrush = SolidColor(Folio.accentText),
        )
    }
}

/** «СУММ(число1; число2; …) складывает числа» for the function around the cursor. */
@Composable
private fun Hint(bar: FormulaBar) {
    val hint = bar.formulas.hint(bar.input.text.toString(), bar.input.selection.max) ?: return
    val ink = Folio.text
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = ink, fontWeight = FontWeight.Bold)) { append(hint.function.russian) }
            append("(${hint.function.args}) ${hint.function.about}")
        },
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp), Folio.textDim,
        style = Type.body, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
    )
}

/** The switch of keyboards and the functions that fit. */
@Composable
private fun Suggestions(bar: FormulaBar) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Folio.lineSoft))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        val switch = stringResource(R.string.sheet_keyboard_switch)
        Box(Modifier.semantics(mergeDescendants = true) { contentDescription = switch }) {
            Chip(stringResource(if (bar.numberPad) R.string.sheet_keys_letters else R.string.sheet_keys_numbers), on = false) {
                bar.numberPad = !bar.numberPad
            }
        }
        if (bar.offers) {
            bar.formulas.suggest(bar.input.text.toString(), bar.input.selection.max).forEach { function ->
                Chip(function.russian, on = false) { bar.insert(function) }
            }
        }
    }
}

@Composable
private fun ErrorCard(error: FormulaError, onFix: () -> Unit) {
    val (title, text) = words(error)
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(Icons.Broken, null, Modifier.size(24.dp), Folio.danger)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), color = Folio.text, style = Type.body, fontWeight = FontWeight.SemiBold)
            Text(stringResource(text), color = Folio.textDim, style = Type.body, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Box(
            Modifier.height(48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onFix).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.sheet_fix), color = Folio.accentText, style = Type.body, fontWeight = FontWeight.SemiBold) }
    }
}

private fun words(error: FormulaError): Pair<Int, Int> = when (error) {
    FormulaError.DIVISION -> R.string.sheet_error_division to R.string.sheet_error_division_text
    FormulaError.NAME -> R.string.sheet_error_name to R.string.sheet_error_name_text
    FormulaError.REFERENCE -> R.string.sheet_error_reference to R.string.sheet_error_reference_text
    FormulaError.VALUE -> R.string.sheet_error_value to R.string.sheet_error_value_text
    FormulaError.NOT_AVAILABLE -> R.string.sheet_error_not_available to R.string.sheet_error_not_available_text
    FormulaError.NUMBER -> R.string.sheet_error_number to R.string.sheet_error_number_text
    FormulaError.NULL -> R.string.sheet_error_null to R.string.sheet_error_null_text
    FormulaError.CIRCULAR -> R.string.sheet_error_circular to R.string.sheet_error_circular_text
    FormulaError.NO_CONVERGENCE -> R.string.sheet_error_no_convergence to R.string.sheet_error_no_convergence_text
    FormulaError.BRACKETS -> R.string.sheet_error_brackets to R.string.sheet_error_brackets_text
    FormulaError.CHARACTER -> R.string.sheet_error_character to R.string.sheet_error_character_text
    FormulaError.ARGUMENT -> R.string.sheet_error_argument to R.string.sheet_error_argument_text
    FormulaError.OPERATOR -> R.string.sheet_error_operator to R.string.sheet_error_operator_text
    FormulaError.UNFINISHED -> R.string.sheet_error_unfinished to R.string.sheet_error_unfinished_text
    FormulaError.OTHER -> R.string.sheet_error_other to R.string.sheet_error_other_text
}
