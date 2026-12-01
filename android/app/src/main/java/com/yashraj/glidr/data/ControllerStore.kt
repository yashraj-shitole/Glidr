package com.yashraj.glidr.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.controllerStore by preferencesDataStore(name = "glidr_controller")

/** The user's controller profiles, which one is in use, and whether the PC setup card has been read. */
data class ControllerState(
    val profiles: List<ControllerProfile> = ControllerPresets.all(),
    val activeId: String = ControllerPresets.STANDARD,
    val setupSeen: Boolean = false,
) {
    val active: ControllerProfile get() = profiles.firstOrNull { it.id == activeId } ?: profiles.first()

    fun select(id: String) = copy(activeId = id)

    fun replace(profile: ControllerProfile) = copy(profiles = profiles.map { if (it.id == profile.id) profile else it })

    /** A copy of the profile in use, selected, for a game of its own. */
    fun duplicate(newId: String, name: String): ControllerState =
        copy(profiles = profiles + active.copy(id = newId, name = name), activeId = newId)

    /** Built-in layouts cannot be deleted, only reset. */
    fun delete(id: String): ControllerState {
        if (id in ControllerPresets.ids) return this
        val left = profiles.filterNot { it.id == id }
        return copy(profiles = left, activeId = if (activeId == id) left.first().id else activeId)
    }

    /** Back to the built-in layout and options this profile started from, keeping its name. */
    fun reset(id: String): ControllerState {
        val old = profiles.firstOrNull { it.id == id } ?: return this
        val fresh = ControllerPresets.create(old.preset)
        val name = if (id in ControllerPresets.ids) fresh.name else old.name
        return replace(fresh.copy(id = id, name = name))
    }
}

class ControllerStore(private val context: Context) {
    private object K {
        val profiles = stringPreferencesKey("profiles")
        val active = stringPreferencesKey("active")
        val setupSeen = booleanPreferencesKey("setup_seen")
    }

    val flow: Flow<ControllerState> = context.controllerStore.data.map { p ->
        state(p[K.profiles], p[K.active], p[K.setupSeen])
    }

    private fun state(text: String?, active: String?, seen: Boolean?): ControllerState {
        val saved = text?.let(ProfileCodec::decode).orEmpty()
        // Built-ins first, in their own order (saved edits win), then the user's copies.
        val builtIn = ControllerPresets.ids.map { id -> saved.firstOrNull { it.id == id } ?: ControllerPresets.create(id) }
        return ControllerState(
            builtIn + saved.filterNot { it.id in ControllerPresets.ids },
            active ?: ControllerPresets.STANDARD,
            seen ?: false,
        )
    }

    suspend fun update(block: (ControllerState) -> ControllerState) {
        context.controllerStore.edit { p ->
            val next = block(state(p[K.profiles], p[K.active], p[K.setupSeen]))
            // Only what differs from the built-ins is stored, so a better preset in a later version still arrives.
            p[K.profiles] = ProfileCodec.encode(next.profiles.filter { it.id !in ControllerPresets.ids || it != ControllerPresets.create(it.id) })
            p[K.active] = next.activeId
            p[K.setupSeen] = next.setupSeen
        }
    }
}
