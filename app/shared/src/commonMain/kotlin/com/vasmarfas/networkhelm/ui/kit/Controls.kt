package com.vasmarfas.networkhelm.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.inputText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composeunstyled.AnchorSide
import com.composeunstyled.CheckedIndicator
import com.composeunstyled.DropdownMenuPanel
import com.composeunstyled.DropdownMenuPanelScope
import com.composeunstyled.DropdownMenuScope
import com.composeunstyled.LocalTextStyle
import com.composeunstyled.Text
import com.composeunstyled.TextInput
import com.composeunstyled.TooltipHost
import com.composeunstyled.TooltipPanel
import com.composeunstyled.UnstyledButton
import com.composeunstyled.UnstyledCheckbox
import com.composeunstyled.UnstyledDropdownMenuItem
import com.composeunstyled.UnstyledIcon
import com.composeunstyled.UnstyledTextField
import com.composeunstyled.UnstyledTooltip
import com.vasmarfas.networkhelm.ui.theme.EvaButton
import com.vasmarfas.networkhelm.ui.theme.EvaEase
import com.vasmarfas.networkhelm.ui.theme.Palette
import com.vasmarfas.networkhelm.ui.theme.Theme
import com.vasmarfas.networkhelm.ui.theme.evaPanel
import com.vasmarfas.networkhelm.ui.theme.evangelionActive
import com.vasmarfas.networkhelm.ui.theme.lit
import com.vasmarfas.networkhelm.ui.theme.on
import com.vasmarfas.networkhelm.ui.theme.panel
import com.vasmarfas.networkhelm.ui.theme.shaded
import org.jetbrains.compose.resources.stringResource
import networkhelm.app.shared.generated.resources.Res
import networkhelm.app.shared.generated.resources.form_hide_secret
import networkhelm.app.shared.generated.resources.form_show_secret
import networkhelm.app.shared.generated.resources.list_live
import networkhelm.app.shared.generated.resources.list_paused

fun Modifier.hand(enabled: Boolean = true): Modifier = if (enabled) pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true) else this

fun Modifier.arrow(): Modifier = pointerHoverIcon(PointerIcon.Default, overrideDescendants = true)

val LocalSubmit = compositionLocalOf<(() -> Unit)?> { null }

private fun Modifier.onEnter(action: (() -> Unit)?): Modifier = if (action == null) this else onPreviewKeyEvent { event ->
    val enter = event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter)
    if (enter) action()
    enter
}

@Composable
fun CountPill(text: String, modifier: Modifier = Modifier) {
    val palette = Theme.palette
    val face = when {
        Theme.classic -> modifier
        Theme.material -> modifier.border(1.dp, palette.faint, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp)
        evangelionActive() -> modifier.background(palette.surface).border(1.5.dp, palette.accent).padding(horizontal = 7.dp, vertical = 1.dp)
        else -> modifier.background(palette.badge, RoundedCornerShape(50)).padding(horizontal = 7.dp)
    }
    if (evangelionActive()) Text(text, face, style = Theme.type.section, color = palette.accent)
    else Text(text, face, style = Theme.type.small, color = if (Theme.classic) palette.muted else palette.text)
}

