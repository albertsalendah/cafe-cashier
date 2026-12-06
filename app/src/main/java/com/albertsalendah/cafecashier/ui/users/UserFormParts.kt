package com.albertsalendah.cafecashier.ui.users

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.albertsalendah.cafecashier.R
import com.albertsalendah.cafecashier.data.db.AppUser
import com.albertsalendah.cafecashier.domain.PIN_MAX_LENGTH
import com.albertsalendah.cafecashier.domain.UserFormError
import com.albertsalendah.cafecashier.domain.UserRole

// Pieces shared by the first-run screen, Staff accounts and the user access page.

// Digits only, at most PIN_MAX_LENGTH of them. Callers keep the value in plain remember on purpose:
// a PIN must not end up in saved instance state.
@Composable
fun PinField(label: String, value: String, onChange: (String) -> Unit, isError: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= PIN_MAX_LENGTH && it.all(Char::isDigit)) onChange(it) },
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun userFormErrorText(error: UserFormError): String = stringResource(
    when (error) {
        UserFormError.NAME_INVALID -> R.string.user_error_name
        UserFormError.NAME_TAKEN -> R.string.user_error_name_taken
        UserFormError.PIN_INVALID -> R.string.user_error_pin
        UserFormError.PIN_MISMATCH -> R.string.user_error_pin_mismatch
        UserFormError.LAST_ADMIN -> R.string.user_error_last_admin
    }
)

@Composable
fun roleName(role: UserRole): String =
    stringResource(if (role == UserRole.ADMIN) R.string.user_role_admin else R.string.user_role_staff)

/** "Admin", or "Staff · deactivated". */
@Composable
fun roleLine(user: AppUser): String {
    val role = roleName(user.role)
    return if (user.active) role else stringResource(R.string.user_role_deactivated, role)
}
