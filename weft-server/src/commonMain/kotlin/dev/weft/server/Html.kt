package dev.weft.server

import dev.weft.core.*

/**
 * Renders a session as semantic, script-free HTML for search engines, link previews, email and first paint.
 * It is a static view: actions do not run.
 */
public class HtmlRenderer(private val session: WeftSession) {
    private val out = StringBuilder()
    private val theme = session.document.value.theme

    public fun page(title: String): String =
        "<!doctype html><html lang=\"${esc(session.env.value["locale"].asText())}\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>${esc(title)}</title><style>$CSS</style></head><body>${body()}</body></html>"

    public fun body(): String {
        out.clear()
        TreeResolver(session).resolve(session.document.value.root)?.let(::render)
        return out.toString()
    }

    private fun render(n: ResolvedNode) {
        if (n.source.a11y?.hidden == true) return
        val kids = { n.children.forEach(::render) }
        val text = n.text("text")
        when (n.type) {
            "text" -> {
                val style = n.text("style")
                val tag = when { n.source.a11y?.heading == true || style.startsWith("headline") -> "h2"; style.startsWith("display") -> "h1"; style.startsWith("title") -> "h3"; else -> "p" }
                tag(tag, n, css(n) + (n.props["color"]?.let { color(it) }?.let { "color:$it;" } ?: "")) { out.append(esc(text)) }
            }
            "markdown", "codeBlock" -> tag("pre", n) { out.append(esc(text)) }
            "richText" -> tag("p", n) { n.props["spans"].asList().forEach { s -> s.asMap().let { m -> val t = if (m["bold"].asBool()) "strong" else if (m["italic"].asBool()) "em" else "span"; out.append("<$t>${esc(m["text"].asText())}</$t>") } } }
            "image", "avatar" -> url(n.text("url"))?.let { out.append("<img src=\"${esc(it)}\" alt=\"${esc(n.text(if (n.type == "avatar") "name" else "alt"))}\" loading=\"lazy\">") }
            "button", "fab" -> tag("button", n) { out.append(esc(text.ifEmpty { n.text("alt") })) }
            "iconButton" -> tag("button", n) { out.append(esc(n.text("alt"))) }
            "divider" -> out.append("<hr>")
            "spacer", "icon", "skeleton", "canvas", "sparkline", "confetti", "menu", "passwordStrength", "slideToConfirm", "holdButton" -> Unit
            "listItem" -> tag("article", n) { slot(n, "leading"); out.append("<strong>${esc(n.text("title"))}</strong>"); p(n.text("subtitle")); slot(n, "trailing") }
            "stat" -> tag("dl", n) { out.append("<dt>${esc(n.text("label"))}</dt><dd>${esc(n.text("value"))}</dd>") }
            "table" -> tag("table", n) {
                val columns = n.props["columns"].asList().map { it.asMap() }
                out.append("<thead><tr>"); columns.forEach { out.append("<th scope=\"col\">${esc(it["label"].asText())}</th>") }; out.append("</tr></thead><tbody>")
                n.props["rows"].asList().forEach { r -> out.append("<tr>"); columns.forEach { c -> out.append("<td>${esc(r.asMap()[c["key"].asText()].asText())}</td>") }; out.append("</tr>") }
                out.append("</tbody>")
            }
            "chart", "heatmap", "radar", "candlestick", "scatter" -> tag("figure", n) { out.append("<figcaption>${esc(n.source.a11y?.label ?: "Chart")}</figcaption>") }
            "textField", "search", "datePicker", "timePicker", "dateTimePicker", "otp", "autocomplete", "maskedField", "colorPicker" -> tag("label", n) { out.append(esc(n.text("label").ifEmpty { n.text("placeholder") })); out.append("<input value=\"${if (n.text("kind") == "password") "" else esc(session.redact(value(n)).asText())}\" readonly>") }
            "checkbox", "toggle" -> tag("label", n) { out.append("<input type=\"checkbox\" disabled${if (value(n).asBool()) " checked" else ""}> ${esc(n.text("label"))}") }
            "section" -> tag("section", n) { if ("header" in n.slots) slot(n, "header") else out.append("<h2>${esc(n.text("title"))}</h2>"); kids() }
            "collapsingHeader" -> tag("main", n) { out.append("<h1>${esc(n.text("title"))}</h1>"); kids() }
            "navigationRail", "drawer" -> { tag("nav", n) { slot(n, "header"); n.props["items"].asList().forEach { out.append("<span>${esc(it.asMap()["label"].asText())}</span>") } }; kids() }
            "listDetail" -> tag("div", n) { slot(n, "list"); if (value(n).asBool()) slot(n, "detail") }
            "flipCard" -> tag("div", n) { slot(n, "front"); slot(n, "back") }
            "quote" -> tag("blockquote", n) { p(text); if (n.text("author").isNotEmpty()) out.append("<cite>${esc(n.text("author"))}</cite>") }
            "keyValues" -> tag("dl", n) { n.props["items"].asList().forEach { out.append("<dt>${esc(it.asMap()["label"].asText())}</dt><dd>${esc(it.asMap()["value"].asText())}</dd>") } }
            "bulletList" -> tag(if (n.props["ordered"].asBool()) "ol" else "ul", n) { n.props["items"].asList().forEach { out.append("<li>${esc(it.asText())}</li>") } }
            "tree" -> tree(n.props["items"].asList(), 0)
            "funnel" -> tag("ol", n) { n.props["values"].asList().forEachIndexed { i, v -> out.append("<li>${esc(n.props["labels"].asList().getOrNull(i).asText())}: ${esc(v.asText())}</li>") } }
            "animatedNumber" -> tag("span", n) { out.append(esc(n.text("value"))) }
            "status", "typewriter", "marquee", "tooltip" -> tag("span", n) { if (n.type != "tooltip") out.append(esc(text)); kids() }
            "lottie" -> if (n.text("alt").isNotEmpty()) tag("p", n) { out.append(esc(n.text("alt"))) }
            "avatarGroup" -> tag("span", n) { out.append(esc(n.props["items"].asList().joinToString { (it as? Map<*, *>)?.get("name").asText().ifEmpty { it.asText() } })) }
            "calendar" -> tag("time", n) { out.append(esc(session.redact(value(n)).asText())) }
            "qrCode" -> tag("p", n) { url(text)?.let { out.append("<a href=\"${esc(it)}\">${esc(it)}</a>") } ?: out.append(esc(text)) }
            "beforeAfter" -> tag("figure", n) { listOf("before", "after").forEach { k -> url(n.text(k))?.let { out.append("<img src=\"${esc(it)}\" alt=\"${esc(n.text("alt"))}\" loading=\"lazy\">") } } }
            "video", "audio" -> url(n.text("url"))?.let { src -> out.append("<${n.type} controls preload=\"none\" src=\"${esc(src)}\"" + (url(n.text("poster"))?.let { " poster=\"${esc(it)}\"" } ?: "") + " aria-label=\"${esc(n.text("title"))}\"></${n.type}>") }
            "chatBubble" -> tag("article", n) { if (n.text("name").isNotEmpty()) out.append("<strong>${esc(n.text("name"))}</strong>"); p(text); kids() }
            "radioGroup", "dropdown", "segmented", "chips", "choiceList", "choiceCards", "poll" -> tag("fieldset", n) { out.append("<legend>${esc(n.text("label"))}</legend><ul>"); n.props["options"].asList().forEach { o -> out.append("<li>${esc(((o as? Map<*, *>)?.let { it["label"] ?: it["value"] } ?: o).asText())}</li>") }; out.append("</ul>") }
            "scaffold" -> { slot(n, "topBar"); tag("main", n, body = kids); slot(n, "fab"); slot(n, "bottomBar") }
            "topBar" -> tag("header", n) { out.append("<h1>${esc(n.text("title"))}</h1>"); p(n.text("subtitle")); slot(n, "actions") }
            "bottomBar" -> tag("nav", n) { n.props["items"].asList().forEach { out.append("<span>${esc(it.asMap()["label"].asText())}</span>") } }
            "accordion" -> tag("details", n) { out.append("<summary>${esc(n.text("title"))}</summary>"); kids() }
            "banner", "emptyState" -> tag("aside", n) { if (n.text("title").isNotEmpty()) out.append("<strong>${esc(n.text("title"))}</strong>"); p(text); kids() }
            "tabs" -> tag("section", n) { n.children.forEachIndexed { i, c -> out.append("<h3>${esc(n.props["labels"].asList().getOrNull(i).asText())}</h3>"); render(c) } }
            else -> tag(if (n.type == "card") "article" else if (n.type == "form") "form" else "div", n, body = kids)
        }
    }

