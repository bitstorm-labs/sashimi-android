package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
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

private val FieldColor = Color(0xFF2A2A30)
private val PlaceholderColor = Color(0xFFA9A9B0)

/**
 * A one-line field for a remote. Moving onto it only focuses it, and OK opens the
 * TV's keyboard: opening it on focus would cover the screen on the way past. Up
 * and Down always leave it, which a text field otherwise keeps for its cursor.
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
) {
    val interaction = remember { MutableInteractionSource() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(7.dp)
    val style = TextStyle(color = SashimiTextPrimary, fontSize = 16.sp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = SashimiTextSecondary, fontSize = 13.sp)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            // First in the chain with the caller's focusRequester, so both see the field itself.
            modifier =
                modifier
                    .onPreviewKeyEvent { event ->
                        val isPress = event.type == KeyEventType.KeyDown
                        when (event.key) {
                            Key.DirectionUp -> true.also { if (isPress) focusManager.moveFocus(FocusDirection.Up) }
                            Key.DirectionDown -> true.also { if (isPress) focusManager.moveFocus(FocusDirection.Down) }
                            Key.DirectionCenter -> true.also { if (isPress) keyboard?.show() }
                            else -> false
                        }
                    }.semantics { contentDescription = label },
            textStyle = style,
            singleLine = true,
            keyboardOptions = keyboardOptions.copy(showKeyboardOnFocus = false),
            keyboardActions = keyboardActions,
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
                    if (value.isEmpty()) Text(placeholder, color = PlaceholderColor, style = style)
                    field()
                }
            },
        )
    }
}
