package app.folio.edit.office

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import app.folio.exact.edit.OfficeEvent
import kotlin.math.hypot
import org.json.JSONException
import org.json.JSONObject

/**
 * The selected picture, shape or chart. [area] is what the engine reports, for a turned object the box around it;
 * [frame] is the object before turning and [angle] its turn, clockwise on the screen, in degrees. All in twips. [type]
 * is LibreOffice's SdrObjKind, [UNKNOWN] where it does not say.
 */
class ObjectTarget(val area: IntRect, val frame: Rect, val angle: Float, val type: Int) {
    /** A picture or a chart keeps its proportions when resized by a corner. */
    val keepsShape get() = type == GRAPHIC || type == OLE

    internal fun with(frame: Rect, angle: Float) = ObjectTarget(area, frame, angle, type)

    companion object {
        const val UNKNOWN = -1
        const val GRAPHIC = 22
        const val OLE = 23

        internal fun of(event: OfficeEvent.Object): ObjectTarget? {
            val area = event.area ?: return null
            val type = try {
                JSONObject(event.json).optInt("type", UNKNOWN)
            } catch (_: JSONException) {
                UNKNOWN
            }
            val box = Rect(area.left.toFloat(), area.top.toFloat(), area.right.toFloat(), area.bottom.toFloat())
            if (event.angle % 36000 == 0) return ObjectTarget(area, box, 0f, type)
            // The engine counts counterclockwise, in hundredths.
            val angle = -event.angle / 100f
            val corners = corners(event.json) ?: return ObjectTarget(area, box, 0f, type)
            val (topLeft, topRight, bottomLeft) = corners
            val width = hypot(topRight.x - topLeft.x, topRight.y - topLeft.y)
            val height = hypot(bottomLeft.x - topLeft.x, bottomLeft.y - topLeft.y)
            val centre = box.center
            val frame = Rect(centre.x - width / 2, centre.y - height / 2, centre.x + width / 2, centre.y + height / 2)
            return ObjectTarget(area, frame, angle, type)
        }

        /** The turned corners, from the handles of kinds 1 (top left), 3 (top right) and 6 (bottom left). */
        private fun corners(json: String): Triple<Offset, Offset, Offset>? = try {
            val handles = JSONObject(json).getJSONObject("handles").getJSONObject("kinds").getJSONObject("rectangle")
            fun at(kind: String): Offset {
                val point = handles.getJSONArray(kind).getJSONObject(0).getJSONObject("point")
                return Offset(point.getString("x").toFloat(), point.getString("y").toFloat())
            }
            Triple(at("1"), at("3"), at("6"))
        } catch (_: JSONException) {
            null
        } catch (_: NumberFormatException) {
            null
        }
    }
}
