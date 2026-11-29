package org.petkitlocal.feature.auth

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.petkitlocal.core.designsystem.component.PkCard
import org.petkitlocal.core.designsystem.icon.PkIcons
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.core.domain.auth.SignInFailure

/** The three fields: the server's address, the password, and this phone's name (folded away). */
@Composable
internal fun SignInForm(uiState: SignInUiState, actions: SignInActions, focus: SignInFocus, submit: () -> Unit) {
    val addressError = (uiState.failure as? SignInFailure.InvalidAddress)?.problem
    val passwordError = when (uiState.failure) {
        SignInFailure.PasswordMissing -> stringResource(R.string.auth_error_password_missing)
        is SignInFailure.WrongPassword -> stringResource(R.string.auth_error_wrong_password)
        else -> null
    }
    PkCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(PkTheme.spacing.s)) {
            PkTextField(
                value = uiState.address,
                onValueChange = actions.onAddressChange,
                label = stringResource(R.string.auth_address_label),
                placeholder = stringResource(R.string.auth_address_placeholder),
                supporting = when {
                    addressError != null -> addressProblemMessage(addressError)
                    uiState.plainHttpWarning -> stringResource(R.string.auth_plain_http_warning)
                    else -> null
                },
                isError = addressError != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.focusRequester(focus.address).testTag(SignInTestTags.ADDRESS),
            )
            PkPasswordField(
                value = uiState.password,
                onValueChange = actions.onPasswordChange,
                label = stringResource(R.string.auth_password_label),
                visible = uiState.passwordVisible,
                supporting = passwordError,
                isError = passwordError != null,
                imeAction = ImeAction.Done,
                onImeAction = submit,
                trailing = { PasswordVisibilityButton(uiState.passwordVisible, actions.onTogglePasswordVisibility) },
                modifier = Modifier.focusRequester(focus.password).testTag(SignInTestTags.PASSWORD),
            )
            PhoneName(uiState, actions, submit)
        }
    }
}

/** The eye in the password field; TalkBack says what it will do. */
@Composable
internal fun PasswordVisibilityButton(visible: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (visible) PkIcons.VisibilityOff else PkIcons.Visibility,
            contentDescription = stringResource(
                if (visible) R.string.auth_password_hide else R.string.auth_password_show,
            ),
            tint = PkTheme.colors.onSurfaceMuted,
        )
    }
}

/**
 * The name the panel lists this phone under. Prefilled with the model and rarely changed, so it is
 * one line until opened; opened, it is the field with what the name is for.
 */
@Composable
private fun PhoneName(uiState: SignInUiState, actions: SignInActions, submit: () -> Unit) {
    val expanded = uiState.phoneNameExpanded
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PkTheme.spacing.xs),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PkTheme.spacing.minTouchTarget)
            .clip(PkTheme.shapes.field)
            .clickable(
                onClickLabel = stringResource(
                    if (expanded) R.string.auth_phone_name_close else R.string.auth_phone_name_edit,
                ),
                role = Role.Button,
                onClick = actions.onTogglePhoneName,
            )
            .testTag(SignInTestTags.PHONE_NAME_ROW),
    ) {
        Text(
            if (expanded) {
                stringResource(R.string.auth_phone_name_title)
            } else {
                stringResource(R.string.auth_phone_name_row, uiState.phoneName)
            },
            style = PkTheme.typography.bodyMedium,
            color = PkTheme.colors.onSurfaceMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            if (expanded) PkIcons.ExpandLess else PkIcons.ExpandMore,
            contentDescription = null,
            tint = PkTheme.colors.onSurfaceMuted,
            modifier = Modifier.size(20.dp),
        )
    }
    if (expanded) {
        PkTextField(
            value = uiState.phoneName,
            onValueChange = actions.onPhoneNameChange,
            label = stringResource(R.string.auth_phone_name_label),
            supporting = stringResource(R.string.auth_phone_name_help),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.testTag(SignInTestTags.PHONE_NAME),
        )
    }
}

@Suppress("LongParameterList") // A text field's own parameters, passed through.
@Composable
internal fun PkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supporting: String? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = PkTheme.colors.onSurfaceMuted) } },
        supportingText = supporting?.let { { SupportingText(it, isError) } },
        isError = isError,
        singleLine = true,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        trailingIcon = trailing,
        shape = PkTheme.shapes.field,
        textStyle = PkTheme.typography.bodyLarge,
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * A password field: [PkTextField]'s look, with the text masked unless [visible]. A secure field keeps
 * its text in a [TextFieldState], so the screen's string is copied in when it changes from outside
 * (the view model clears a rejected password) and every edit is reported through [onValueChange];
 * that copy is not an edit and is never reported back.
 * The IME action runs [onImeAction] when given, else its default (Next moves the focus on).
 */
@Suppress("LongParameterList") // A text field's own parameters, passed through.
@Composable
internal fun PkPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    imeAction: ImeAction,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    isError: Boolean = false,
    onImeAction: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val state = rememberTextFieldState(value)
    val screenValue by rememberUpdatedState(value)
    val reportChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(state) {
        // Only what the user typed is an edit. The text copied in from the screen already is the
        // screen's value, and echoing it would undo what came with it: the view model clears a
        // rejected password together with setting its error, and an edit clears the error.
        snapshotFlow { state.text.toString() }.collect { if (it != screenValue) reportChange(it) }
    }
    OutlinedSecureTextField(
        state = state,
        label = { Text(label) },
        supportingText = supporting?.let { { SupportingText(it, isError) } },
        isError = isError,
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        onKeyboardAction = onImeAction?.let { action -> KeyboardActionHandler { action() } },
        trailingIcon = trailing,
        shape = PkTheme.shapes.field,
        textStyle = PkTheme.typography.bodyLarge,
        modifier = modifier.fillMaxWidth(),
    )
}

/** The line under a field: its error in the danger colour, or its help; TalkBack reads it out. */
@Composable
private fun SupportingText(text: String, isError: Boolean) {
    Text(
        text,
        color = if (isError) PkTheme.colors.danger else PkTheme.colors.onSurfaceMuted,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}
