package playground

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.weft.compose.ImageLoader
import kotlinx.coroutines.delay

/** Drawn pictures for `picture:<name>`, because the public playground never loads anything from the network. */
val pictures: Map<String, DrawScope.() -> Unit> = mapOf(
    "tea" to { backdrop(0xFFDDEBD3, 0xFFB5D3A5); tin() },
    "cup" to { backdrop(0xFFF3E3D3, 0xFFE0BFA0); cup() },
    "pot" to { backdrop(0xFFD9E3E8, 0xFFA9BFC9); pot() },
    "plant" to { backdrop(0xFFFBE9C6, 0xFFEFCB87); plant() },
    "hills" to { hills() },
    "mountain" to { mountain() },
)

/** Draws `picture:<name>`, and shows what [load] finds for a web address. Anything else gets a placeholder with the description. */
internal fun pictureLoader(load: (suspend (url: String) -> ImageBitmap?)?): ImageLoader {
    val recent = LinkedHashMap<String, ImageBitmap>()
    return { url, description, scale, modifier ->
        val found by produceState(recent[url], url) {
            value = recent[url]
            if (value == null && load != null && (url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true))) {
                delay(300) // someone may still be typing the address
                value = load(url)?.also { recent[url] = it; if (recent.size > 30) recent.remove(recent.keys.first()) }
            }
        }
        found?.let { Image(it, description?.ifEmpty { null }, modifier, contentScale = scale) } ?: Placeholder(url, description, modifier)
    }
}

@Composable
private fun Placeholder(url: String, description: String?, modifier: Modifier) {
    val draw = url.takeIf { it.startsWith("picture:") }?.let { pictures[it.removePrefix("picture:")] }
    val named = modifier.semantics { if (!description.isNullOrEmpty()) { contentDescription = description; role = Role.Image } }
    if (draw != null) Canvas(named.clipToBounds()) { draw() }
    else Box(named.background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.secondaryContainer))).defaultMinSize(48.dp, 48.dp), Alignment.Center) {
        if (!description.isNullOrEmpty()) Text(description, Modifier.padding(8.dp).clearAndSetSemantics { }, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.labelMedium)
    }
}

private fun Modifier.clipToBounds() = graphicsLayer { clip = true }
private fun DrawScope.backdrop(top: Long, bottom: Long) = drawRect(Brush.verticalGradient(listOf(Color(top), Color(bottom))))

/** Runs [block] on a 100 by 100 square in the middle, whatever the size. */
private fun DrawScope.square(block: DrawScope.() -> Unit) {
    val side = size.minDimension
    if (side <= 0f) return
    withTransform({ translate((size.width - side) / 2, (size.height - side) / 2); scale(side / 100, side / 100, Offset.Zero) }) { block() }
}
private fun path(build: Path.() -> Unit) = Path().apply(build)
private fun DrawScope.shadow(y: Float, width: Float) = drawOval(Color(0x26000000), Offset(50 - width / 2, y), Size(width, 7f))
private fun DrawScope.leaf(x: Float, y: Float, length: Float, angle: Float, color: Color) = rotate(angle, Offset(x, y)) {
    drawPath(path { moveTo(x, y); cubicTo(x + length * .3f, y - length * .4f, x + length * .8f, y - length * .3f, x + length, y); cubicTo(x + length * .8f, y + length * .3f, x + length * .3f, y + length * .25f, x, y); close() }, color)
    drawLine(Color(0x33FFFFFF), Offset(x + 2, y), Offset(x + length * .85f, y), 1f)
}

private fun DrawScope.tin() = square {
    shadow(83f, 52f)
    drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF1E6B4E), Color(0xFF2F9169), Color(0xFF17573F)), 29f, 71f), Offset(29f, 30f), Size(42f, 57f), CornerRadius(5f))
    drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFFB98B3E), Color(0xFFEBCB85), Color(0xFFA87B31)), 27f, 73f), Offset(27f, 20f), Size(46f, 13f), CornerRadius(4f))
    drawRoundRect(Color(0xFFF7F3E6), Offset(35f, 45f), Size(30f, 29f), CornerRadius(3f))
    leaf(50f, 68f, 17f, -120f, Color(0xFF2F9169)); leaf(50f, 68f, 17f, -60f, Color(0xFF5DB07F))
}

private fun DrawScope.steam(x: Float) = drawPath(path { moveTo(x, 34f); cubicTo(x - 6, 27f, x + 6, 21f, x, 13f) }, Color(0x99FFFFFF), style = Stroke(2.4f, cap = StrokeCap.Round))
private fun DrawScope.cup() = square {
    shadow(80f, 60f); steam(41f); steam(50f); steam(59f)
    drawArc(Color(0xFFA5562F), -80f, 160f, false, Offset(63f, 46f), Size(19f, 22f), style = Stroke(5f))
    drawPath(path { moveTo(25f, 41f); lineTo(74f, 41f); cubicTo(74f, 68f, 66f, 84f, 49.5f, 84f); cubicTo(33f, 84f, 25f, 68f, 25f, 41f); close() }, Brush.horizontalGradient(listOf(Color(0xFFC97B4F), Color(0xFFE3A27B), Color(0xFFB4633A)), 25f, 74f))
    drawOval(Color(0xFFEBC3A4), Offset(25f, 36f), Size(49f, 11f)); drawOval(Color(0xFF6E8B3D), Offset(29f, 38f), Size(41f, 7f))
}

