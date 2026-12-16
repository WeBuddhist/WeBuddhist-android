package org.pecha.app.core.model

/**
 * The name the app shows for a user: the display name they picked in Edit
 * profile, then their full name, then their username, then [fallback]. Each
 * is trimmed; blank ones are skipped. The one place this order is decided,
 * so members, accumulator rows, participants, reports, comments and chat
 * never disagree. Ported from Flutter `visibleUserName`.
 */
fun visibleUserName(displayName: String?, fullname: String?, username: String?, fallback: String = ""): String =
    listOf(displayName, fullname, username).firstNotNullOfOrNull { it?.trim()?.ifEmpty { null } } ?: fallback
