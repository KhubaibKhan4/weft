package dev.weft.core

import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlin.test.*

class TypedComponentTest {
    @Serializable enum class Look { Road, @SerialName("satellite") Space }
    @Serializable data class Pin(val lat: Double, val label: String = "")
    @Serializable data class Props(val lat: Double, val zoom: Int = 12, val title: String? = null, val look: Look = Look.Road, val pins: List<Pin> = emptyList(), val live: Boolean = false, val tint: String = "primary", @SerialName("max-zoom") val max: Long? = null)
    private val map = typedComponent<Props>("storeMap", "A map.", events = "tap", kinds = mapOf("tint" to "color"))

    @Test fun describesItself() {
        assertEquals("lat:number! zoom:number title:text look:enum pins:list live:bool tint:color max-zoom:number", map.spec.props.joinToString(" ") { it.name + ":" + it.type + if (it.required) "!" else "" })
        assertEquals(listOf("Road", "satellite"), map.spec.props.first { it.type == "enum" }.options); assertEquals(listOf("tap"), map.spec.events)
        val linter = Linter(Catalog.Default + map.spec)
        fun issues(props: String) = linter.lint(Document.decode("""{"id":"a","root":{"type":"storeMap","props":$props}}""")).size
        assertEquals(0, issues("""{"lat":1,"look":"satellite"}""")); assertEquals(1, issues("""{"zoom":1}"""), "required"); assertEquals(1, issues("""{"lat":1,"zom":1}"""), "a typo")
    }
    @Test fun readsWhatExpressionsGive() {
        assertEquals(Props(1.5), map.read(mapOf("lat" to 1.5)))
        assertEquals(Props(2.0, 3, "5", Look.Space, listOf(Pin(1.0, "7")), true, max = 9), map.read(mapOf("lat" to "2", "zoom" to 3.0, "title" to 5.0, "look" to "satellite", "pins" to listOf(mapOf("lat" to 1.0, "label" to 7.0, "extra" to 1.0)), "live" to 1.0, "max-zoom" to "9", "unknown" to 1.0)))
        assertEquals(Props(1.0), map.read(mapOf("lat" to 1.0, "zoom" to "far", "look" to "mars", "pins" to "none", "title" to null)), "unusable optional values fall back")
        assertFailsWith<WeftException> { map.read(emptyMap()) }; assertFailsWith<WeftException> { map.read(mapOf("lat" to "north")) }; assertFailsWith<WeftException> { map.read(mapOf("lat" to 1.0, "pins" to listOf(mapOf("label" to "x")))) }
    }
    @Test fun writesOnlyWhatDiffers() {
        assertEquals("""{"lat":1.5,"zoom":3}""", map.write(Props(1.5, 3)).toString()); assertEquals(Props(1.5, 3), map.read(map.write(Props(1.5, 3)).toValue().asMap()))
        assertEquals("zoom", map[Props::zoom]); assertFailsWith<IllegalArgumentException> { map[Props::max] }
        assertFailsWith<IllegalArgumentException> { typedComponent<String>("x") }; assertFailsWith<IllegalArgumentException> { typedComponent<Pin>("x", kinds = mapOf("nope" to "color")) }
    }
}
