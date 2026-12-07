package watch.katsodi.app.ui.room

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.domain.RoomSnapshot
import watch.katsodi.app.domain.VoicePeer
import watch.katsodi.app.domain.VoiceState
import watch.katsodi.app.media.VoiceManager
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KChip
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.SectionTitle
import watch.katsodi.app.ui.components.Shapes
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.theme.K

/**
 * The voice strip of a room (spec §7.10.3, §8.2): join (listen first), the
 * people with speaking rings, mute, deafen, leave; the full panel holds the
 * audio output and the notes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceStrip(snapshot: RoomSnapshot, voice: VoiceManager, available: Boolean, images: watch.katsodi.app.data.media.PrivateImages) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val ui by voice.ui.collectAsStateWithLifecycle()
    var panel by remember { mutableStateOf(false) }
    val here = ui.roomId == snapshot.room.id && ui.state != VoiceState.Idle
    // The microphone is asked for only when it is first turned on.
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) voice.call.toggleMicrophone() else voice.call.onMicrophoneFailed()
    }
    val names = remember(snapshot.profiles) { snapshot.profiles.associate { it.id to it } }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .background(c.raised, Shapes.card)
            .clickable(role = Role.Button, onClickLabel = s["voiceTitle"]) { panel = true }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(KIcons.get("headphones", KIcons.Weight.Fill), null, tint = if (here) c.accent else c.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        if (!here) {
            Text(
                ui.errorKey?.let { s[it] } ?: s["voiceReady"],
                color = if (ui.errorKey != null) c.warning else c.muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            KButton(s["voiceJoin"], { voice.call.join(snapshot.room.id, snapshot.joined, available) }, kind = ButtonKind.Accent)
        } else {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (ui.state != VoiceState.Connected) {
                    Text(s[if (ui.state == VoiceState.Joining) "voiceJoining" else "voiceReconnecting"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                }
                ui.peers.forEach { peer -> PeerDot(peer, names[peer.identity], images) }
            }
            KIconButton(
                KIcons.get(if (ui.microphone) "mic" else "micOff", KIcons.Weight.Fill),
                s[if (ui.microphone) "voiceMute" else "voiceUnmute"],
                {
                    if (!ui.microphone && !voice.hasMicrophonePermission()) askMic.launch(android.Manifest.permission.RECORD_AUDIO)
                    else voice.call.toggleMicrophone()
                },
                tint = if (ui.microphone) c.accentInk else c.text,
                fill = if (ui.microphone) c.accent else androidx.compose.ui.graphics.Color.Transparent,
            )
            KIconButton(
                KIcons.get(if (ui.deafened) "headphonesOff" else "headphones"),
                s[if (ui.deafened) "voiceUndeafen" else "voiceDeafen"],
                voice.call::toggleDeafen,
                tint = if (ui.deafened) c.danger else c.muted,
            )
            KIconButton(KIcons.get("callOff"), s["voiceLeave"], voice.call::leave, tint = c.danger)
        }
    }

    if (panel) {
        ModalBottomSheet(onDismissRequest = { panel = false }, containerColor = c.surfaceElevated) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(s["voiceTitle"])
                Text(s["voiceListenFirst"], color = c.muted, style = MaterialTheme.typography.bodySmall)
                if (ui.errorKey == "androidVoiceMicrophone") {
                    KButton(s["androidOpenSettings"], {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }, icon = "settings")
                }
                ui.peers.forEach { peer ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PeerDot(peer, names[peer.identity], images)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            (names[peer.identity]?.displayName ?: "Katsodi") + if (peer.local) " · " + s["voiceYou"] else "",
                            color = c.text,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        if (peer.speaking) Text(s["voiceSpeaking"], color = c.accent, style = MaterialTheme.typography.labelSmall)
                        else if (!peer.microphone) Text(s["voiceMuted"], color = c.faint, style = MaterialTheme.typography.labelSmall)
                    }
                    if (!peer.local && here) {
                        // Per-person volume on this device only (website: 0–100 % in 5 % steps).
                        val name = names[peer.identity]?.displayName ?: "Katsodi"
                        var level by remember(peer.identity) { mutableStateOf(voice.volume(peer.identity).toFloat()) }
                        Row(Modifier.padding(start = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            watch.katsodi.app.ui.components.KSlider(
                                value = level,
                                onValueChange = {
                                    level = (it * 20).roundToInt() / 20f
                                    voice.setVolume(peer.identity, level.toDouble())
                                },
                                modifier = Modifier.weight(1f).semantics { contentDescription = s.format("androidVoiceVolume", "name" to name) },
                            )
                            Text("${(level * 100).roundToInt()}%", color = c.muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp).padding(start = 8.dp))
                        }
                    }
                }
                if (here) {
                    val outputs = remember(ui.state) { voice.outputs() }
                    if (outputs.isNotEmpty()) {
                        Text(s["voiceOutput"], color = c.muted, style = MaterialTheme.typography.labelMedium)
                        var selected by remember { mutableStateOf(voice.selectedOutput()) }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            outputs.forEach { name ->
                                KChip(name, name == selected, {
                                    voice.selectOutput(name)
                                    selected = name
                                })
                            }
                        }
                    }
                }
                Text(s["voiceNoRecording"], color = c.faint, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** An avatar with a ring while speaking and a muted mark. */
@Composable
private fun PeerDot(peer: VoicePeer, profile: watch.katsodi.app.domain.Profile?, images: watch.katsodi.app.data.media.PrivateImages) {
    val c = K.colors
    Box(
        Modifier.size(34.dp).border(2.dp, if (peer.speaking) c.success else c.background, CircleShape).padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        PersonAvatar(peer.identity, profile?.displayName ?: "K", profile?.hasAvatar == true, images, 28.dp)
        if (!peer.microphone) {
            Box(Modifier.align(Alignment.BottomEnd).size(12.dp).background(c.surfaceElevated, CircleShape), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(KIcons.get("micOff", KIcons.Weight.Fill), null, tint = c.muted, modifier = Modifier.size(9.dp))
            }
        }
    }
}