@Composable
internal fun LiveSwitch(live: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val palette = Theme.palette
    val compact = LocalCompact.current
    val eva = evangelionActive()
    val label = stringResource(if (live) Res.string.list_live else Res.string.list_paused)
    val signal = when {
        live -> palette.success
        eva -> palette.accent
        else -> palette.warning
    }
    val target = touchTarget
    Box(
        modifier.toggleable(live, role = Role.Switch, onValueChange = onChange).hand().padding(horizontal = 2.dp)
            .then(if (compact) Modifier.semantics { contentDescription = label } else Modifier)
            .then(if (target != null) Modifier.heightIn(min = target).widthIn(min = target) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (eva) {
            val face = Modifier.background(palette.workspace).border(2.dp, signal)
            if (compact) {
                Box(face.size(24.dp), contentAlignment = Alignment.Center) {
                    UnstyledIcon(if (live) Lucide.Play else Lucide.Pause, null, Modifier.size(14.dp), tint = signal)
                }
            } else {
                Text(label.uppercase(), face.padding(horizontal = 9.dp, vertical = 3.dp), style = Theme.type.section, color = signal, singleLine = true)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnstyledIcon(if (live) Lucide.Play else Lucide.Pause, null, Modifier.size(if (compact) 14.dp else 10.dp), tint = signal)
                if (!compact) Text(label, style = Theme.type.small, color = if (live) palette.muted else signal, singleLine = true)
            }
        }
    }
}

@Composable
internal fun buttonShape() = when {
    Theme.material -> RoundedCornerShape(50)
    evangelionActive() -> EvaButton
    else -> RoundedCornerShape(Theme.metrics.radius)
}

@Composable
private fun Modifier.evaControl(shape: Shape, active: Boolean, fill: Color? = null): Modifier {
    if (!evangelionActive()) return this
    val palette = Theme.palette
    var focused by remember { mutableStateOf(false) }
    val target = onFocusChanged { focused = it.isFocused }
    return when {
        focused -> target.border(2.dp, fill?.let { palette.on(it) } ?: palette.text, shape)
        active -> target.border(1.5.dp, palette.accent, shape)
        else -> target
    }
}

internal const val MOTION_MILLIS = 150

// inset the outline, keeping adjacent targets the same size
private fun Modifier.toolOutline(palette: Palette, radius: Dp, active: Boolean, enabled: Boolean) = drawBehind {
    val px = 1.dp.toPx()
    val at = Offset(1.5f * px, 1.5f * px)
    val body = Size(size.width - 3 * px, size.height - 3 * px)
    if (body.width <= 0f || body.height <= 0f) return@drawBehind
    val corner = CornerRadius(radius.toPx())
    if (enabled && !active) drawRoundRect(palette.surface, at, body, corner)
    val edge = when {
        !enabled -> palette.line
        active -> palette.accent
        else -> palette.faint
    }
    drawRoundRect(edge, at, body, corner, style = Stroke(px))
}

@Composable
internal fun Color.eased(): Color = when {
    Theme.material -> animateColorAsState(this, tween(MOTION_MILLIS)).value
    evangelionActive() -> animateColorAsState(this, tween(120, easing = EvaEase)).value
    else -> this
}

@Composable
fun ToolbarButton(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    iconOnly: Boolean = false,
    tint: Color? = null,
    // a state that lights the whole button, as Safe Mode taken
    lit: Color? = null,
) {
    val palette = Theme.palette
    val eva = evangelionActive()
    val signal = lit ?: palette.success.takeIf { eva && active && enabled }
    val color = when {
        !enabled -> palette.faint
        signal != null -> palette.on(signal)
        eva -> palette.accent
        else -> palette.text
    }
    val classic = Theme.classic
    val material = Theme.material
    val shown = iconOnly && icon != null
    val shape = buttonShape()
    var cut by remember { mutableStateOf(false) }
    Hint(label, shown || cut) {
        UnstyledButton(
            onClick = onClick,
            enabled = enabled,
            indication = LocalIndication.current,
            contentPadding = PaddingValues(horizontal = if (material) 8.dp else 6.dp),
            modifier = modifier
                .height(Theme.metrics.toolbar)
                .then(touchTarget?.let { Modifier.widthIn(min = it) } ?: Modifier)
                .then(if (classic) Modifier.padding(vertical = 1.dp) else Modifier)
                .clip(shape)
                .background(signal ?: if (active) palette.selection else if (classic) palette.raised else palette.surface.copy(alpha = 0f))
                .evaControl(shape, active && signal == null, signal)
                .then(when {
                    classic -> Modifier.bevel(palette)
                    material || eva || signal != null -> Modifier
                    else -> Modifier.toolOutline(palette, Theme.metrics.radius, active, enabled)
                })
                .hand(enabled),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                if (icon != null) UnstyledIcon(icon, if (shown) label else null, Modifier.size(Theme.metrics.icon), tint = if (enabled && tint != null && (!eva || signal == null)) tint else color)
                if (!shown) DisableSelection {
                    Text(label, style = if (eva) Theme.type.strong else LocalTextStyle.current, color = color, singleLine = true,
                        overflow = TextOverflow.Ellipsis, onTextLayout = { cut = it.hasVisualOverflow })
                }
            }
        }
    }
}

