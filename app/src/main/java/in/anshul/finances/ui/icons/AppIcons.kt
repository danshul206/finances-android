package `in`.anshul.finances.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.unit.dp

/**
 * The app's own line icons, drawn on a 24 grid with a 1.8 stroke and round ends,
 * so they sit well next to Google Sans.
 */
private class Pen(val b: ImageVector.Builder) {
    private val ink = SolidColor(Color.Black)

    fun path(block: PathBuilder.() -> Unit) {
        b.addPath(
            pathData = PathData(block), fill = null, stroke = ink, strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }

    fun fill(block: PathBuilder.() -> Unit) {
        b.addPath(pathData = PathData(block), fill = ink, stroke = null)
    }

    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = path { moveTo(x1, y1); lineTo(x2, y2) }

    fun poly(vararg p: Float, closed: Boolean = false) = path {
        moveTo(p[0], p[1])
        var i = 2
        while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 }
        if (closed) close()
    }

    fun circle(cx: Float, cy: Float, r: Float) = path { circleTo(cx, cy, r) }

    fun dot(cx: Float, cy: Float, r: Float = 1.15f) = fill { circleTo(cx, cy, r) }

    fun rrect(x: Float, y: Float, w: Float, h: Float, r: Float) = path {
        moveTo(x + r, y)
        lineTo(x + w - r, y)
        arcTo(r, r, 0f, false, true, x + w, y + r)
        lineTo(x + w, y + h - r)
        arcTo(r, r, 0f, false, true, x + w - r, y + h)
        lineTo(x + r, y + h)
        arcTo(r, r, 0f, false, true, x, y + h - r)
        lineTo(x, y + r)
        arcTo(r, r, 0f, false, true, x + r, y)
        close()
    }

    private fun PathBuilder.circleTo(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        close()
    }
}

private fun icon(name: String, draw: Pen.() -> Unit): ImageVector {
    val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    Pen(b).draw()
    return b.build()
}

