package playground

import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.*
import kotlinx.serialization.json.*
import java.io.File
import java.util.zip.ZipFile

/**
 * Writes Google's Material Icons (Apache 2.0) as path data for the builder's icon picker: one file for each style, and a list with the
 * category of each icon. A screen keeps the drawing of the icons it uses, so apps need none of this.
 */
object IconLibrary {
    private val STYLES = listOf("filled" to Icons.Filled, "outlined" to Icons.Outlined, "rounded" to Icons.Rounded, "sharp" to Icons.Sharp)

    @JvmStatic fun main(args: Array<String>) {
        val out = File(args[0]).apply { mkdirs() }
        val jars = System.getProperty("java.class.path").split(File.pathSeparator).filter { "material-icons-" in File(it).name }
        val names = mutableSetOf<String>()
        for ((style, theme) in STYLES) {
            val folder = "androidx/compose/material/icons/$style/"
            val icons = sortedMapOf<String, String>()
            for (jar in jars) ZipFile(jar).use { zip ->
                zip.entries().asSequence().map { it.name }.filter { it.startsWith(folder) && it.endsWith("Kt.class") }.forEach { file ->
                    val type = Class.forName(file.removeSuffix(".class").replace('/', '.')); val name = file.removePrefix(folder).removeSuffix("Kt.class")
                    val get = type.methods.firstOrNull { it.name == "get$name" && it.parameterCount == 1 } ?: return@forEach
                    drawing(get.invoke(null, theme) as ImageVector)?.let { icons[id(name)] = it }
                }
            }
            check(icons.size > 2_000) { "Only ${icons.size} $style icons" }
            names += icons.keys
            out.resolve("$style.json").writeText(JsonObject(icons.mapValues { JsonPrimitive(it.value) }).toString())
        }
        out.resolve("index.json").writeText(JsonObject(names.sorted().groupBy(::category).toSortedMap(compareBy { c -> CATEGORIES.keys.indexOf(c).let { if (it < 0) 99 else it } }).mapValues { (_, all) -> JsonArray(all.map(::JsonPrimitive)) }).toString())
    }

    private fun id(name: String) = name.removePrefix("_").replaceFirstChar { it.lowercase() }

    /** The icon as one path. Null if it needs more than that, such as a paler part. */
    private fun drawing(icon: ImageVector): String? {
        val paths = mutableListOf<VectorPath>()
        fun visit(g: VectorGroup) { for (n in g) when (n) { is VectorPath -> paths += n; is VectorGroup -> visit(n) } }
        visit(icon.root)
        if (paths.isEmpty() || icon.viewportWidth != 24f || paths.any { it.fillAlpha != 1f || it.fill == null || it.pathFillType != PathFillType.NonZero && paths.size > 1 }) return null
        return paths.joinToString("") { text(it.pathData) }
    }

    private fun text(nodes: List<PathNode>) = buildString {
        fun add(letter: Char, vararg n: Float) { append(letter); append(n.joinToString(",") { short(it) }) }
        fun flag(b: Boolean) = if (b) 1f else 0f
        for (n in nodes) when (n) {
            PathNode.Close -> append('z')
            is PathNode.MoveTo -> add('M', n.x, n.y); is PathNode.RelativeMoveTo -> add('m', n.dx, n.dy)
            is PathNode.LineTo -> add('L', n.x, n.y); is PathNode.RelativeLineTo -> add('l', n.dx, n.dy)
            is PathNode.HorizontalTo -> add('H', n.x); is PathNode.RelativeHorizontalTo -> add('h', n.dx)
            is PathNode.VerticalTo -> add('V', n.y); is PathNode.RelativeVerticalTo -> add('v', n.dy)
            is PathNode.CurveTo -> add('C', n.x1, n.y1, n.x2, n.y2, n.x3, n.y3); is PathNode.RelativeCurveTo -> add('c', n.dx1, n.dy1, n.dx2, n.dy2, n.dx3, n.dy3)
            is PathNode.ReflectiveCurveTo -> add('S', n.x1, n.y1, n.x2, n.y2); is PathNode.RelativeReflectiveCurveTo -> add('s', n.dx1, n.dy1, n.dx2, n.dy2)
            is PathNode.QuadTo -> add('Q', n.x1, n.y1, n.x2, n.y2); is PathNode.RelativeQuadTo -> add('q', n.dx1, n.dy1, n.dx2, n.dy2)
            is PathNode.ReflectiveQuadTo -> add('T', n.x, n.y); is PathNode.RelativeReflectiveQuadTo -> add('t', n.dx, n.dy)
            is PathNode.ArcTo -> add('A', n.horizontalEllipseRadius, n.verticalEllipseRadius, n.theta, flag(n.isMoreThanHalf), flag(n.isPositiveArc), n.arcStartX, n.arcStartY)
            is PathNode.RelativeArcTo -> add('a', n.horizontalEllipseRadius, n.verticalEllipseRadius, n.theta, flag(n.isMoreThanHalf), flag(n.isPositiveArc), n.arcStartDx, n.arcStartDy)
        }
    }
    private fun short(n: Float) = java.math.BigDecimal(n.toString()).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace(Regex("^(-?)0\\."), "$1.")

