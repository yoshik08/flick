package dev.flick

import android.app.SearchManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.ContactsContract
import android.provider.MediaStore

// Optional plugins. Each is instantiated only when switched on (PluginRegistry.create) and runs on a
// plugin thread, never the main thread.

internal class WebPlugin(private val app: Context, private val info: PluginInfo) : Plugin {
    override val id = info.id
    override val title = info.title
    override val defaultEnabled = false
    override val requiredPermissions = info.permissions
    override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> {
        val q = query.trim()
        return listOf(Hit("web:$q", "Search the web for “$q”", glyph = R.drawable.g_web) { s ->
            val web = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
            s.startIntent(web, fallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
        })
    }
}

internal class PlayStorePlugin(private val app: Context, private val info: PluginInfo) : Plugin {
    override val id = info.id
    override val title = info.title
    override val defaultEnabled = false
    override val requiredPermissions = info.permissions
    override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> {
        val q = query.trim()
        return listOf(Hit("play:$q", "Search Play Store for “$q”", glyph = R.drawable.g_store) { s ->
            s.startIntent(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(q) + "&c=apps")),
                fallback = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?c=apps&q=" + Uri.encode(q))),
            )
        })
    }
}

/**
 * Curated Settings screens. Every action here was verified to resolve on the target phone in Phase 4
 * (`cmd package resolve-activity`); ones that didn't (or opened a chooser) were dropped.
 */
internal class SettingsPlugin(private val app: Context, private val info: PluginInfo) : Plugin {
    override val id = info.id
    override val title = info.title
    override val defaultEnabled = false
    override val requiredPermissions = info.permissions

    private class Entry(val title: String, val action: String, keywords: String) {
        val key = MatchKey.of(title)
        val keywordKeys = keywords.split(' ').filter { it.isNotBlank() }.map { MatchKey.of(it) }
    }

    private val entries = listOf(
        Entry("Wi-Fi", "android.settings.WIFI_SETTINGS", "wifi wireless internet network"),
        Entry("Internet panel", "android.settings.panel.action.INTERNET_CONNECTIVITY", "wifi mobile data internet quick"),
        Entry("Bluetooth", "android.settings.BLUETOOTH_SETTINGS", "bt headphones pair earbuds"),
        Entry("Airplane mode", "android.settings.AIRPLANE_MODE_SETTINGS", "flight offline"),
        Entry("Mobile network", "android.settings.NETWORK_OPERATOR_SETTINGS", "sim carrier cellular operator"),
        Entry("Roaming", "android.settings.DATA_ROAMING_SETTINGS", "sim abroad travel data"),
        Entry("Network & internet", "android.settings.WIRELESS_SETTINGS", "connections"),
        Entry("Hotspot & tethering", "android.settings.TETHER_SETTINGS", "hotspot share internet tether"),
        Entry("VPN", "android.settings.VPN_SETTINGS", "private network proxy"),
        Entry("APN", "android.settings.APN_SETTINGS", "access point name carrier"),
        Entry("NFC", "android.settings.NFC_SETTINGS", "tap contactless"),
        Entry("Contactless payments", "android.settings.NFC_PAYMENT_SETTINGS", "pay wallet tap nfc"),
        Entry("Display", "android.settings.DISPLAY_SETTINGS", "screen brightness refresh"),
        Entry("Dark theme", "android.settings.DARK_THEME_SETTINGS", "dark mode night"),
        Entry("Screen timeout", "android.settings.SCREEN_TIMEOUT_SETTINGS", "sleep lock display"),
        Entry("Auto-rotate", "android.settings.AUTO_ROTATE_SETTINGS", "rotation orientation landscape"),
        Entry("Screen saver", "android.settings.DREAM_SETTINGS", "dream daydream"),
        Entry("Sound", "android.settings.SOUND_SETTINGS", "volume ringtone vibration audio"),
        Entry("Volume panel", "android.settings.panel.action.VOLUME", "volume loud quiet media"),
        Entry("Do Not Disturb", "android.settings.ZEN_MODE_SETTINGS", "dnd silence quiet focus"),
        Entry("Modes & schedules", "android.settings.ACTION_CONDITION_PROVIDER_SETTINGS", "dnd automation schedule bedtime"),
        Entry("Notifications", "android.settings.ALL_APPS_NOTIFICATION_SETTINGS", "alerts app notifications"),
        Entry("Notification access", "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", "listener"),
        Entry("Do Not Disturb access", "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS", "dnd zen permission"),
        Entry("Battery", "android.intent.action.POWER_USAGE_SUMMARY", "power usage charge"),
        Entry("Battery saver", "android.settings.BATTERY_SAVER_SETTINGS", "power saving low"),
        Entry("Battery optimization", "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS", "background restrict doze"),
        Entry("Storage", "android.settings.INTERNAL_STORAGE_SETTINGS", "space disk free memory"),
        Entry("Apps", "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS", "applications uninstall app info"),
        Entry("Default apps", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", "browser launcher sms default"),
        Entry("Digital assistant", "android.settings.VOICE_INPUT_SETTINGS", "assistant default flick voice"),
        Entry("Home app", "android.settings.HOME_SETTINGS", "launcher default home"),
        Entry("Install unknown apps", "android.settings.MANAGE_UNKNOWN_APP_SOURCES", "sideload apk sources"),
        Entry("Display over other apps", "android.settings.action.MANAGE_OVERLAY_PERMISSION", "overlay draw"),
        Entry("Modify system settings", "android.settings.action.MANAGE_WRITE_SETTINGS", "write settings permission"),
        Entry("Usage access", "android.settings.USAGE_ACCESS_SETTINGS", "usage stats permission"),
        Entry("All files access", "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION", "storage files permission"),
        Entry("Accessibility", "android.settings.ACCESSIBILITY_SETTINGS", "a11y talkback vision hearing"),
        Entry("Captions", "android.settings.CAPTIONING_SETTINGS", "subtitles live caption"),
        Entry("Languages", "android.settings.LOCALE_SETTINGS", "language locale"),
        Entry("Regional preferences", "android.settings.REGIONAL_PREFERENCES_SETTINGS", "units temperature calendar region"),
        Entry("On-screen keyboard", "android.settings.INPUT_METHOD_SETTINGS", "keyboard ime gboard typing"),
        Entry("Physical keyboard", "android.settings.HARD_KEYBOARD_SETTINGS", "keyboard hardware"),
        Entry("Personal dictionary", "android.settings.USER_DICTIONARY_SETTINGS", "words dictionary"),
        Entry("Date & time", "android.settings.DATE_SETTINGS", "clock time zone"),
        Entry("Privacy", "android.settings.PRIVACY_SETTINGS", "permissions privacy"),
        Entry("Location", "android.settings.LOCATION_SOURCE_SETTINGS", "gps location"),
        Entry("Security", "android.settings.SECURITY_SETTINGS", "lock screen password pin"),
        Entry("Fingerprint & face", "android.settings.BIOMETRIC_ENROLL", "biometric fingerprint face unlock"),
        Entry("Accounts", "android.settings.SYNC_SETTINGS", "sync google account"),
        Entry("About phone", "android.settings.DEVICE_INFO_SETTINGS", "device info version build"),
        Entry("Device name", "android.settings.DEVICE_NAME", "rename phone name"),
        Entry("Developer options", "android.settings.APPLICATION_DEVELOPMENT_SETTINGS", "developer usb debugging adb"),
        Entry("Printing", "android.settings.ACTION_PRINT_SETTINGS", "printer print"),
        Entry("WebView", "android.settings.WEBVIEW_SETTINGS", "webview implementation"),
        Entry("Wi-Fi panel", "android.settings.panel.action.WIFI", "wifi quick"),
        Entry("NFC panel", "android.settings.panel.action.NFC", "nfc quick"),
        Entry("Settings", "android.settings.SETTINGS", "settings preferences"),
    )

    override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> {
        val q = Text.normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        return entries.asSequence()
            .map { e ->
                val t = Matcher.tier(q, e.key)
                // A keyword hit ranks below a title hit of the same kind, never above initials.
                val k = e.keywordKeys.maxOfOrNull { kk -> Matcher.tier(q, kk).let { if (it >= Matcher.WORD_START) Matcher.INITIALS else Matcher.NONE } } ?: 0
                e to maxOf(t, k)
            }
            .filter { it.second > Matcher.NONE }
            .sortedWith(compareByDescending<Pair<Entry, Int>> { it.second }.thenBy { it.first.key.norm })
            .take(limit)
            .map { (e, _) -> Hit("settings:${e.action}", e.title, "Settings", glyph = R.drawable.g_settings) { s -> s.startIntent(Intent(e.action)) } }
            .toList()
    }
}

internal class ContactsPlugin(private val app: Context, private val info: PluginInfo) : Plugin {
    override val id = info.id
    override val title = info.title
    override val defaultEnabled = false
    override val requiredPermissions = info.permissions

