package app.folio.edit.sheet

import app.folio.exact.edit.OfficeCellContent
import app.folio.exact.edit.OfficeEvent
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeSession
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The formula bar's cells over a workbook open in the engine. The other way, the editor hands every event of
 * [OfficeSession.events] to [on]. [failed] is told when the engine could not do what was asked.
 */
class SessionCells(
    private val session: OfficeSession,
    private val scope: CoroutineScope,
    private val failed: (OfficeException) -> Unit,
) : SheetCells {
    override fun enter(part: Int, address: String, content: String) =
        at(part, address, Uno("EnterString", mapOf("StringName" to UnoArg.text(content))))

    override fun moveDown(part: Int, address: String) = at(part, below(address))

    override fun clear(part: Int, address: String) = at(part, address, Uno("ClearContents"))

    override fun read(answer: (OfficeCellContent?) -> Unit) {
        // Not at once: what the caller sends after this in the same turn of the main thread goes first.
        scope.launch(Dispatchers.Main) {
            answer(
                try {
                    session.cell()
                } catch (error: OfficeException) {
                    failed(error)
                    null
                },
            )
        }
    }

    /** Turns to the sheet, goes to [address], then does [command] there. */
    private fun at(part: Int, address: String, command: Uno? = null) {
        send { session.setPart(part) }
        send { session.run(Uno("GoToCell", mapOf("ToPoint" to UnoArg.text(address)))) }
        if (command != null) send { session.run(command) }
    }

    /**
     * Sends [request] before returning, so that the engine gets everything in the order of the calls, a tap or a save
     * that the caller makes next included; only the answers are waited for later. The session sends before it first
     * suspends, hence the undispatched start.
     */
    private fun send(request: suspend () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                request()
            } catch (error: OfficeException) {
                failed(error)
            }
        }
    }

    private fun below(address: String): String {
        val digits = address.takeLastWhile { it.isDigit() }
        val row = digits.toIntOrNull() ?: return address
        return address.dropLast(digits.length) + (row + 1).coerceAtMost(Formulas.MAX_ROW)
    }
}

/** What the bar takes of the engine's events. */
fun FormulaBar.on(event: OfficeEvent) {
    when (event) {
        is OfficeEvent.Cell -> onCell(event.address)
        is OfficeEvent.Formula -> onFormula(event.text)
        is OfficeEvent.Shown -> onShown(event.text)
        is OfficeEvent.Parts -> onPart(event.current)
        else -> Unit
    }
}
