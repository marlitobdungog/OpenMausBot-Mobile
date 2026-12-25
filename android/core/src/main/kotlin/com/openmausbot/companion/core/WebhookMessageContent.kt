package com.openmausbot.companion.core

/** Display projection only. Stored prompts keep their model-facing trust boundaries. */
data class WebhookMessageContent(val task: String, val payload: String?, val app: String? = null) {
    companion object {
        private val taskMarkers = listOf(
            "AUTHENTICATED WEBHOOK TASK", "USER-CONFIGURED WEBHOOK INSTRUCTIONS", "DEFAULT WEBHOOK INSTRUCTIONS",
        )

        /** Matches the desktop webhook-message parser. Incomplete envelopes remain ordinary text. */
        fun parse(text: String): WebhookMessageContent? {
            val eventStart = text.indexOf("[UNTRUSTED WEBHOOK EVENT DATA]\n").takeIf { it >= 0 } ?: return parseAppEvents(text)
            val trustedPrefix = text.substring(0, eventStart)
            fun block(marker: String, source: String): String? {
                val opening = "[$marker]\n"
                val start = source.indexOf(opening).takeIf { it >= 0 } ?: return null
                val contentStart = start + opening.length
                val end = source.indexOf("\n[/$marker]", contentStart).takeIf { it >= 0 } ?: return null
                return source.substring(contentStart, end)
            }
            val task = taskMarkers.firstNotNullOfOrNull { block(it, trustedPrefix)?.trim()?.takeIf(String::isNotEmpty) } ?: return null
            val event = block("UNTRUSTED WEBHOOK EVENT DATA", text)?.takeIf(String::isNotEmpty) ?: return null
            val splitAt = event.indexOf("\n\n")
            val payload = if (splitAt >= 0) event.substring(splitAt + 2).trim().takeIf(String::isNotEmpty) else null
            return WebhookMessageContent(task, payload)
        }

        private val APP_TASK = Regex(
            """^\[USER-CONFIGURED TRIGGER INSTRUCTIONS\]\n([\s\S]*?)\n\[/USER-CONFIGURED TRIGGER INSTRUCTIONS\]\n""",
        )
        private val APP_EVENT = Regex(
            """^\[UNTRUSTED APP EVENT DATA\]\n([\s\S]*?)\n\[/UNTRUSTED APP EVENT DATA\]$""", RegexOption.MULTILINE,
        )
        private val APP_NAME = Regex("""^App: (.+?)(?: \(.*?\))? {3}Event: """)

        /** A connected app's run: the trigger's instructions, then a block for each event. */
        private fun parseAppEvents(text: String): WebhookMessageContent? {
            val header = APP_TASK.find(text) ?: return null
            val task = header.groupValues[1].trim().takeIf(String::isNotEmpty) ?: return null
            val events = APP_EVENT.findAll(text.substring(header.range.last + 1)).map { it.groupValues[1] }.toList()
            if (events.isEmpty()) return null
            val payload = events.map { it.substringAfter("\n\n", "").trim() }.filter(String::isNotEmpty).joinToString("\n\n")
            return WebhookMessageContent(task, payload.ifEmpty { null }, APP_NAME.find(events.first())?.groupValues?.get(1))
        }
    }
}

val Message.webhookContent: WebhookMessageContent?
    get() = if (role == Message.Role.USER && kind == Message.Kind.TEXT) text?.let(WebhookMessageContent::parse) else null
