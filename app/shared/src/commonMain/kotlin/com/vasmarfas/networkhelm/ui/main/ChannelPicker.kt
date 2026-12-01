package com.vasmarfas.networkhelm.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Radio
import com.composeunstyled.UnstyledDropdownMenu
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.MenuPath
import com.vasmarfas.networkhelm.nettools.ChannelWidth
import com.vasmarfas.networkhelm.nettools.WifiBand
import com.vasmarfas.networkhelm.nettools.WifiChannel
import com.vasmarfas.networkhelm.nettools.WifiChannels
import com.vasmarfas.networkhelm.nettools.channelWidth
import com.vasmarfas.networkhelm.nettools.wifiBand
import com.vasmarfas.networkhelm.session.DeviceSession
import com.vasmarfas.networkhelm.ui.form.FormState
import com.vasmarfas.networkhelm.ui.kit.ChoiceList
import com.vasmarfas.networkhelm.ui.kit.IconButton
import com.vasmarfas.networkhelm.ui.tools.WifiNoteNames
import kotlinx.coroutines.flow.firstOrNull
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.wifi_choice
import networkhelm.app.shared.generated.resources.wifi_fits
import networkhelm.app.shared.generated.resources.wifi_no_room
import networkhelm.app.shared.generated.resources.wifi_pick
import networkhelm.app.shared.generated.resources.wifi_refused

private class ChannelFields(val band: String, val width: String?, val extension: String?)

// the width of wireless, of its channels and of wifi, and the control channel of CAPsMAN v1 with its extension channel
private val widths = listOf("channel-width", "width", "control-channel-width")

// a frequency beside a band in the same form, bare or under channel. as in the configurations of both CAPsMANs and the interfaces
// of wifi: the windows of CAPsMAN v1 over 8291 come from the descriptions of the router under native paths, so the fields tell
private fun fieldsOf(field: String, names: Set<String>): ChannelFields? {
    val prefix = field.removeSuffix("frequency").takeIf { field.endsWith("frequency") && (it.isEmpty() || it == "channel.") } ?: return null
    val band = (prefix + "band").takeIf { it in names } ?: return null
    return ChannelFields(band, widths.map { prefix + it }.firstOrNull { it in names }, (prefix + "extension-channel").takeIf { it in names })
}

private const val WIRELESS = "interface/wireless"

// what allowed-channels of wireless takes besides the interface, read from the form as it is typed
private val asking = listOf("band", "channel-width", "country", "installation", "frequency-mode", "antenna-gain", "dfs-mode")

// the channels of the band and the width the form holds, beside the field of a frequency; the wireless package tells which
// of them its radio and country allow
internal fun channelPicker(session: DeviceSession, path: MenuPath, field: String, names: Set<String>, form: FormState, element: String?, separator: String? = null): (@Composable () -> Unit)? {
    val fields = fieldsOf(field, names) ?: return null
    return { ChannelPicker(session, path.toString() == WIRELESS, field, fields, form, element, separator) }
}

// the frequencies of wifi are a list: a channel picked goes into it, or out of it where it stands there
internal fun toggled(list: String, value: String, separator: String): String {
    val values = list.split(',').map(String::trim).filter(String::isNotEmpty)
    return (if (value in values) values - value else values + value).joinToString(separator)
}

