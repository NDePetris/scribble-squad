package com.ndepetris.coloring

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/** What a parent has chosen for this tablet. */
class Settings(context: Context) {
    private val saved = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    val pin = Pin(saved)

    /** The packs that children don't see, by ID. */
    var hiddenPacks: Set<String>
        get() = saved.getStringSet("hiddenPacks", null).orEmpty()
        set(value) = saved.edit().putStringSet("hiddenPacks", value).apply()

    /** Off only where the tablet test has shown that a child's profile can't save photos. */
    var hasPhotoButton
        get() = saved.getBoolean("photoButton", true)
        set(value) = saved.edit().putBoolean("photoButton", value).apply()

    /** Shows the numbers for the tablet test while coloring. It lasts, because one of the tests restarts the app. */
    var isTesting
        get() = saved.getBoolean("testing", false)
        set(value) = saved.edit().putBoolean("testing", value).apply()

    /**
     * The parent's own sheets whose files couldn't be read, by ID. It lasts, because a child usually finds that out, and
     * the parent looks later. The parent area reads them again and forgets those that work.
     */
    val unreadableSheets: Set<String> get() = saved.getStringSet("unreadableSheets", null).orEmpty()

    /** Any thread may call this. */
    fun setReadable(sheet: String, isReadable: Boolean) = synchronized(LOCK) {
        val before = unreadableSheets
        val after = if (isReadable) before - sheet else before + sheet
        if (after != before) saved.edit().putStringSet("unreadableSheets", after).apply()
    }

    /** The colors that a child has mixed, the newest first. */
    val mixedColors: List<Int> get() = saved.getString("mixedColors", null).orEmpty().split(' ').mapNotNull(String::toIntOrNull)

    /** Pictures hold the colors themselves, so forgetting an old one here changes none of them. */
    fun keepMixed(color: Int) = saved.edit().putString("mixedColors", (listOf(color) + (mixedColors - color)).take(MOST_MIXED).joinToString(" ")).apply()

    companion object {
        const val NAME = "settings"
        const val MOST_MIXED = 12
        private val LOCK = Any()
    }
}

/**
 * Keeps children out of the parent area. Four digits are no real security, and don't need to be.
 *
 * To reset a forgotten PIN, raise [RESETS] by one and build a new version of the app. It forgets the PIN once, the
 * first time it runs, and touches nothing else. Never clear the app's data for this: that deletes every picture.
 */
class Pin(private val saved: SharedPreferences, resets: Int = RESETS, private val now: () -> Long = System::currentTimeMillis) {
    init {
        if (saved.getInt("pinResets", 0) < resets) saved.edit().remove("pin").remove("pinSalt").remove("pinTries").remove("pinWait").putInt("pinResets", resets).commit()
    }

    val isSet get() = saved.contains("pin")

    /** How long nobody can try, after too many wrong ones. Setting the clock back doesn't make it longer. */
    val waitMs get() = (saved.getLong("pinWait", 0) - now()).coerceAtLeast(0).coerceAtMost(WAIT_MS)

    fun choose(pin: String) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        saved.edit().putString("pinSalt", text(salt)).putString("pin", hash(pin, salt)).remove("pinTries").remove("pinWait").commit()
    }

    fun isRight(pin: String): Boolean {
        if (!isSet || waitMs > 0) return false
        val isRight = hash(pin, Base64.decode(saved.getString("pinSalt", ""), Base64.NO_WRAP)) == saved.getString("pin", null)
        val tries = if (isRight) 0 else saved.getInt("pinTries", 0) + 1
        val change = saved.edit().putInt("pinTries", tries % MOST_TRIES)
        if (tries == MOST_TRIES) change.putLong("pinWait", now() + WAIT_MS)
        change.commit() // At once, so that restarting the app is no way around the wait.
        return isRight
    }

    private fun hash(pin: String, salt: ByteArray) = text(MessageDigest.getInstance("SHA-256").run { update(salt); digest(pin.toByteArray()) })
    private fun text(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    companion object {
        const val RESETS = 0
        const val LENGTH = 4
        const val MOST_TRIES = 5
        const val WAIT_MS = 30_000L
    }
}
