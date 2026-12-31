import kotlin.test.*

class SettingsTest {
    @Test fun readsAnAddressAsHostsShowIt() {
        val c = connection("postgresql://weft_owner:p%40ss%2Fw+rd@ep-cool-1.eu.example.com/weft?sslmode=require&channel_binding=require", null, null)
        assertEquals("jdbc:postgresql://ep-cool-1.eu.example.com/weft?sslmode=require", c.jdbcUrl); assertEquals("weft_owner", c.username); assertEquals("p@ss/w+rd", c.password)
        assertEquals("jdbc:postgresql://db:5433/weft", connection("postgres://a:b@db:5433/weft", null, null).jdbcUrl)
    }
    @Test fun leavesAnAddressForJavaAsItIs() {
        val c = connection("jdbc:postgresql://db/weft?sslmode=verify-full", "weft", "secret")
        assertEquals("jdbc:postgresql://db/weft?sslmode=verify-full", c.jdbcUrl); assertEquals("weft", c.username); assertEquals("secret", c.password)
        assertEquals("other", connection("postgresql://a:b@db/weft", "other", null).username)
        assertFailsWith<IllegalArgumentException> { connection("mysql://a:b@db/weft", null, null) }
    }
    @Test fun knowsItsAddressOnAHost() {
        assertEquals("https://weft-ann.koyeb.app", hosted(mapOf("KOYEB_PUBLIC_DOMAIN" to "weft-ann.koyeb.app")::get))
        assertEquals("https://weft.onrender.com", hosted(mapOf("RENDER_EXTERNAL_URL" to "https://weft.onrender.com")::get)); assertNull(hosted { null })
    }
}