    // The first category with one of the icon's words wins, so the narrow ones come first.
    private val CATEGORIES = mapOf(
        "Shopping and money" to "shop shopping store storefront cart basket mall money currency payment payments credit card atm wallet sell receipt price euro paid discount offer loyalty redeem giftcard bitcoin savings bank sale pos barcode qr monetization toll franc lira pound ruble rupee yen yuan membership quote token purchase",
        "Food and drink" to "food fastfood restaurant dining pizza cafe coffee drink drinks wine liquor cake icecream bakery egg kitchen microwave blender flatware tapas meal meals rice soup kebab ramen breakfast brunch lunch dinner takeout beverage grill cookie",
        "Health and sport" to "health medical medication hospital pharmacy vaccines healing heart monitor sick coronavirus masks bloodtype pregnant injury sports fitness pool golf skiing snowboarding surfing skating skateboarding hiking kayaking rowing sailing paragliding kitesurfing scuba sledding snowshoeing nordic gymnastics improvement spa psychology emergency sanitizer wheelchair accessible accessibility accessible hearing blind assist smoking smoke tub vape vaping biotech science",
        "Security" to "lock security shield key password fingerprint policy privacy verified encryption admin safety gpp vpn moderator https phishing visibility",
        "Weather and nature" to "sunny cloudy cloud thunderstorm storm rain snow snowflake ac cyclone tornado tsunami flood landslide volcano severe umbrella air water waves nature forest park grass eco pets yard florist bug cruelty compost recycling hive twilight nights moon bedtime dark light mode terrain wind solar energy oil agriculture flare pest",
        "Travel and places" to "map maps location place flight airplane airport airlines airline car bus train tram subway railway transit bike bicycle motorcycle moped scooter rickshaw taxi boat ship shipping truck hotel luggage travel trip tour explore navigation near directions turn traffic commute gas ev charging parking road fork ramp roundabout merge route signpost castle church mosque synagogue temple fort museum stadium festival attractions city apartment villa cottage bungalow cabin chalet houseboat school police fire anchor pin room street beach departure earth globe public compass u straight satellite gps warehouse factory streetview rv tire backpack airports airplanemode domain",
        "Home" to "home house bed bedroom bathroom bathtub shower chair sofa living door doorbell window blinds curtains shades light lightbulb lamp fireplace garage deck balcony fence roofing stairs elevator escalator hvac heat laundry dry wash iron cleaning soap crib stroller toys plumbing electrical electric outlet meter thermostat desk table weekend countertops checkroom foundation carpenter handyman construction hardware propane sensor nest houses village gite tungsten fan",
        "People" to "person people group groups man woman boy girl face child baby elderly family account user contact contacts emoji mood sentiment engineering diversity handshake support agent business work badge accounts hail volunteer badge supervisor supervised wc male female transgender transfer waving hand sign social",
        "Messages and calls" to "mail email message messages chat call phone sms comment comments forum inbox outbox send reply contact voicemail notifications notification announcement campaign feedback question answer quickreply mms rsvp drafts unsubscribe markunread textsms contactless dialpad dialer whatsapp facebook duo mention alternate rss podcasts podcast",
        "Sound and video" to "play pause stop skip fast replay repeat shuffle volume music mic video videocam movie movies playlist queue album radio speaker headphones headset earbuds equalizer eq piano lyrics subtitles caption hd live tv airplay cast record fiber surround spatial voice audio audiotrack audio sound theater theaters theaters game games videogame casino rewind library subscriptions library dvr hls",
        "Photos and drawing" to "photo image camera picture panorama crop filter flash palette color colorize brush draw gradient exposure brightness lens focus portrait collections gallery style texture tonality vignette blur contrast invert aspect iso burst motion auto fix gif deblur flip rotate opacity mp 10mp 2mp raw raws looks shapes paint monochrome slideshow wallpaper vrpano 3d animation photography hdr macro shutter",
        "Time" to "time timer calendar date event schedule clock alarm watch hourglass today history timelapse snooze pending upcoming punch update speed alarms",
        "Charts and data" to "chart analytics graph bar pie insights trending data dataset query leaderboard assessment ssid scatter poll table timeline monitoring score sigma functions donut scoreboard grain spoke schema calculate numbers percent axis",
        "Files and text" to "format file folder document article description text note notes book bookmark bookmarks attach attachment copy paste cut content task assignment list checklist page pages title subject save download upload print picture archive clipboard border align indent spellcheck quote font fonts snippet source summarize translate language abc letter edit rule grading menu newspaper feed post draw contract inventory topic label tag wysiwyg margin padding superscript subscript backspace newspaper stories library sort toc segment tab archive unarchive class confirmation copyright type strikethrough plagiarism fax category",
        "Devices and network" to "phone smartphone tablet laptop computer desktop devices device monitor mouse memory bluetooth wifi signal network cell battery usb sim sd router storage dns nfc android ios screen power settings cable hub developer code terminal http webhook api html css javascript php web browser mobile data 5g 4g 3g 4gmobiledata mobiledata phonelink vibration stream dock layers widgets tty lan link router scanner sensors radar remote cast sip system security print edgesensor smart robot toy adb sync backup input output",
        "Arrows" to "arrow arrows chevron expand unfold navigate back forward up down left right north south east west first last swap subdirectory double undo redo refresh loop outbound open swipe move height keyboard fullscreen collapse compress autorenew cached straighten moving start compare close zoom exit login logout",
        "Status and actions" to "share check done add remove delete clear cancel close block error warning info help report star favorite thumb thumbs flag search settings tune toggle radio checkbox box circle more menu apps dashboard view select touch new priority recommend grade stars bolt build recycle celebration trophy reminder pan tool dangerous disabled not do hide show off on shortcut launch publish get restore restart upgrade fix quiz review reviews rocket whatshot drag dehaze reorder grid pin plus control manage try workspace workspaces highlight wb",
    ).mapValues { it.value.split(' ').toSet() }

    private fun category(name: String): String {
        val words = Regex("[A-Z]?[a-z]+|[0-9]+[a-zA-Z]*").findAll(name).map { it.value.lowercase() }.toSet() + name.lowercase()
        return CATEGORIES.entries.firstOrNull { (_, known) -> words.any { it in known } }?.key ?: "Shapes and other"
    }
}