private fun DrawScope.pot() = square {
    shadow(80f, 62f)
    drawArc(Color(0xFF2B3338), 180f, 180f, false, Offset(28f, 14f), Size(42f, 46f), style = Stroke(4f))
    drawPath(path { moveTo(70f, 60f); cubicTo(82f, 58f, 80f, 44f, 90f, 41f); lineTo(93f, 46f); cubicTo(88f, 52f, 88f, 68f, 70f, 73f); close() }, Color(0xFF3A454B))
    drawOval(Brush.radialGradient(listOf(Color(0xFF6C7C85), Color(0xFF39444A), Color(0xFF262E33)), Offset(40f, 50f), 44f), Offset(20f, 38f), Size(58f, 47f))
    drawOval(Color(0xFF2B3338), Offset(33f, 35f), Size(32f, 9f)); drawCircle(Color(0xFFC79A4B), 4f, Offset(49f, 33f))
    for (i in 0..6) drawCircle(Color(0x40FFFFFF), 1.3f, Offset(29f + i * 6.6f, 60f + (i % 2) * 5))
}

private fun DrawScope.plant() = square {
    shadow(84f, 42f)
    drawLine(Color(0xFF4B7A3A), Offset(50f, 62f), Offset(50f, 24f), 2.5f)
    val a = Color(0xFF3F8F4F); val b = Color(0xFF6DB765)
    leaf(50f, 56f, 28f, -28f, a); leaf(50f, 56f, 28f, -152f, b); leaf(50f, 44f, 25f, -40f, b); leaf(50f, 44f, 25f, -140f, a); leaf(50f, 32f, 20f, -58f, a); leaf(50f, 32f, 20f, -122f, b)
    drawPath(path { moveTo(33f, 61f); lineTo(67f, 61f); lineTo(62f, 88f); lineTo(38f, 88f); close() }, Brush.horizontalGradient(listOf(Color(0xFFD9825B), Color(0xFFB95D38)), 33f, 67f))
    drawRoundRect(Color(0xFFE39A76), Offset(30f, 57f), Size(40f, 8f), CornerRadius(2f))
}

/** A soft ridge across the whole picture. [points] are heights from 0 to 1. */
private fun DrawScope.ridge(vararg points: Float, brush: Brush) = drawPath(path {
    val step = size.width / (points.size - 1)
    moveTo(0f, size.height); lineTo(0f, size.height * points[0])
    for (i in 1..points.lastIndex) { val x = step * i; val from = size.height * points[i - 1]; val to = size.height * points[i]; cubicTo(x - step / 2, from, x - step / 2, to, x, to) }
    lineTo(size.width, size.height); close()
}, brush)
private fun fade(top: Long, bottom: Long) = Brush.verticalGradient(listOf(Color(top), Color(bottom)))
private fun DrawScope.shade() = drawRect(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xB3081C16)))

private fun DrawScope.hills() {
    backdrop(0xFFFFE3B0, 0xFFF6B98A)
    drawCircle(Color(0xFFFFF5DC), size.minDimension * .15f, Offset(size.width * .76f, size.height * .3f))
    ridge(.55f, .38f, .52f, .4f, .5f, brush = fade(0xFF8FBF9A, 0xFF5E9C78)); ridge(.62f, .6f, .48f, .62f, .56f, brush = fade(0xFF4F9871, 0xFF2E7556)); ridge(.86f, .7f, .78f, .64f, .74f, brush = fade(0xFF246549, 0xFF0F3F2D))
    // Rows of tea bushes.
    for (row in 0..3) for (i in 0..18) { val x = size.width * i / 18; drawOval(Color(0x335FC08C), Offset(x, size.height * (.8f + row * .055f) - i % 3 * 2), Size(size.width * .05f, size.height * .03f)) }
    shade()
}

private fun DrawScope.mountain() {
    backdrop(0xFF5B7FBE, 0xFFF7C9B4)
    fun peak(x: Float, top: Float, half: Float, base: Float, body: Brush) {
        val w = size.width; val h = size.height
        drawPath(path { moveTo(w * (x - half), h * base); lineTo(w * x, h * top); lineTo(w * (x + half), h * base); close() }, body)
        val snow = .32f; val left = w * (x - half * snow); val right = w * (x + half * snow); val y = h * (top + (base - top) * snow)
        drawPath(path { moveTo(w * x, h * top); lineTo(right, y); lineTo(w * (x + half * .12f), y * .94f); lineTo(w * x, y * 1.03f); lineTo(w * (x - half * .14f), y * .95f); lineTo(left, y); close() }, Color(0xF2FFFFFF))
    }
    peak(.78f, .24f, .42f, .8f, fade(0xFF8095C0, 0xFF5D739F)); peak(.2f, .3f, .4f, .8f, fade(0xFF7388B5, 0xFF52679A)); peak(.48f, .12f, .45f, .82f, fade(0xFF566C9E, 0xFF324A7C))
    ridge(.72f, .66f, .74f, .68f, .76f, brush = fade(0xFF2D4A5E, 0xFF1C3346))
    drawRect(fade(0xFF6F8FBB, 0xFF27466E), Offset(0f, size.height * .8f), Size(size.width, size.height * .2f))
    drawRect(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xB30A1626)))
}