object AppIcons {
    val Home = icon("home") {
        path { moveTo(4.5f, 10.5f); lineTo(12f, 4.5f); lineTo(19.5f, 10.5f); lineTo(19.5f, 18f); arcTo(2f, 2f, 0f, false, true, 17.5f, 20f); lineTo(6.5f, 20f); arcTo(2f, 2f, 0f, false, true, 4.5f, 18f); close() }
        path { moveTo(10f, 20f); lineTo(10f, 15f); lineTo(14f, 15f); lineTo(14f, 20f) }
    }
    val History = icon("history") {
        rrect(5f, 3.5f, 14f, 17f, 2.5f)
        line(8.5f, 8.5f, 15.5f, 8.5f); line(8.5f, 12f, 15.5f, 12f); line(8.5f, 15.5f, 12.5f, 15.5f)
    }
    val Wallet = icon("wallet") {
        rrect(3.5f, 6.5f, 17f, 13f, 3f)
        path { moveTo(6f, 6.5f); lineTo(15.2f, 4.1f); arcTo(1.5f, 1.5f, 0f, false, true, 17f, 5.5f); lineTo(17f, 6.5f) }
        rrect(14.5f, 11f, 6f, 4f, 2f)
        dot(16.8f, 13f, 0.9f)
    }
    val Plan = icon("plan") {
        rrect(4f, 5.5f, 16f, 14.5f, 3f)
        line(4f, 10f, 20f, 10f); line(8.5f, 3.5f, 8.5f, 7f); line(15.5f, 3.5f, 15.5f, 7f)
        poly(9f, 15f, 11f, 17f, 15f, 13f)
    }
    val Calendar = icon("calendar") {
        rrect(4f, 5.5f, 16f, 14.5f, 3f)
        line(4f, 10f, 20f, 10f); line(8.5f, 3.5f, 8.5f, 7f); line(15.5f, 3.5f, 15.5f, 7f)
        dot(8.5f, 14f); dot(12f, 14f); dot(15.5f, 14f)
    }
    val Settings = icon("settings") {
        line(4f, 7.5f, 9f, 7.5f); circle(11.5f, 7.5f, 2.3f); line(14f, 7.5f, 20f, 7.5f)
        line(4f, 16.5f, 12f, 16.5f); circle(14.5f, 16.5f, 2.3f); line(17f, 16.5f, 20f, 16.5f)
    }
    val Add = icon("add") { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
    val Edit = icon("edit") {
        path { moveTo(14.5f, 5.5f); lineTo(18.5f, 9.5f); lineTo(9f, 19f); lineTo(5f, 19f); lineTo(5f, 15f); close() }
        line(12.5f, 7.5f, 16.5f, 11.5f)
    }
    val Delete = icon("delete") {
        line(4.5f, 7f, 19.5f, 7f)
        path { moveTo(9.5f, 7f); lineTo(9.5f, 5.2f); arcTo(1.2f, 1.2f, 0f, false, true, 10.7f, 4f); lineTo(13.3f, 4f); arcTo(1.2f, 1.2f, 0f, false, true, 14.5f, 5.2f); lineTo(14.5f, 7f) }
        path { moveTo(6.5f, 7f); lineTo(7.4f, 18.2f); arcTo(2f, 2f, 0f, false, false, 9.4f, 20f); lineTo(14.6f, 20f); arcTo(2f, 2f, 0f, false, false, 16.6f, 18.2f); lineTo(17.5f, 7f) }
        line(10.3f, 10.5f, 10.3f, 16f); line(13.7f, 10.5f, 13.7f, 16f)
    }
    val Check = icon("check") { poly(5f, 12.5f, 10f, 17.5f, 19f, 7f) }
    val Close = icon("close") { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
    val Back = icon("back") { line(19f, 12f, 5f, 12f); poly(11f, 6f, 5f, 12f, 11f, 18f) }
    val Chevron = icon("chevron") { poly(9.5f, 6f, 15.5f, 12f, 9.5f, 18f) }
    val ChevronDown = icon("chevron_down") { poly(6f, 9.5f, 12f, 15.5f, 18f, 9.5f) }
    val Search = icon("search") { circle(10.5f, 10.5f, 6f); line(15f, 15f, 19.5f, 19.5f) }
    val Sync = icon("sync") {
        path { moveTo(18.8f, 9.2f); arcTo(7.2f, 7.2f, 0f, false, false, 5.6f, 8.3f) }
        poly(19f, 4.8f, 19f, 9.3f, 14.5f, 9.3f)
        path { moveTo(5.2f, 14.8f); arcTo(7.2f, 7.2f, 0f, false, false, 18.4f, 15.7f) }
        poly(5f, 19.2f, 5f, 14.7f, 9.5f, 14.7f)
    }
    val Bell = icon("bell") {
        path { moveTo(6f, 16.5f); lineTo(6f, 11f); arcTo(6f, 6f, 0f, false, true, 18f, 11f); lineTo(18f, 16.5f); lineTo(19.5f, 18f); lineTo(4.5f, 18f); close() }
        line(10f, 20.5f, 14f, 20.5f)
    }
    val Lock = icon("lock") {
        rrect(5f, 10.5f, 14f, 10f, 2.5f)
        path { moveTo(8f, 10.5f); lineTo(8f, 8f); arcTo(4f, 4f, 0f, false, true, 16f, 8f); lineTo(16f, 10.5f) }
        dot(12f, 15.5f, 1.3f)
    }
    val Message = icon("message") {
        path {
            moveTo(5f, 5f); lineTo(19f, 5f); arcTo(2f, 2f, 0f, false, true, 21f, 7f); lineTo(21f, 15f); arcTo(2f, 2f, 0f, false, true, 19f, 17f)
            lineTo(10f, 17f); lineTo(6f, 20.5f); lineTo(6f, 17f); lineTo(5f, 17f); arcTo(2f, 2f, 0f, false, true, 3f, 15f); lineTo(3f, 7f)
            arcTo(2f, 2f, 0f, false, true, 5f, 5f); close()
        }
        line(7.5f, 9.5f, 16.5f, 9.5f); line(7.5f, 13f, 13f, 13f)
    }
    val Phone = icon("phone") { rrect(7f, 3f, 10f, 18f, 2.5f); line(10.5f, 18f, 13.5f, 18f) }
    val Battery = icon("battery") { rrect(3.5f, 8f, 15f, 8f, 2f); line(21f, 11f, 21f, 13f); line(7f, 11f, 7f, 13f); line(10f, 11f, 10f, 13f) }
    val Cloud = icon("cloud") {
        path {
            moveTo(7f, 18.5f); arcTo(4f, 4f, 0f, false, true, 6.6f, 10.5f); arcTo(5.5f, 5.5f, 0f, false, true, 17.2f, 9f)
            arcTo(4.75f, 4.75f, 0f, false, true, 17.5f, 18.5f); close()
        }
    }
    val Info = icon("info") { circle(12f, 12f, 8.5f); line(12f, 11f, 12f, 16f); dot(12f, 8f) }
    val Warning = icon("warning") {
        path { moveTo(12f, 4.5f); lineTo(20.5f, 19f); lineTo(3.5f, 19f); close() }
        line(12f, 10f, 12f, 14f); dot(12f, 16.6f)
    }
    val Filter = icon("filter") { path { moveTo(4.5f, 5.5f); lineTo(19.5f, 5.5f); lineTo(13.7f, 12.5f); lineTo(13.7f, 18f); lineTo(10.3f, 19.5f); lineTo(10.3f, 12.5f); close() } }

    // Accounts
    val Bank = icon("bank") {
        poly(3.5f, 9.5f, 12f, 4f, 20.5f, 9.5f, closed = true)
        line(6f, 12f, 6f, 17f); line(10f, 12f, 10f, 17f); line(14f, 12f, 14f, 17f); line(18f, 12f, 18f, 17f)
        line(3.5f, 20f, 20.5f, 20f)
    }
    val Card = icon("card") { rrect(3f, 5.5f, 18f, 13f, 2.5f); line(3f, 10f, 21f, 10f); line(6.5f, 15f, 10f, 15f) }
    val Rupee = icon("rupee") {
        circle(12f, 12f, 8.5f)
        line(8.8f, 8f, 15.2f, 8f); line(8.8f, 10.8f, 15.2f, 10.8f)
        path { moveTo(10.3f, 8f); lineTo(11f, 8f); arcTo(2.8f, 2.8f, 0f, false, true, 11f, 13.6f); lineTo(9.6f, 13.6f); lineTo(14.2f, 17f) }
    }
    val Percent = icon("percent") { rrect(3.5f, 3.5f, 17f, 17f, 4.5f); circle(9f, 9f, 1.7f); circle(15f, 15f, 1.7f); line(16f, 8f, 8f, 16f) }
    val Cash = icon("cash") { rrect(3f, 6.5f, 18f, 11f, 2f); circle(12f, 12f, 2.5f); dot(6.5f, 12f, 0.9f); dot(17.5f, 12f, 0.9f) }
    val Person = icon("person") {
        circle(9f, 8f, 3.2f)
        path { moveTo(3.5f, 19.5f); arcTo(5.5f, 5.5f, 0f, false, true, 14.5f, 19.5f) }
        line(14.5f, 12.5f, 20.5f, 12.5f); poly(18f, 10f, 20.5f, 12.5f, 18f, 15f)
    }

    // Money movement
    val In = icon("in") {
        line(12f, 4f, 12f, 14f); poly(8f, 10f, 12f, 14f, 16f, 10f)
        path { moveTo(4.5f, 14.5f); lineTo(4.5f, 17.5f); arcTo(2f, 2f, 0f, false, false, 6.5f, 19.5f); lineTo(17.5f, 19.5f); arcTo(2f, 2f, 0f, false, false, 19.5f, 17.5f); lineTo(19.5f, 14.5f) }
    }
    val Out = icon("out") {
        line(12f, 14f, 12f, 4f); poly(8f, 8f, 12f, 4f, 16f, 8f)
        path { moveTo(4.5f, 14.5f); lineTo(4.5f, 17.5f); arcTo(2f, 2f, 0f, false, false, 6.5f, 19.5f); lineTo(17.5f, 19.5f); arcTo(2f, 2f, 0f, false, false, 19.5f, 17.5f); lineTo(19.5f, 14.5f) }
    }
    val Transfer = icon("transfer") {
        line(5f, 8.5f, 19f, 8.5f); poly(15.5f, 5f, 19f, 8.5f, 15.5f, 12f)
        line(19f, 15.5f, 5f, 15.5f); poly(8.5f, 12f, 5f, 15.5f, 8.5f, 19f)
    }

    // Categories
    val Basket = icon("basket") {
        path { moveTo(4f, 9.5f); lineTo(20f, 9.5f); lineTo(18.4f, 17.8f); arcTo(2f, 2f, 0f, false, true, 16.4f, 19.5f); lineTo(7.6f, 19.5f); arcTo(2f, 2f, 0f, false, true, 5.6f, 17.8f); close() }
        line(8f, 9.5f, 11f, 4.5f); line(16f, 9.5f, 13f, 4.5f)
        line(12f, 12.5f, 12f, 16.5f); line(8.7f, 12.5f, 9.1f, 16.5f); line(15.3f, 12.5f, 14.9f, 16.5f)
    }
    val Cup = icon("cup") {
        path { moveTo(5f, 9f); lineTo(16f, 9f); lineTo(16f, 14f); arcTo(4.5f, 4.5f, 0f, false, true, 11.5f, 18.5f); lineTo(9.5f, 18.5f); arcTo(4.5f, 4.5f, 0f, false, true, 5f, 14f); close() }
        path { moveTo(16f, 10.5f); lineTo(17.5f, 10.5f); arcTo(2f, 2f, 0f, false, true, 17.5f, 14.5f); lineTo(16f, 14.5f) }
        line(8.5f, 4.5f, 8.5f, 6.5f); line(12.5f, 4.5f, 12.5f, 6.5f)
    }
    val Receipt = icon("receipt") {
        path {
            moveTo(6f, 3.5f); lineTo(18f, 3.5f); lineTo(18f, 20.5f); lineTo(16f, 19.2f); lineTo(14f, 20.5f); lineTo(12f, 19.2f)
            lineTo(10f, 20.5f); lineTo(8f, 19.2f); lineTo(6f, 20.5f); close()
        }
        line(9f, 8.5f, 15f, 8.5f); line(9f, 12f, 15f, 12f); line(9f, 15.5f, 12.5f, 15.5f)
    }
    val Play = icon("play") { rrect(3.5f, 5f, 17f, 14f, 3f); path { moveTo(10.5f, 9.3f); lineTo(10.5f, 14.7f); lineTo(15f, 12f); close() } }
    val Bag = icon("bag") {
        path { moveTo(5.5f, 8f); lineTo(18.5f, 8f); lineTo(17.6f, 18.4f); arcTo(2f, 2f, 0f, false, true, 15.6f, 20.2f); lineTo(8.4f, 20.2f); arcTo(2f, 2f, 0f, false, true, 6.4f, 18.4f); close() }
        path { moveTo(9f, 10.5f); lineTo(9f, 7f); arcTo(3f, 3f, 0f, false, true, 15f, 7f); lineTo(15f, 10.5f) }
    }
    val Gamepad = icon("gamepad") {
        path {
            moveTo(7.5f, 7.5f); lineTo(16.5f, 7.5f); arcTo(4.5f, 4.5f, 0f, false, true, 20.9f, 12.9f); lineTo(20.3f, 15.9f)
            arcTo(2.4f, 2.4f, 0f, false, true, 16.3f, 17.1f); lineTo(14f, 15.5f); lineTo(10f, 15.5f); lineTo(7.7f, 17.1f)
            arcTo(2.4f, 2.4f, 0f, false, true, 3.7f, 15.9f); lineTo(3.1f, 12.9f); arcTo(4.5f, 4.5f, 0f, false, true, 7.5f, 7.5f); close()
        }
        line(8f, 10.3f, 8f, 13.3f); line(6.5f, 11.8f, 9.5f, 11.8f)
        dot(15.2f, 10.8f, 0.95f); dot(17f, 12.8f, 0.95f)
    }
    val Heart = icon("heart") {
        path {
            moveTo(12f, 19.5f); curveTo(5f, 15f, 3.5f, 11.5f, 4.6f, 8.6f); arcTo(4.2f, 4.2f, 0f, false, true, 12f, 7.6f)
            arcTo(4.2f, 4.2f, 0f, false, true, 19.4f, 8.6f); curveTo(20.5f, 11.5f, 19f, 15f, 12f, 19.5f); close()
        }
    }
    val Scissors = icon("scissors") {
        circle(6.5f, 17.5f, 2.3f); circle(17.5f, 17.5f, 2.3f)
        line(8.2f, 15.9f, 16f, 4.5f); line(15.8f, 15.9f, 8f, 4.5f)
    }
    val Pin = icon("pin") {
        path { moveTo(12f, 20.5f); curveTo(8f, 16f, 6f, 13f, 6f, 10f); arcTo(6f, 6f, 0f, false, true, 18f, 10f); curveTo(18f, 13f, 16f, 16f, 12f, 20.5f); close() }
        circle(12f, 10f, 2.2f)
    }
    val People = icon("people") {
        circle(9f, 8.5f, 3f)
        path { moveTo(3.5f, 19f); arcTo(5.5f, 5.5f, 0f, false, true, 14.5f, 19f) }
        circle(16.5f, 9.5f, 2.4f)
        path { moveTo(15.8f, 14.1f); arcTo(4.5f, 4.5f, 0f, false, true, 21f, 18.5f) }
    }
    val More = icon("more") { circle(12f, 12f, 8.5f); dot(8.5f, 12f); dot(12f, 12f); dot(15.5f, 12f) }
    val Briefcase = icon("briefcase") {
        rrect(3.5f, 7.5f, 17f, 12f, 2.5f)
        path { moveTo(9f, 7.5f); lineTo(9f, 6f); arcTo(1.5f, 1.5f, 0f, false, true, 10.5f, 4.5f); lineTo(13.5f, 4.5f); arcTo(1.5f, 1.5f, 0f, false, true, 15f, 6f); lineTo(15f, 7.5f) }
        line(3.5f, 12.5f, 20.5f, 12.5f)
    }
    val Gift = icon("gift") {
        rrect(4f, 9f, 16f, 4f, 1.5f); path { moveTo(5.5f, 13f); lineTo(5.5f, 18.5f); arcTo(1.5f, 1.5f, 0f, false, false, 7f, 20f); lineTo(17f, 20f); arcTo(1.5f, 1.5f, 0f, false, false, 18.5f, 18.5f); lineTo(18.5f, 13f) }
        line(12f, 9f, 12f, 20f)
        path { moveTo(12f, 9f); curveTo(10f, 5f, 7f, 5.5f, 8f, 7.5f); curveTo(8.6f, 8.6f, 10.5f, 9f, 12f, 9f) }
        path { moveTo(12f, 9f); curveTo(14f, 5f, 17f, 5.5f, 16f, 7.5f); curveTo(15.4f, 8.6f, 13.5f, 9f, 12f, 9f) }
    }
    val Undo = icon("undo") {
        poly(8.5f, 5f, 4.5f, 9f, 8.5f, 13f)
        path { moveTo(4.5f, 9f); lineTo(14f, 9f); arcTo(5.5f, 5.5f, 0f, false, true, 14f, 20f); lineTo(9f, 20f) }
    }
    val Spark = icon("spark") {
        path { moveTo(12f, 3.5f); curveTo(12.6f, 8.6f, 15.4f, 11.4f, 20.5f, 12f); curveTo(15.4f, 12.6f, 12.6f, 15.4f, 12f, 20.5f); curveTo(11.4f, 15.4f, 8.6f, 12.6f, 3.5f, 12f); curveTo(8.6f, 11.4f, 11.4f, 8.6f, 12f, 3.5f); close() }
    }

    fun category(name: String): ImageVector = when (name) {
        "Groceries and fuel" -> Basket
        "Food outside" -> Cup
        "Bills" -> Receipt
        "Subscriptions" -> Play
        "Shopping" -> Bag
        "Games" -> Gamepad
        "Health" -> Heart
        "Personal care" -> Scissors
        "Travel" -> Pin
        "Family and friends" -> People
        "Fees and charges" -> Percent
        "Salary" -> Briefcase
        "Freelance" -> Briefcase
        "Refund" -> Undo
        "Cashback" -> Gift
        "Other income" -> In
        else -> More
    }

    val Fingerprint = icon("fingerprint") {
        path { moveTo(5.6f, 7.6f); arcTo(8f, 8f, 0f, false, true, 18.4f, 7.6f) }
        path { moveTo(4.4f, 15.4f); arcTo(9f, 9f, 0f, false, true, 4.6f, 10.6f) }
        path { moveTo(19.4f, 10.6f); curveToRelative(0.5f, 1.6f, 0.6f, 3.4f, 0.4f, 5f) }
        path {
            moveTo(7.4f, 19.4f); curveTo(8f, 17.6f, 8.2f, 15.4f, 8.2f, 13f)
            arcTo(3.8f, 3.8f, 0f, false, true, 15.8f, 13f); curveToRelative(0f, 2.6f, -0.3f, 5f, -1.1f, 7.2f)
        }
        path { moveTo(12f, 13f); curveToRelative(0f, 3f, -0.4f, 5.6f, -1.6f, 7.6f) }
        path { moveTo(17.6f, 19.2f); curveToRelative(0.3f, -1f, 0.5f, -2f, 0.6f, -3.2f) }
        path { moveTo(6.6f, 12.4f); arcTo(5.6f, 5.6f, 0f, false, true, 17.4f, 11f) }
    }
    /** Home-screen widgets. */
    val Widget = icon("widget") {
        rrect(4f, 4f, 7f, 7f, 1.8f); rrect(13f, 4f, 7f, 7f, 1.8f)
        rrect(4f, 13f, 7f, 7f, 1.8f); rrect(13f, 13f, 7f, 7f, 1.8f)
    }
    /** Money kept aside. */
    val Shield = icon("shield") {
        path {
            moveTo(12f, 3.2f); lineTo(19f, 6f); lineTo(19f, 11.2f)
            arcTo(9.6f, 9.6f, 0f, false, true, 12f, 20.8f); arcTo(9.6f, 9.6f, 0f, false, true, 5f, 11.2f)
            lineTo(5f, 6f); close()
        }
        poly(9f, 12.2f, 11.2f, 14.4f, 15.2f, 10.2f)
    }

    fun account(type: String): ImageVector = when (type) {
        "bank" -> Bank
        "card" -> Card
        "loan" -> Rupee
        "cash" -> Cash
        "receivable" -> Person
        else -> Wallet
    }

    fun kind(kind: String): ImageVector = when (kind) {
        "transfer" -> Transfer
        "card_payment" -> Card
        "emi" -> Calendar
        "borrow" -> Rupee
        "income" -> In
        else -> Out
    }
}