@Composable
private fun ChannelPicker(session: DeviceSession, wireless: Boolean, field: String, fields: ChannelFields, form: FormState, element: String?, separator: String?) {
    var open by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf<Set<Int>?>(null) }
    var single by remember { mutableStateOf<Set<Int>?>(null) }
    val band = wifiBand(form.value(fields.band))
    val width = channelWidth(fields.width?.let(form::value), fields.extension?.let(form::value)) ?: ChannelWidth(20, 0)
    val channels = band?.let(WifiChannels::of) ?: (WifiChannels.of(WifiBand.Ghz2) + WifiChannels.of(WifiBand.Ghz5))
    val asked = asking.mapNotNull { name -> form.value(name)?.takeIf { it.isNotEmpty() }?.let { name to it } }.toMap()
    suspend fun allowedWith(arguments: Map<String, String>) = try {
        session.run(MenuPath.parse("interface/wireless/info"), "allowed-channels", arguments).firstOrNull()?.get("channels")?.let(::allowedOf)
    } catch (e: DeviceException) {
        // the console of RouterOS 6 and a user without rights cannot ask: the list stays the whole band, nothing dimmed
        null
    }
    // the channels the country allows at 20 MHz tell where the other halves of a wide one may go
    LaunchedEffect(open, asked) {
        if (!open || !wireless || element == null) return@LaunchedEffect
        allowed = allowedWith(asked + ("interface" to element))
        single = if (width.mhz > 20) allowedWith(asked + ("interface" to element) + ("channel-width" to "20mhz")) else allowed
    }
    val byMhz = channels.associateBy { it.mhz.toString() }
    val choices = listOfNotNull("auto".takeIf { wireless }) + byMhz.keys
    val notes = WifiNoteNames.mapValues { stringResource(it.value) }
    val refused = stringResource(Res.string.wifi_refused)
    val noRoom = stringResource(Res.string.wifi_no_room)
    val control = width.control
    fun taken(channel: WifiChannel) = when {
        width.mhz <= 20 -> listOf(channel)
        control != null -> WifiChannels.bonded(channel, width.mhz, control)
        else -> WifiChannels.block(channel, width.mhz) ?: listOf(channel)
    }
    // another place of the control channel in its block that fits the band and that the country allows piece by piece, named
    // as the width field takes it: 20/40mhz-eC, or eC in the extension field of CAPsMAN
    fun fitting(channel: WifiChannel): String? {
        val parts = width.mhz / 20
        val current = control ?: return null
        val other = (0 until parts).filter { it != current }.firstOrNull { place ->
            WifiChannels.bonded(channel, width.mhz, place)?.all { piece -> single?.contains(piece.mhz) != false } == true
        } ?: return null
        val suffix = (0 until parts).joinToString("") { if (it == other) "C" else "e" }
        return if (fields.extension != null) suffix else fields.width?.let(form::value).orEmpty().substringBefore("mhz-") + "mhz-" + suffix
    }
    fun barred(value: String) = byMhz[value]?.let { channel -> taken(channel) == null || allowed?.contains(channel.mhz) == false } == true
    UnstyledDropdownMenu(
        expanded = open,
        onExpandedChange = { open = it },
        panel = {
            ChoiceList(
                choices, form.value(field),
                { value -> byMhz[value]?.let { stringResource(Res.string.wifi_choice, it.mhz, it.number) } ?: value },
                { value ->
                    form.edit(field, separator?.let { toggled(form.value(field).orEmpty(), value, it) } ?: value)
                    open = false
                },
                dimmed = { barred(it) },
                hint = { value ->
                    byMhz[value]?.let { channel ->
                        val part = taken(channel)
                        val range = when {
                            part == null -> null
                            width.mhz < 20 -> "${channel.mhz - width.mhz / 2}-${channel.mhz + width.mhz / 2}"
                            else -> "${part.first().low}-${part.last().high}"
                        }
                        val reasons = listOfNotNull(noRoom.takeIf { part == null }, refused.takeIf { allowed?.contains(channel.mhz) == false })
                        val fit = if (reasons.isEmpty()) null else fitting(channel)?.let { stringResource(Res.string.wifi_fits, it) }
                        (listOfNotNull(range) + reasons + listOfNotNull(fit) + WifiChannels.notes(channel).map { notes.getValue(it) }).joinToString(", ")
                    }
                },
            )
        },
        anchor = { IconButton(Lucide.Radio, stringResource(Res.string.wifi_pick), { open = true }, Modifier.testTag("channels-$field")) },
    )
}

// 2412/20-Ce/gn,2417/20-Ce/gn: the frequencies of the list allowed-channels gives
internal fun allowedOf(channels: String): Set<Int> = channels.split(',').mapNotNullTo(HashSet()) { it.substringBefore('/').trim().toIntOrNull() }
