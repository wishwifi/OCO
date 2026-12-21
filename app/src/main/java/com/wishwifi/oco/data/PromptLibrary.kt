package com.wishwifi.oco.data

/**
 * Ready-made prompts for OCO — structure adapted from tokenarc/open-jarvis's `PromptLibrary`
 * (MIT, see NOTICE.md) and rewritten for on-phone tasks in a global English-first UI.
 */
data class ExamplePrompt(val text: String)

data class PromptCategory(val name: String, val prompts: List<ExamplePrompt>)

object PromptLibrary {

    val categories: List<PromptCategory> = listOf(
        PromptCategory(
            "Everyday",
            listOf(
                ExamplePrompt("Turn on Wi-Fi and connect to my home network if it is available"),
                ExamplePrompt("Set the screen brightness to about 40% and turn on Do Not Disturb"),
                ExamplePrompt("Set an alarm for 7:00 AM tomorrow and turn it on"),
                ExamplePrompt("Open Settings and tell me how much storage is left"),
                ExamplePrompt("Turn Bluetooth off"),
            ),
        ),
        PromptCategory(
            "Communication",
            listOf(
                ExamplePrompt("Open the Messages app and show me my unread conversations"),
                ExamplePrompt("Draft a message to Mom saying I will be late, but do not send it yet"),
                ExamplePrompt("Open Gmail and summarize the newest unread email"),
                ExamplePrompt("Open WhatsApp and find my chat with Alex"),
            ),
        ),
        PromptCategory(
            "Productivity",
            listOf(
                ExamplePrompt("Open the Clock app and start a 15 minute timer"),
                ExamplePrompt("Open Google Calendar and tell me today's events"),
                ExamplePrompt("Create a note that says: buy milk, eggs and bread"),
                ExamplePrompt("Open Calculator and compute 18 times 24"),
            ),
        ),
        PromptCategory(
            "Information",
            listOf(
                ExamplePrompt("Open Chrome and search for the weather this weekend"),
                ExamplePrompt("Open Google Maps and show directions to the nearest pharmacy"),
                ExamplePrompt("Read the current screen out loud in a short summary"),
            ),
        ),
        PromptCategory(
            "Device care",
            listOf(
                ExamplePrompt("Open Settings and show me the battery usage screen"),
                ExamplePrompt("Open Settings and check which apps have notification access"),
                ExamplePrompt("Open the Play Store and show me the updates available"),
            ),
        ),
    )

    fun all(): List<ExamplePrompt> = categories.flatMap { it.prompts }

    /** Category name + prompt pairs for the library screen. */
    fun flat(): List<Pair<String, ExamplePrompt>> =
        categories.flatMap { c -> c.prompts.map { c.name to it } }

    fun search(query: String): List<ExamplePrompt> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all()
        return all().filter { it.text.lowercase().contains(q) }
    }
}
