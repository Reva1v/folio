package app.folio.exact.edit

import org.json.JSONObject

/**
 * A command of LibreOffice without its «.uno:», for example `Uno("StyleApply", mapOf("Style" to UnoArg.text("Heading 1"),
 * "FamilyName" to UnoArg.text("ParagraphStyles")))`. Only commands of [UnoCatalog] get to the engine: one that opens a
 * dialog may end the process.
 */
class Uno(val name: String, val args: Map<String, UnoArg> = emptyMap()) {
    internal fun json(): String? {
        if (args.isEmpty()) return null
        val json = JSONObject()
        for ((name, arg) in args) json.put(name, JSONObject().put("type", arg.type).put("value", arg.value))
        return json.toString()
    }
}

/** A value of a [Uno] command. [value] is a string, or JSON for the types that need it. */
class UnoArg(val type: String, val value: Any) {
    companion object {
        fun text(value: String) = UnoArg("string", value)
        fun number(value: Long) = UnoArg("long", value.toString())
        fun flag(value: Boolean) = UnoArg("boolean", value.toString())
        fun real(value: Double) = UnoArg("float", value.toString())
    }
}

/**
 * Every command that may be sent, with the names of its arguments. Each was run in LibreOffice 26.2.7.3 with these
 * arguments and its effect seen (`specs/003-editing/probe`). Try a new one there before adding it here.
 */
object UnoCatalog {
    private val commands: Map<String, Set<String>> = buildMap {
        fun plain(vararg names: String) = names.forEach { put(it, emptySet()) }
        fun with(name: String, vararg args: String) = put(name, args.toSet())

        // Everywhere
        plain("Undo", "Redo", "SelectAll", "Delete")
        with("InsertGraphic", "FileName")
        with(
            "ExecuteSearch",
            "SearchItem.SearchString", "SearchItem.ReplaceString", "SearchItem.Backward", "SearchItem.Command",
            "SearchItem.SearchStartPointX", "SearchItem.SearchStartPointY",
        )

        // Letters and paragraphs
        plain("Bold", "Italic", "Underline", "Strikeout", "SubScript", "SuperScript", "ResetAttributes")
        with("Color", "Color")
        with("CharBackColor", "CharBackColor")
        with("CharFontName", "CharFontName.FamilyName")
        with("FontHeight", "FontHeight.Height")
        plain(
            "LeftPara", "CenterPara", "RightPara", "JustifyPara", "SpacePara1", "SpacePara15", "SpacePara2",
            "IncrementIndent", "DecrementIndent", "DefaultBullet", "DefaultNumbering",
        )
        with("StyleApply", "Style", "FamilyName")

        // Word. Rows and columns also belong to tables and to Excel.
        plain("GoToStartOfDoc", "GoToEndOfDoc", "InsertPagebreak", "DeleteTable")
        with("InsertTable", "Columns", "Rows")
        with("SetHyperlink", "Hyperlink.Text", "Hyperlink.URL")
        plain(
            "InsertRowsAfter", "InsertRowsBefore", "InsertColumnsAfter", "InsertColumnsBefore", "DeleteRows",
            "DeleteColumns",
        )

        // Cells. MergeCells over more than one filled cell asks in a dialog, which is closed: nothing happens.
        with("GoToCell", "ToPoint")
        with("EnterString", "StringName")
        with("AutoFill", "EndCell")
        plain("ClearContents", "FillDown", "MergeCells", "ToggleMergeCells")
        with("BackgroundColor", "BackgroundColor")
        with("SetBorderStyle", "OuterBorder", "InnerBorder")
        plain("AlignLeft", "AlignHorizontalCenter", "AlignRight")
        plain(
            "NumberFormatDecimal", "NumberFormatCurrency", "NumberFormatPercent", "NumberFormatDate",
            "NumberFormatIncDecimals", "NumberFormatDecDecimals",
        )
        with("NumberFormatValue", "NumberFormatValue")
        plain("NumberFormatStandard", "WrapText")
        // In hundredths of a millimetre; Column counts from 1.
        with("ColumnWidth", "ColumnWidth", "Column")
        plain(
            "HideRow", "HideColumn", "ShowRow", "ShowColumn", "SortAscending", "SortDescending", "DataFilterAutoFilter",
        )
        with("DataSort", "ByRows", "HasHeader", "Col1", "Ascending1")

        // Sheets: Index counts from 1
        with("Insert", "Name", "Index")
        with("Name", "Name", "Index")
        with("Remove", "Index")
        with("Move", "Copy", "UseCurrentDocument", "Index")
        with("Show", "aTableName")
        plain("DuplicateSheet", "Hide")

        // Slides and objects
        plain("InsertPage", "DuplicatePage", "DeletePage")
        // 0 title slide, 1 title and content, 3 two contents, 19 title only, 20 blank
        with("AssignLayout", "WhatLayout")
        plain("Grow", "Shrink", "Copy", "Paste")
        plain("Text?CreateDirectly:bool=true", "Line?CreateDirectly:bool=true", "SelectObject")
        for (shape in listOf("BasicShapes.rectangle", "BasicShapes.ellipse", "ArrowShapes.right-arrow")) {
            with(shape, "CreateDirectly")
        }
        with("FillColor", "FillColor")
        with("XLineColor", "XLineColor")
        plain("Forward", "Backward", "BringToFront", "SendToBack")
        with(
            TRANSFORM, "TransformPosX", "TransformPosY", "TransformWidth", "TransformHeight",
            "TransformRotationDeltaAngle", "TransformRotationX", "TransformRotationY",
        )
    }

    /** What [OfficeSession.ask] may ask, before any «?». */
    private val questions = setOf(
        "StyleApply", "CharFontName", "Undo", "Redo", "SheetGeometryData", "ViewRowColumnHeaders", "ReadOnly",
    )

    /** @throws IllegalArgumentException for a command that has not been tried, or tried with other arguments */
    internal fun check(command: Uno) {
        val allowed = requireNotNull(commands[command.name]) { "${command.name} is not in UnoCatalog" }
        val unknown = command.args.keys - allowed
        require(unknown.isEmpty()) { "${command.name} was not tried with $unknown" }
        if (command.name == TRANSFORM) {
            val turns = command.args.keys.count { "Rotation" in it }
            // Turning together with moving ended the process.
            require(turns == 0 || turns == command.args.size) { "turning and moving are two commands" }
        }
    }

    internal fun checkQuestion(command: String) {
        val name = command.removePrefix(".uno:").substringBefore('?')
        require(command.startsWith(".uno:") && name in questions) { "$command is not in UnoCatalog" }
    }

    private const val TRANSFORM = "TransformDialog"
}