    private fun tree(items: List<Any?>, depth: Int) {
        if (depth > 30) return
        out.append("<ul>"); items.forEach { raw -> val m = raw as? Map<*, *>; out.append("<li>${esc((m?.get("label") ?: raw).asText())}"); m?.get("children").asList().takeIf { it.isNotEmpty() }?.let { tree(it, depth + 1) }; out.append("</li>") }; out.append("</ul>")
    }

    private fun value(n: ResolvedNode) = n.props["bind"]?.asText()?.let { session[it] }
    private fun p(text: String) { if (text.isNotEmpty()) out.append("<p>${esc(text)}</p>") }
    private fun slot(n: ResolvedNode, name: String) { n.slots[name]?.let(::render) }

    private fun tag(name: String, n: ResolvedNode, style: String = css(n), body: () -> Unit) {
        out.append("<$name class=\"w-${esc(n.type)}\"")
        n.source.id?.let { out.append(" id=\"${esc(it)}\"") }
        n.source.a11y?.label?.let { out.append(" aria-label=\"${esc(session.scope(n.locals).resolve(it).asText())}\"") }
        if (style.isNotEmpty()) out.append(" style=\"${esc(style)}\"")
        out.append(">"); body(); out.append("</$name>")
    }

    private fun css(n: ResolvedNode) = buildString {
        n.props["spacing"].asNumber()?.let { append("gap:${it.asText()}px;") }
        n.modifier["padding"].asNumber()?.let { append("padding:${it.asText()}px;") }
        n.modifier["radius"].asNumber()?.let { append("border-radius:${it.asText()}px;") }
        n.modifier["background"]?.let(::color)?.let { append("background:$it;") }
    }

