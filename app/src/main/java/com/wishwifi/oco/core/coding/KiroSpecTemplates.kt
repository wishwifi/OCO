package com.wishwifi.oco.core.coding

/**
 * Kiro-style spec-driven development templates.
 *
 * Reference: the three-document workflow popularised by Kiro —
 *   Feature: requirements.md → design.md → tasks.md
 *   Bugfix:  bugfix.md → design.md → tasks.md
 * plus event-based hooks (PreToolUse / on file save / before task complete).
 *
 * OCO is not affiliated with Kiro or AWS; these are plain Markdown templates and prompt text that
 * OCO sends to an OpenCode agent on the user's PC (see docs/PC_CODING_BRIDGE.md).
 */
enum class SpecKind(val firstFileName: String) {
    FEATURE("requirements.md"),
    BUGFIX("bugfix.md"),
}

data class SpecDocument(val fileName: String, val content: String)

data class HookExample(val name: String, val event: String, val command: String, val description: String)

object KiroSpecTemplates {

    val HOOK_EXAMPLES: List<HookExample> = listOf(
        HookExample(
            name = "Block dangerous commands",
            event = "PreToolUse (shell)",
            command = "deny if command matches: rm -rf, git push --force, git reset --hard, DROP TABLE, chmod 777",
            description = "Stops destructive shell commands before the agent can run them.",
        ),
        HookExample(
            name = "Lint & format after edits",
            event = "File save / PostToolUse (write/edit)",
            command = "npm run lint -- --fix  (or: ./gradlew ktlintFormat / ruff format / cargo fmt)",
            description = "Automatically keeps code style clean every time a file is saved by the agent.",
        ),
        HookExample(
            name = "Run tests before completion",
            event = "Before task complete",
            command = "npm test  (or: ./gradlew test / pytest / cargo test)",
            description = "The agent may only mark a task done when the test suite passes.",
        ),
    )

    fun slugify(title: String): String {
        val s = title.trim().lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
        return s.ifEmpty { "spec" }
    }

    fun documents(kind: SpecKind, title: String, details: String = ""): List<SpecDocument> = listOf(
        SpecDocument(kind.firstFileName, if (kind == SpecKind.FEATURE) requirementsMd(title, details) else bugfixMd(title, details)),
        SpecDocument("design.md", designMd(title, kind)),
        SpecDocument("tasks.md", tasksMd(title, kind)),
    )

    fun requirementsMd(title: String, details: String = ""): String = buildString {
        appendLine("# Requirements — $title")
        appendLine()
        appendLine("## Introduction")
        appendLine(details.ifBlank { "Describe the feature, who it is for and why it matters." })
        appendLine()
        appendLine("## User Stories")
        appendLine("### US-1: <short story name>")
        appendLine("**As a** <role>, **I want** <capability>, **so that** <benefit>.")
        appendLine()
        appendLine("#### Acceptance Criteria")
        appendLine("1. WHEN <trigger> THE SYSTEM SHALL <observable behaviour>.")
        appendLine("2. WHEN <invalid input> THE SYSTEM SHALL <safe error handling>.")
        appendLine("3. WHILE <condition> THE SYSTEM SHALL <continuous behaviour>.")
        appendLine()
        appendLine("## Non-functional requirements")
        appendLine("- Performance: <target>")
        appendLine("- Privacy / security: <rules, e.g. never send secrets off-device>")
        appendLine("- Accessibility / localisation: <rules>")
        appendLine()
        appendLine("## Out of scope")
        appendLine("- <item>")
    }.trimEnd()

    fun bugfixMd(title: String, details: String = ""): String = buildString {
        appendLine("# Bugfix Spec — $title")
        appendLine()
        appendLine("## Bug Description")
        appendLine(details.ifBlank { "What is broken, since when, and which user impact it has." })
        appendLine()
        appendLine("## Steps to Reproduce")
        appendLine("1. <step>")
        appendLine("2. <step>")
        appendLine("3. <observe wrong behaviour>")
        appendLine()
        appendLine("## Expected vs Actual")
        appendLine("- Expected: <what should happen>")
        appendLine("- Actual: <what happens instead>")
        appendLine()
        appendLine("## Acceptance Criteria (regression test)")
        appendLine("1. WHEN the reproduction steps are followed THE SYSTEM SHALL behave as expected.")
        appendLine("2. WHEN related edge cases occur THE SYSTEM SHALL NOT regress existing behaviour.")
        appendLine()
        appendLine("## Root cause (filled in during analysis)")
        appendLine("TBD — confirm in Plan mode before editing code.")
        appendLine()
        appendLine("## Constraints")
        appendLine("- Keep the change minimal; do not refactor unrelated code.")
    }.trimEnd()