@Composable
fun IconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    hint: (@Composable () -> String)? = null,
) {
    val palette = Theme.palette
    val classic = Theme.classic
    val material = Theme.material
    val shape = buttonShape()
    val eva = evangelionActive()
    val signal = eva && active && enabled
    Hint(description, live = hint) {
        UnstyledButton(
            onClick = onClick,
            enabled = enabled,
            indication = LocalIndication.current,
            modifier = modifier
                .then(if (material) Modifier.size(Theme.metrics.control) else Modifier.size(touchTarget ?: 28.dp, Theme.metrics.row))
                .clip(shape)
                .background(if (signal) palette.success else if (active) palette.selection else if (classic) palette.raised else palette.surface.copy(alpha = 0f))
                .evaControl(shape, false, palette.success.takeIf { signal })
                .then(when {
                    classic -> Modifier.bevel(palette)
                    material || eva -> Modifier
                    else -> Modifier.toolOutline(palette, Theme.metrics.radius, active, enabled)
                })
                .hand(enabled),
        ) {
            val tint = when {
                !enabled -> palette.faint
                signal -> palette.on(palette.success)
                eva -> palette.accent
                active -> palette.text
                else -> palette.muted
            }
            UnstyledIcon(icon, description, Modifier.size(if (material || eva) Theme.metrics.icon else 14.dp), tint = tint)
        }
    }
}

@Composable
fun HintHost(content: @Composable () -> Unit) = TooltipHost(Modifier.fillMaxSize()) { CopyNoticeHost { Selectable(content = content) } }

private val LocalSelecting = compositionLocalOf { false }

// a SelectionContainer inside another one takes the selection, and the keys of copy go to the outer one, which has nothing selected: the
// outer one of a screen holds all its text
@Composable
fun Selectable(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (LocalSelecting.current) {
        Box(modifier) { content() }
    } else {
        CompositionLocalProvider(LocalSelecting provides true) { SelectionContainer(modifier, content = content) }
    }
}

@Composable
fun Hint(text: String, enabled: Boolean = true, live: (@Composable () -> String)? = null, anchor: @Composable () -> Unit) {
    val palette = Theme.palette
    val eva = evangelionActive()
    val shape = RoundedCornerShape(Theme.metrics.radius)
    val face = if (Theme.material) {
        Modifier.padding(4.dp).shadow(3.dp, shape).background(palette.panel).padding(horizontal = 8.dp, vertical = 4.dp)
    } else if (eva) {
        Modifier.background(palette.workspace).border(1.dp, palette.accent).padding(horizontal = 10.dp, vertical = 6.dp)
    } else {
        Modifier.clip(shape).background(palette.surface).border(1.dp, palette.line, shape).padding(horizontal = 6.dp, vertical = 3.dp)
    }
    UnstyledTooltip(
        enabled = enabled,
        panel = {
            TooltipPanel(face) {
                DisableSelection { Text(live?.invoke() ?: text, modifier = Modifier.widthIn(max = 400.dp), color = palette.text, style = if (eva) Theme.type.mono else Theme.type.small) }
            }
        },
        side = AnchorSide.Bottom,
        sideOffset = 4.dp,
        hoverDelayMillis = 600,
        anchor = anchor,
    )
}

