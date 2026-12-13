package com.albertsalendah.cafecashier.domain

// Pure rules for "who is using the app right now" (no Android classes, so they are unit-tested on the JVM).
// Accounts are always on (findings principle 4): everyone signs in with their own PIN.

/** What the app should show, given the users and who (if anyone) is signed in. */
sealed interface Access {
    /** No user exists yet (a fresh install): "Create Admin" or "Restore from backup" (N1). */
    data object FirstRun : Access

    /** Nobody valid is signed in: show the lock screen. */
    data object Locked : Access

    data class SignedIn(val user: UserSummary) : Access
}

/**
 * [signedInId] is only an id; the user is looked up in [users] every time, so a user who was
 * deactivated while signed in is locked out at once, and a changed role, name or switch applies at
 * once. [setupHold] is true from creating the first Admin until the Admin has saved the recovery code:
 * the first-run screen stays up so the one-time code dialog is not torn down.
 */
fun resolveAccess(
    users: List<UserSummary>,
    signedInId: Long?,
    setupHold: Boolean
): Access {
    if (setupHold || users.isEmpty()) return Access.FirstRun
    val id = signedInId ?: return Access.Locked
    val user = users.firstOrNull { it.id == id && it.active } ?: return Access.Locked
    return Access.SignedIn(user)
}
