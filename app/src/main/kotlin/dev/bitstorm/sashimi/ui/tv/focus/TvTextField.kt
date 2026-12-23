package dev.bitstorm.sashimi.ui.tv.focus

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val FieldColor = Color(0xFF2A2A30)
private val PlaceholderColor = Color(0xFFA9A9B0)

/** After Next, for this long, Go on an empty field is taken for a second press of Next: it is the same key. */
internal const val SECOND_NEXT_MS = 1_000L

/** Lets a caller move to a field and start typing in it, as the keyboard's Next does. */
@Stable
class TvTextFieldState {
    val focusRequester = FocusRequester()
    internal var isEditing by mutableStateOf(false)

    /** To be focused once it can be typed in, see [edit]. */
    internal var isWanted by mutableStateOf(false)
    private var handedOverAt: Long? = null

    /**
     * Ready for typing first, focused after: the keyboard then goes from the other field
     * to this one without closing. The other way round it closes there while it opens here,
     * and could end up closed, or on screen and dead.
     */
    fun edit() {
        isEditing = true
        isWanted = true
        handedOverAt = SystemClock.uptimeMillis()
    }

    internal fun isJustHandedOver() = handedOverAt?.let { SystemClock.uptimeMillis() - it < SECOND_NEXT_MS } == true
}

/**
 * A one-line field for a remote. Moving onto it only focuses it, and OK opens the
 * TV's keyboard, as does Enter on a keyboard or a pointer's click: opening it on
 * focus would cover the screen on the way past. Up
 * and Down always leave it, which a text field otherwise keeps for its cursor.
 *
 * It is read-only until OK, since this text field ignores
 * `KeyboardOptions.showKeyboardOnFocus` (only the TextFieldState one honours it).
 */
@Composable
fun TvTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    isPassword: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    state: TvTextFieldState = remember { TvTextFieldState() },
) {
    val interaction = remember { MutableInteractionSource() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(interaction, state) {
        interaction.interactions.collect { if (it is PressInteraction.Release) state.isEditing = true }
    }
    val typing = LocalTvTyping.current
    // Leaves with the field, and what was about to be submitted with it.
    val scope = rememberCoroutineScope()
    var submission by remember { mutableStateOf<Job?>(null) }
    // On a real keyboard, or by a phone's remote app. The TV's own may then never come up.
    var hasTyped by remember(state.isEditing) { mutableStateOf(false) }
    if (state.isEditing) WhileTyping(state, onStop = { state.isEditing = false })
    LaunchedEffect(state.isWanted) {
        if (state.isWanted) {
            state.isWanted = false
            state.focusRequester.requestFocus()
        }
    }
    val shape = RoundedCornerShape(7.dp)
    val style = TextStyle(color = SashimiTextPrimary, fontSize = 16.sp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = SashimiTextSecondary, fontSize = 13.sp)
        BasicTextField(
            value = value,
            onValueChange = {
                hasTyped = true
                onValueChange(it)
            },
            readOnly = !state.isEditing,
            modifier =
                modifier
                    .focusRequester(state.focusRequester)
                    .onFocusChanged { if (!it.isFocused) state.isEditing = false }
                    .onPreviewKeyEvent { event ->
                        val isPress = event.type == KeyEventType.KeyDown
                        // A held key counts once, or the repeats of the Enter that opened the keyboard would submit.
                        val isFresh = isPress && event.nativeKeyEvent.repeatCount == 0
                        when (event.key) {
                            Key.DirectionUp -> true.also { if (isPress) focusManager.moveFocus(FocusDirection.Up) }
                            Key.DirectionDown -> true.also { if (isPress) focusManager.moveFocus(FocusDirection.Down) }
                            in OkKeys ->
                                when {
                                    !isFresh || submission?.isActive == true -> true
                                    !state.isEditing -> true.also { state.isEditing = true }
                                    // For a keyboard closed with Back, which leaves the field editable, and for
                                    // one that isn't up yet: some remotes send Enter for OK.
                                    event.key == Key.DirectionCenter || !(typing.hasOpened() || hasTyped) ->
                                        true.also {
                                            typing.start(state)
                                            keyboard?.show()
                                        }
                                    // Enter while typing submits, which the field does itself.
                                    else -> false
                                }
                            // Not to be submitted after all. Back still does what it does.
                            Key.Back -> false.also { submission?.cancel() }
                            else -> false
                        }
                    }.semantics { contentDescription = label },
            textStyle = style,
            singleLine = true,
            keyboardOptions = keyboardOptions,
            keyboardActions =
                KeyboardActions(
                    onDone = keyboardActions.onDone,
                    // Submitted: the keyboard would cover whatever comes of it.
                    onGo =
                        keyboardActions.onGo?.let { submit ->
                            {
                                val isSecondNext = value.isEmpty() && state.isJustHandedOver()
                                if (submission?.isActive != true && !isSecondNext) {
                                    submission =
                                        scope.launch {
                                            keyboard?.hide()
                                            typing.awaitKeyboardClosed()
                                            state.isEditing = false
                                            submit()
                                        }
                                }
                            }
                        },
                    onNext = keyboardActions.onNext,
                    onPrevious = keyboardActions.onPrevious,
                    onSearch = keyboardActions.onSearch,
                    onSend = keyboardActions.onSend,
                ),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            interactionSource = interaction,
            cursorBrush = SolidColor(Color.White),
            decorationBox = { field ->
                Box(
                    Modifier
                        .tvFocusRing(interaction.isHighlighted(), shape)
                        .background(FieldColor, shape)
                        .fillMaxWidth()
                        .height(46.dp)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        val isFocused by interaction.collectIsFocusedAsState()
                        // Beside the cursor, not under it. The field draws no cursor while read-only.
                        Text(placeholder, Modifier.padding(start = if (isFocused) 8.5.dp else 0.dp), PlaceholderColor, style = style)
                        if (isFocused && !state.isEditing) Box(Modifier.size(1.5.dp, 21.dp).background(Color.White))
                    }
                    field()
                }
            },
        )
    }
}