@Composable
fun Button(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = false, danger: Boolean = false) {
    val palette = Theme.palette
    val classic = Theme.classic
    val material = Theme.material
    val compact = LocalCompact.current
    val eva = evangelionActive()
    val shape = buttonShape()
    val filled = (primary || danger) && enabled && !classic
    val fill = if (danger) palette.danger else palette.accent
    UnstyledButton(
        onClick = onClick,
        enabled = enabled,
        indication = LocalIndication.current,
        contentPadding = PaddingValues(
            horizontal = when {
                material -> 16.dp
                compact -> 8.dp
                else -> 14.dp
            },
        ),
        modifier = modifier
            .height(if (material && primary && compact) 48.dp else Theme.metrics.control)
            .widthIn(min = 72.dp)
            .then(if (eva && filled) Modifier.drawBehind {
                drawRect(fill.copy(alpha = 0.06f), style = Stroke(12.dp.toPx()))
                drawRect(fill.copy(alpha = 0.1f), style = Stroke(6.dp.toPx()))
            } else Modifier)
            .clip(shape)
            .then(
                when {
                    classic -> Modifier.background(palette.raised).bevel(palette, if (primary && enabled) palette.text else palette.line)
                    material && filled -> Modifier.background(fill.eased())
                    material -> if (enabled) Modifier.border(1.dp, palette.faint, shape) else Modifier.background(palette.text.copy(alpha = 0.12f))
                    eva -> Modifier.background(if (filled) fill else palette.surface).border(2.dp, if (enabled) fill else palette.grid ?: palette.line)
                    else -> Modifier.background(if (filled) fill else palette.surface)
                        .border(1.dp, if (filled) fill else if (enabled) palette.faint else palette.line, shape)
                },
            )
            .evaControl(shape, false, fill.takeIf { filled })
            .hand(enabled),
    ) {
        DisableSelection {
            Text(
                label,
                style = if (material || eva) Theme.type.strong else LocalTextStyle.current,
                color = when {
                    !enabled -> palette.faint
                    filled -> palette.on(fill)
                    danger -> palette.danger
                    material || eva -> palette.accent
                    else -> palette.text
                },
                singleLine = true,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// without it an empty field is lower than its hint, and the tails of g and y in the hint were cut off
private val WHOLE_LINE = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

@Composable
fun TextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    placeholder: String? = null,
    mono: Boolean = false,
    error: Boolean = false,
    inputTransformation: InputTransformation? = null,
    wrap: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = Theme.palette
    val material = Theme.material
    val shape = RoundedCornerShape(Theme.metrics.radius)
    var focused by remember { mutableStateOf(false) }
    val eva = evangelionActive()
    val ring = focused && !readOnly
    // a menu of the field inside the SelectionContainer of HintHost crashes the page of the browser (CMP-2326)
    DisableSelection {
        UnstyledTextField(
            state = state,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = (if (mono || eva) Theme.type.mono else Theme.type.body).copy(lineHeightStyle = WHOLE_LINE),
            textColor = if (enabled) palette.text else palette.faint,
            cursorBrush = SolidColor(palette.accent),
            selectionColors = LocalTextSelectionColors.current,
            lineLimits = if (wrap) TextFieldLineLimits.MultiLine() else TextFieldLineLimits.SingleLine,
            inputTransformation = inputTransformation,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = modifier
                .onEnter(LocalSubmit.current.takeIf { enabled && !readOnly })
                .onFocusChanged { focused = it.isFocused }
                .then(if (wrap) Modifier.heightIn(min = Theme.metrics.control) else Modifier.height(Theme.metrics.control))
                .clip(shape)
                .background(if (readOnly) palette.raised else if (eva) palette.workspace else palette.surface)
                .border(if ((material || eva) && ring) 2.dp else if (eva) 1.5.dp else 1.dp, if (error) palette.danger else if (ring) palette.accent else if (material) palette.faint else palette.line, shape)
                .padding(horizontal = if (material) 10.dp else 6.dp, vertical = if (wrap) 4.dp else 0.dp),
        ) {
            val hint: (@Composable () -> Unit)? = placeholder?.let { { Text(it, color = palette.faint, style = LocalTextStyle.current.copy(lineHeightStyle = WHOLE_LINE)) } }
            if (trailing == null) {
                TextInput(Modifier.fillMaxHeight().wrapContentHeight(), placeholder = hint)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val input = Modifier.weight(1f)
                    TextInput(if (wrap) input else input.fillMaxHeight().wrapContentHeight(), placeholder = hint)
                    trailing()
                }
            }
        }
    }
}

// a layer that only draws lets presses through to what lies under it; a dialog that may be left asks to be closed by a press outside its panel
@Composable
fun Modifier.scrim(color: Color, onDismiss: (() -> Unit)? = null): Modifier {
    val dismiss by rememberUpdatedState(onDismiss)
    val focus = remember { FocusRequester() }
    var inside by remember { mutableStateOf(false) }
    LaunchedEffect(onDismiss != null) { if (!inside) focus.requestFocus() }
    return background(color)
        .pointerInput(Unit) { detectTapGestures { dismiss?.invoke() } }
        .onKeyEvent { event -> (event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) dismiss?.invoke() } }
        .focusProperties { onExit = { if (requestedFocusDirection != FocusDirection.Enter) cancelFocusChange() } }
        .onFocusChanged { inside = it.hasFocus }
        .focusRequester(focus)
        .focusable()
}

// the scroll goes between the face and the inner padding, so that the padding scrolls with the content;
// a press on the panel itself must not reach the scrim, which would take it for a press outside
@Composable
fun Modifier.dialogPanel(padding: Dp, scroll: ScrollState? = null): Modifier {
    val palette = Theme.palette
    val material = Theme.material
    val face = if (material) {
        val shape = RoundedCornerShape(28.dp)
        val shown = remember { Animatable(0f) }
        LaunchedEffect(Unit) { shown.animateTo(1f, tween(MOTION_MILLIS)) }
        graphicsLayer {
            alpha = shown.value
            scaleX = 0.96f + 0.04f * shown.value
            scaleY = scaleX
        }.shadow(6.dp, shape).background(palette.panel)
    } else if (evangelionActive()) {
        evaPanel(palette, hazard = padding >= 8.dp)
    } else {
        val shape = RoundedCornerShape(Theme.metrics.radius)
        background(palette.surface, shape).border(1.dp, palette.line, shape)
    }
    val inner = when {
        !material -> padding
        LocalCompact.current -> 16.dp
        else -> 20.dp
    }
    return face.pointerInput(Unit) { detectTapGestures { } }.then(if (scroll != null) Modifier.verticalScroll(scroll) else Modifier).padding(inner)
}

@Composable
fun SecretField(state: TextFieldState, modifier: Modifier = Modifier, enabled: Boolean = true, onGo: (() -> Unit)? = null) {
    val palette = Theme.palette
    val material = Theme.material
    val shape = RoundedCornerShape(Theme.metrics.radius)
    var shown by remember(state, enabled) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var restore by remember(state, enabled) { mutableStateOf<TextRange?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(shown) {
        restore?.let { saved ->
            focus.requestFocus()
            state.edit { selection = saved }
            restore = null
        }
    }
    val scroll = rememberScrollState()
    val keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = if (onGo != null) ImeAction.Go else ImeAction.Default)
    val action: KeyboardActionHandler? = onGo?.let { go -> KeyboardActionHandler { go() } }
    val eva = evangelionActive()
    val style = (if (eva) Theme.type.mono else Theme.type.body).copy(color = if (enabled) palette.text else palette.faint)
    val cursor = SolidColor(palette.accent)
    val field = modifier
        .onEnter(LocalSubmit.current.takeIf { enabled })
        .focusRequester(focus)
        .semantics {
            if (!shown) {
                val mask = AnnotatedString("\u2022".repeat(state.text.length))
                editableText = mask
                inputText = mask
            }
        }
        .onFocusChanged { focused = it.isFocused }
        .height(Theme.metrics.control)
        .clip(shape)
        .background(if (eva) palette.workspace else palette.surface)
        .border(if ((material || eva) && focused) 2.dp else if (eva) 1.5.dp else 1.dp, if (focused) palette.accent else if (material) palette.faint else palette.line, shape)
        .padding(start = if (material) 10.dp else 6.dp, end = if (material) 8.dp else 2.dp)
    val decorator = TextFieldDecorator { input ->
        Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { input() }
            UnstyledButton(
                onClick = {
                    if (focused) restore = state.selection
                    shown = !shown
                },
                enabled = enabled,
                indication = LocalIndication.current,
                modifier = Modifier.size(touchTarget ?: 20.dp).focusProperties { canFocus = false }.hand(),
            ) {
                val description = stringResource(if (shown) Res.string.form_hide_secret else Res.string.form_show_secret)
                UnstyledIcon(if (shown) Lucide.EyeOff else Lucide.Eye, description, Modifier.size(14.dp), tint = palette.muted)
            }
        }
    }
    DisableSelection {
        if (shown) {
            // BasicSecureTextField blocks Copy and Cut even in Visible mode, so revealing switches to a plain single-line field
            BasicTextField(
                state = state,
                modifier = field,
                enabled = enabled,
                textStyle = style,
                keyboardOptions = keyboard,
                onKeyboardAction = action,
                lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = cursor,
                decorator = decorator,
                scrollState = scroll,
            )
        } else {
            BasicSecureTextField(
                state = state,
                modifier = field,
                enabled = enabled,
                keyboardOptions = keyboard,
                onKeyboardAction = action,
                textObfuscationMode = TextObfuscationMode.System,
                textStyle = style,
                cursorBrush = cursor,
                decorator = decorator,
                scrollState = scroll,
            )
        }
    }
}