    /** Only parsed colors reach the style attribute, so a value cannot smuggle in other CSS. */
    private fun color(value: Any?): String? = parseColor(value.asText().let { theme?.light?.get(it) ?: it })?.let { c ->
        "rgba(${(c shr 16) and 255},${(c shr 8) and 255},${c and 255},${formatAlpha(c shr 24)})"
    }
    private fun formatAlpha(a: Long) = (a * 100 / 255).let { if (it >= 100) "1" else "0.${it.toString().padStart(2, '0')}" }
    private fun url(u: String): String? = u.takeIf { ParsedUrl.parse(it)?.scheme == "https" || (it.startsWith("/") && !it.startsWith("//") && '\\' !in it) }

    public companion object {
        public fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
        private const val CSS = "body{font:16px/1.5 system-ui,sans-serif;margin:0 auto;max-width:960px;padding:16px;color:#1c1b1f}.w-column,.w-form,.w-lazyColumn,.w-card,.w-scaffold{display:flex;flex-direction:column}.w-row,.w-lazyRow,.w-flowRow,.w-bottomBar{display:flex;flex-wrap:wrap;gap:8px;align-items:center}.w-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(160px,1fr));gap:12px}.w-card{border:1px solid #cac4d0;border-radius:12px;padding:16px}img{max-width:100%}table{border-collapse:collapse}td,th{padding:8px;border-bottom:1px solid #cac4d0;text-align:start}"
    }
}