    override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q))
        val projection = arrayOf(
            ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts.HAS_PHONE_NUMBER,
        )
        val args = Bundle().apply { putInt(ContentResolver.QUERY_ARG_LIMIT, limit) }
        val out = ArrayList<Hit>(limit)
        app.contentResolver.query(uri, projection, args, cancel)?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                cancel.throwIfCanceled()
                val id = c.getLong(0)
                val lookup = c.getString(1)
                val name = c.getString(2) ?: continue
                val phone = if (c.getInt(3) > 0) firstPhone(id, cancel) else null
                val open = ContactsContract.Contacts.getLookupUri(id, lookup)
                val actions = if (phone == null) emptyList() else listOf(
                    RowAction(R.drawable.g_call, "Call") { s -> s.startIntent(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone)))) },
                    RowAction(R.drawable.g_message, "Message") { s -> s.startIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone)))) },
                )
                out += Hit("contact:$id", name, phone, glyph = R.drawable.g_person, secondary = actions) { s ->
                    s.startIntent(Intent(Intent.ACTION_VIEW, open))
                }
            }
        }
        return out
    }

    private fun firstPhone(contactId: Long, cancel: CancellationSignal): String? = app.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
        "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?", arrayOf(contactId.toString()),
        "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC",
        cancel,
    )?.use { if (it.moveToFirst()) it.getString(0) else null }
}

/** MediaStore only (photos, videos, music). Non-media documents would need all-files access: not used. */
internal class FilesPlugin(private val app: Context, private val info: PluginInfo) : Plugin {
    override val id = info.id
    override val title = info.title
    override val defaultEnabled = false
    override val requiredPermissions = info.permissions

    override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE, MediaStore.Files.FileColumns.MEDIA_TYPE)
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? ESCAPE '\\'")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"))
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val out = ArrayList<Hit>(limit)
        app.contentResolver.query(files, projection, args, cancel)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: "*/*"
                val collection = when (c.getInt(3)) {
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    else -> files
                }
                val uri = ContentUris.withAppendedId(collection, id)
                out += Hit("file:$id", name, mime.substringBefore('/').replaceFirstChar { it.uppercase() }, glyph = R.drawable.g_file) { s ->
                    s.startIntent(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            }
        }
        return out
    }
}