@Composable
fun Checkbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, unset: Boolean = false) {
    val palette = Theme.palette
    val material = Theme.material
    val eva = evangelionActive()
    val filled = checked && enabled && !Theme.classic && !eva
    val shape = RoundedCornerShape(if (Theme.classic || eva) 0.dp else if (material) 2.dp else 3.dp)
    val box = if (material || eva) 18.dp else 16.dp
    val mark = if (material) 14.dp else 12.dp
    val target = touchTarget ?: box
    // the focus rings the box: the overlay of the theme would grey it as if it were read only
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val edge = when {
        eva && focused -> palette.text
        eva && enabled -> palette.accent
        focused && filled -> palette.text
        filled || focused -> palette.accent
        Theme.classic -> palette.line
        enabled -> palette.muted
        else -> palette.faint
    }
    val ground = when {
        filled -> palette.accent
        eva -> if (enabled && hovered) palette.selection else palette.workspace
        !enabled || hovered && !Theme.classic -> palette.raised
        else -> palette.surface
    }
    UnstyledCheckbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        interactionSource = interactions,
        modifier = modifier.size(target).hand(enabled),
    ) {
        Box(Modifier.size(target), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(box)
                    .clip(shape)
                    .background(ground.eased())
                    .border(if (material && !filled || focused) 2.dp else if (eva) 1.5.dp else 1.dp, edge.eased(), shape),
                contentAlignment = Alignment.Center,
            ) {
                if (unset && !checked) UnstyledIcon(Lucide.Minus, null, Modifier.size(mark), tint = palette.faint)
                CheckedIndicator {
                    if (eva) Box(Modifier.size(10.dp).background(if (enabled) palette.success else palette.faint))
                    else UnstyledIcon(Lucide.Check, null, Modifier.size(mark), tint = if (filled) palette.on(palette.accent) else if (enabled) palette.text else palette.muted)
                }
            }
        }
    }
}