    fun designMd(title: String, kind: SpecKind): String = buildString {
        appendLine("# Design — $title")
        appendLine()
        appendLine("_Source: ${kind.firstFileName} (every design decision should trace back to a requirement)._")
        appendLine()
        appendLine("## Overview")
        appendLine("High-level approach in 2–4 sentences.")
        appendLine()
        appendLine("## Architecture")
        appendLine("- Components touched: <files / modules>")
        appendLine("- Data flow: <input → processing → output>")
        appendLine("- State / storage changes: <none or details>")
        appendLine()
        appendLine("## Error handling & edge cases")
        appendLine("- <case> → <handling>")
        appendLine()
        appendLine("## Testing strategy")
        appendLine("- Unit tests: <what to assert>")
        appendLine("- Manual check: <steps>")
        appendLine()
        appendLine("## Risks & rollback")
        appendLine("- Risk: <...>")
        appendLine("- Rollback: revert the change set (/undo in OpenCode).")
    }.trimEnd()

    fun tasksMd(title: String, kind: SpecKind): String = buildString {
        appendLine("# Implementation Tasks — $title")
        appendLine()
        appendLine("_Trace each task to a requirement in ${kind.firstFileName}._")
        appendLine()
        appendLine("## Phase 1 — Analysis (Plan mode, read-only)")
        appendLine("- [ ] 1.1 Read the relevant code and confirm the affected modules. (Requirements: 1)")
        appendLine("- [ ] 1.2 Summarise the approach for the user to approve.")
        appendLine()
        appendLine("## Phase 2 — Implementation (Build mode, after approval)")
        appendLine("- [ ] 2.1 <edit module A> (Requirements: 1.1)")
        appendLine("- [ ] 2.2 <edit module B> (Requirements: 1.2)")
        appendLine()
        appendLine("## Phase 3 — Verification")
        appendLine("- [ ] 3.1 Add / update tests for every acceptance criterion.")
        appendLine("- [ ] 3.2 Run lint and the test suite; attach the result.")
        appendLine("- [ ] 3.3 Update docs / changelog if behaviour changed.")
    }.trimEnd()

    /**
     * The prompt OCO sends to the PC-side OpenCode agent when the user taps "Generate spec".
     * It asks for the three Kiro-style documents, written phase by phase, with an approval pause.
     */
    fun workflowPrompt(kind: SpecKind, title: String, details: String = ""): String = buildString {
        val folder = ".kiro/specs/${slugify(title)}"
        appendLine("Follow the spec-driven workflow below for: \"$title\".")
        appendLine("Create files inside the repository under $folder/:")
        appendLine("1. ${kind.firstFileName} — the ${if (kind == SpecKind.FEATURE) "feature requirements" else "bugfix spec"}.")
        appendLine("2. design.md — technical design that traces every decision back to ${kind.firstFileName}.")
        appendLine("3. tasks.md — a numbered, checkable task list that references requirement numbers.")
        appendLine()
        appendLine("Rules:")
        appendLine("- Work in PLAN mode first: outline the spec, then wait for the user's approval before writing.")
        appendLine("- After the spec is accepted, implement tasks in order; run lint and tests after each phase.")
        appendLine("- Keep changes minimal and never touch secrets, .env files or credentials.")
        appendLine("- If something is ambiguous, ask instead of guessing.")
        if (details.isNotBlank()) {
            appendLine()
            appendLine("Extra details from the user:")
            appendLine(details.trim())
        }
        appendLine()
        appendLine("Start with ${kind.firstFileName} and show me its outline.")
    }.trimEnd()

    /** The prompt used for a plain "fix/extend this" request in Build mode. */
    fun buildRequestPrompt(request: String): String = buildString {
        appendLine("You are working on this repository in BUILD mode on the user's PC.")
        appendLine("User request:")
        appendLine(request.trim())
        appendLine()
        appendLine("Guidelines:")
        appendLine("- Read the relevant files first, then make the smallest safe change.")
        appendLine("- Run lint and tests for touched modules and report the result.")
        appendLine("- Do not modify secrets, .env files or credentials.")
        appendLine("- Summarise the diff and how to undo it when you finish.")
    }.trimEnd()
}
