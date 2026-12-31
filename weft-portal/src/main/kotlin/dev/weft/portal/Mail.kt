package dev.weft.portal

import jakarta.mail.Message
import jakarta.mail.Transport
import jakarta.mail.internet.*
import kotlinx.coroutines.*
import java.net.InetAddress
import java.util.Properties

/** Sends the portal's emails: to confirm an address, to choose a new password, and to say that a password was changed. */
public fun interface PortalMail {
    /** Sends one message, as plain text and as HTML. Throws if it could not be handed over. */
    public suspend fun send(to: String, subject: String, text: String, html: String)
}

/**
 * Sends through a mail server, such as the one of your email provider. Port 465 is encrypted from the start, and any other port has to switch
 * to encryption before the password is sent. Only a server on this same computer may do without.
 */
public class SmtpMail(host: String, port: Int = 587, private val user: String? = null, private val password: String? = null, /** Such as `Weft <weft@example.com>`. */ from: String) : PortalMail {
    private val author = InternetAddress(from, true)
    private val session = jakarta.mail.Session.getInstance(Properties().apply {
        val here = host == "localhost" || InetAddress.getByName(host).isLoopbackAddress
        put("mail.from", author.address); put("mail.smtp.host", host); put("mail.smtp.port", "$port"); put("mail.smtp.auth", "${user != null}")
        if (port == 465) put("mail.smtp.ssl.enable", "true") else { put("mail.smtp.starttls.enable", "true"); put("mail.smtp.starttls.required", "${!here}") }
        put("mail.smtp.ssl.checkserveridentity", "true")
        for (wait in listOf("connectiontimeout", "timeout", "writetimeout")) put("mail.smtp.$wait", "15000")
    })

    override suspend fun send(to: String, subject: String, text: String, html: String): Unit = withContext(Dispatchers.IO) {
        val message = MimeMessage(session).apply {
            setFrom(author); setRecipient(Message.RecipientType.TO, InternetAddress(to, true)); setSubject(subject, "UTF-8"); sentDate = java.util.Date()
            setHeader("Auto-Submitted", "auto-generated") // so an absence note does not answer
            setContent(MimeMultipart("alternative", MimeBodyPart().apply { setText(text, "UTF-8") }, MimeBodyPart().apply { setContent(html, "text/html; charset=UTF-8") }))
        }
        if (user != null) Transport.send(message, user, password) else Transport.send(message)
    }
}

/** What the portal writes. Nothing in it was typed by a visitor, since anyone can enter the address of someone else. */
internal class Letter(val subject: String, private val lines: List<String>, private val button: String? = null, private val link: String? = null) {
    val text: String get() = (lines.take(1) + listOfNotNull(link) + lines.drop(1)).joinToString("\n\n") + "\n"
    val html: String get() {
        fun p(s: String) = """<p style="margin:0 0 16px">${safe(s)}</p>"""
        val act = link?.let { """<p style="margin:0 0 20px"><a href="${safe(it)}" style="display:inline-block;padding:12px 22px;border-radius:10px;background:#0b6e4f;color:#ffffff;font-weight:600;text-decoration:none">${safe(button.orEmpty())}</a></p>""" }.orEmpty()
        val plain = link?.let { """<p style="margin:0;font-size:13px;color:#5a6b64">If the button does not work, open this address:<br><a href="${safe(it)}" style="color:#0b6e4f;word-break:break-all">${safe(it)}</a></p>""" }.orEmpty()
        return """<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>${safe(subject)}</title></head><body style="margin:0;padding:32px 16px;background:#f4f7f6;font:16px/1.5 system-ui,-apple-system,'Segoe UI',sans-serif;color:#17201c"><div style="max-width:480px;margin:0 auto;padding:28px;border-radius:16px;background:#ffffff"><h1 style="margin:0 0 16px;font-size:22px">${safe(subject)}</h1>${p(lines.first())}$act${lines.drop(1).joinToString("", transform = ::p)}$plain</div></body></html>"""
    }
    companion object {
        private fun safe(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun confirm(link: String) = Letter("Confirm your email address", listOf("Someone made a Weft account with this address. If it was you, confirm that the address is yours.", "The link works for three days. If it was not you, ignore this message."), "Confirm my address", link)
        fun reset(link: String) = Letter("Choose a new password", listOf("Someone asked for a new password for your Weft account. If it was you, choose one here.", "The link works once, for one hour. If it was not you, ignore this message. Your password stays as it is."), "Choose a new password", link)
        fun changed(portal: String) = Letter("Your password was changed", listOf("The password of your Weft account was changed, and other devices were signed out.", "If it was not you, open $portal/#/forgot and choose a new password right away."))
    }
}