@Composable
internal fun EvaSwitch(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = Theme.palette
    val target = touchTarget ?: 22.dp
    val position = animateFloatAsState(if (on) 1f else 0f, tween(120, easing = EvaEase))
    var focused by remember { mutableStateOf(false) }
    val signal = when {
        !enabled -> palette.faint
        on -> palette.success
        else -> palette.accent
    }
    Box(
        modifier.size(maxOf(44.dp, target), target)
            .onFocusChanged { focused = it.isFocused }
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .hand(enabled),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(44.dp, 22.dp).background(palette.workspace)
                .border(if (focused) 2.dp else 1.5.dp, if (focused) palette.text else signal)
                .drawBehind {
                    if (on && enabled) drawRect(signal.copy(alpha = 0.16f))
                    val pad = 2.5.dp.toPx()
                    val side = minOf(size.width, size.height) - 2 * pad
                    if (side > 0) drawRect(signal, Offset(pad + (size.width - side - 2 * pad) * position.value, pad), Size(side, side))
                },
        )
    }
}

@Composable
fun Toggle(on: Boolean, title: String, hint: String?, tag: String, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val eva = evangelionActive()
    val palette = Theme.palette
    val panel = if (eva) Modifier.fillMaxWidth().background(palette.surface).border(1.dp, palette.grid ?: palette.line)
        .padding(horizontal = 10.dp, vertical = 6.dp) else Modifier
    Row(panel, verticalAlignment = if (eva) Alignment.CenterVertically else Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!eva) Checkbox(on, onChange, Modifier.testTag(tag), enabled)
        val label = if (eva) Modifier.weight(1f) else Modifier.padding(top = touchTarget?.let { (it - 20.dp) / 2 } ?: 0.dp)
        Column(label, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            DisableSelection {
                Text(title, Modifier.clickable(enabled) { onChange(!on) }.hand(enabled), color = if (enabled) palette.text else palette.faint,
                    style = if (eva) Theme.type.strong else LocalTextStyle.current)
            }
            if (hint != null) Text(hint, color = palette.muted, style = Theme.type.small)
        }
        if (eva) EvaSwitch(on, onChange, Modifier.testTag(tag).semantics { contentDescription = title }, enabled)
    }
}

