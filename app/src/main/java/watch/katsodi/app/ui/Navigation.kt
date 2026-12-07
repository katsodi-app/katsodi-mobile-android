package watch.katsodi.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.serialization.Serializable
import watch.katsodi.app.domain.Links

/** Typed routes (spec §6.2). */
object Routes {
    @Serializable data class Profile(val username: String)
    @Serializable data class EditProfile(val username: String)
    @Serializable data object Search
    /** A new room, optionally from a link (search, share) or a fandom; or a draft to edit. */
    @Serializable data class CreateRoom(val url: String? = null, val name: String? = null, val fandomId: String? = null, val draftId: String? = null)
    @Serializable data object Home
    @Serializable data object Rooms
    @Serializable data object Fandoms
    @Serializable data class FandomPage(val id: String)
    @Serializable data object Music
    @Serializable data object Library
    @Serializable data object Friends
    @Serializable data object SignIn
    @Serializable data object Settings
    @Serializable data class Room(val id: String)
}

/** Opens http(s) links only, in the browser (spec §11.4). */
fun openExternal(context: Context, url: String): Boolean {
    if (!Links.isOpenable(url)) return false
    return try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
