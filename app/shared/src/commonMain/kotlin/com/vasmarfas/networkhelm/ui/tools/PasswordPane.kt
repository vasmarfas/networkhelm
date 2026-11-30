package com.vasmarfas.networkhelm.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import com.vasmarfas.networkhelm.nettools.PASSWORD_DIGITS
import com.vasmarfas.networkhelm.nettools.PASSWORD_LEFT_OUT
import com.vasmarfas.networkhelm.nettools.PASSWORD_LOWER
import com.vasmarfas.networkhelm.nettools.PASSWORD_SYMBOLS
import com.vasmarfas.networkhelm.nettools.PASSWORD_UPPER
import com.vasmarfas.networkhelm.nettools.password
import com.vasmarfas.networkhelm.nettools.passwordBits
import com.vasmarfas.networkhelm.ui.kit.Button
import com.vasmarfas.networkhelm.ui.kit.Checkbox
import com.vasmarfas.networkhelm.ui.kit.Labeled
import com.vasmarfas.networkhelm.ui.kit.TextField
import com.vasmarfas.networkhelm.ui.kit.rememberCopier
import com.vasmarfas.networkhelm.ui.theme.Theme
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.tools_password_again
import networkhelm.app.shared.generated.resources.tools_password_bits
import networkhelm.app.shared.generated.resources.tools_password_copy
import networkhelm.app.shared.generated.resources.tools_password_digits
import networkhelm.app.shared.generated.resources.tools_password_left_out
import networkhelm.app.shared.generated.resources.tools_password_length
import networkhelm.app.shared.generated.resources.tools_password_lower
import networkhelm.app.shared.generated.resources.tools_password_strength
import networkhelm.app.shared.generated.resources.tools_password_symbols
import networkhelm.app.shared.generated.resources.tools_password_upper
import networkhelm.app.shared.generated.resources.tools_password_value

@Composable
internal fun PasswordPane() {
    val length = remember { TextFieldState("16") }
    var lower by remember { mutableStateOf(true) }
    var upper by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    var round by remember { mutableIntStateOf(0) }
    val copier = rememberCopier()
    val sets = listOfNotNull(PASSWORD_LOWER.takeIf { lower }, PASSWORD_UPPER.takeIf { upper }, PASSWORD_DIGITS.takeIf { digits }, PASSWORD_SYMBOLS.takeIf { symbols })
    val size = length.text.toString().trim().toIntOrNull()?.takeIf { it in 4..128 }
    val made by produceState("", size, sets, round) { value = if (size == null || sets.isEmpty()) "" else password(size, sets) }
    Labeled(stringResource(Res.string.tools_password_length)) {
        TextField(length, Modifier.width(NumberWidth).testTag("password-length"), placeholder = "16", mono = true, error = size == null)
    }
    Mark(stringResource(Res.string.tools_password_lower), lower, "password-lower") { lower = it }
    Mark(stringResource(Res.string.tools_password_upper), upper, "password-upper") { upper = it }
    Mark(stringResource(Res.string.tools_password_digits), digits, "password-digits") { digits = it }
    Mark(stringResource(Res.string.tools_password_symbols, PASSWORD_SYMBOLS), symbols, "password-symbols") { symbols = it }
    Labeled("") { Text(stringResource(Res.string.tools_password_left_out, PASSWORD_LEFT_OUT), color = Theme.palette.muted, style = Theme.type.small) }
    if (size != null && made.length == size) {
        val bits = passwordBits(size, sets)
        Labeled(stringResource(Res.string.tools_password_value)) { Text(made, Modifier.testTag("password-value"), style = Theme.type.mono) }
        Fact(stringResource(Res.string.tools_password_strength), pluralStringResource(Res.plurals.tools_password_bits, bits, bits))
        Labeled("") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(stringResource(Res.string.tools_password_again), { round++ }, Modifier.testTag("password-again"))
                Button(stringResource(Res.string.tools_password_copy), { copier.copy(made) }, Modifier.testTag("password-copy"), primary = true)
            }
        }
    }
}

@Composable
private fun Mark(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Labeled("") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(checked, onChange, Modifier.testTag(tag))
            Text(label)
        }
    }
}