fun Modifier.bevel(palette: Palette, edge: Color = palette.line): Modifier = drawBehind {
    val px = 1.dp.toPx()
    val right = size.width - px
    val bottom = size.height - px
    drawRect(edge, Offset(px / 2, px / 2), Size(size.width - px, size.height - px), style = Stroke(px))
    drawLine(palette.lit, Offset(px, px * 1.5f), Offset(right - px, px * 1.5f), px)
    drawLine(palette.lit, Offset(px * 1.5f, px), Offset(px * 1.5f, bottom - px), px)
    drawLine(palette.shaded, Offset(px, bottom - px / 2), Offset(right, bottom - px / 2), px)
    drawLine(palette.shaded, Offset(right - px / 2, px), Offset(right - px / 2, bottom), px)
}

fun Modifier.sunken(palette: Palette): Modifier = drawBehind {
    val px = 1.dp.toPx()
    drawLine(palette.line, Offset(0f, px / 2), Offset(size.width, px / 2), px)
    drawLine(palette.line, Offset(px / 2, 0f), Offset(px / 2, size.height), px)
    drawLine(palette.lit, Offset(0f, size.height - px / 2), Offset(size.width, size.height - px / 2), px)
    drawLine(palette.lit, Offset(size.width - px / 2, 0f), Offset(size.width - px / 2, size.height), px)
}

val LabelWidth = 110.dp

@Composable
fun Labeled(label: String, field: @Composable () -> Unit) {
    val eva = evangelionActive()
    val color = if (eva) Theme.palette.accent else Theme.palette.muted
    val style = if (eva) Theme.type.section else LocalTextStyle.current
    if (LocalCompact.current) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (label.isNotEmpty()) Text(label, color = color, style = style)
            field()
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.width(LabelWidth), color = color, style = style, textAlign = TextAlign.End)
        field()
    }
}

// the popup leaves width and height unbounded and pushes a panel past the window back over the phone bars;
// the cap to the room left and the padding under the panel keep it above the bars and the keyboard
@Composable
fun DropdownMenuScope.MenuPanel(
    scroll: ScrollState = rememberScrollState(),
    focus: FocusRequester? = null,
    header: (@Composable () -> Unit)? = null,
    minWidth: Dp = 0.dp,
    content: @Composable DropdownMenuPanelScope.() -> Unit,
) {
    val palette = Theme.palette
    val shape = RoundedCornerShape(Theme.metrics.radius)
    BlockWindowKeys()
    val bars = WindowInsets.safeDrawing.asPaddingValues()
    val below = bars.calculateBottomPadding() + 8.dp
    val room = LocalWindowInfo.current.containerDpSize.height - bars.calculateTopPadding() - below - 8.dp
    val material = Theme.material
    val face = when {
        material -> Modifier.shadow(3.dp, shape).background(palette.panel)
        evangelionActive() -> Modifier.background(palette.surface).border(1.5.dp, palette.accent)
        else -> Modifier.clip(shape).background(palette.surface).border(1.dp, palette.line, shape)
    }
    val panel = Modifier.widthIn(min = minWidth).width(IntrinsicSize.Max).heightIn(max = room).then(face)
        .then(if (focus != null) Modifier.onFocusChanged { if (it.isFocused) focus.requestFocus() } else Modifier)
    val inset = if (Theme.classic) 0.dp else if (material) 8.dp else 4.dp
    DisableSelection {
        // room for the shadow, which the popup would cut at its edges
        Box(Modifier.padding(bottom = below).then(if (material) Modifier.padding(4.dp) else Modifier)) {
            if (header == null) {
                DropdownMenuPanel(panel.verticalScroll(scroll).padding(vertical = inset), content = content)
            } else {
                DropdownMenuPanel(panel.padding(vertical = inset)) {
                    Column {
                        header()
                        Column(Modifier.verticalScroll(scroll)) { content() }
                    }
                }
            }
        }
    }
}

@Composable
fun DropdownItem(onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, content: @Composable () -> Unit) {
    val palette = Theme.palette
    val material = Theme.material
    val eva = evangelionActive()
    val line = if (Theme.classic) Modifier.drawBehind { drawLine(palette.divider ?: palette.line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx()) } else Modifier
    val face = if (material) {
        Modifier.padding(horizontal = 4.dp).clip(RoundedCornerShape(50)).background(if (selected) palette.selection else Color.Transparent)
    } else if (eva && selected) {
        Modifier.background(palette.selection).drawBehind {
            drawRect(palette.accent, size = Size(3.dp.toPx(), size.height))
        }
    } else {
        Modifier.background(if (selected) palette.selection else palette.surface)
    }
    val least = menuTarget ?: if (material || eva) Theme.metrics.menuItem else 0.dp
    UnstyledDropdownMenuItem(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().then(face).then(line).hand(),
        indication = LocalIndication.current,
    ) {
        Box(Modifier.heightIn(min = least).padding(horizontal = if (material) 12.dp else 10.dp, vertical = if (dense) 2.dp else 4.dp), contentAlignment = Alignment.CenterStart) {
            if (eva) CompositionLocalProvider(LocalTextStyle provides Theme.type.strong) { content() }
            else content()
        }
    }
}

@Composable
fun MenuSeparator() {
    Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).height(1.dp).background(Theme.palette.line))
}
