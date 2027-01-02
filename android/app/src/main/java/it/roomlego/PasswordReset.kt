package it.roomlego

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import java.io.IOException

private val emailPattern = Regex(
    """[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*@""" +
        """(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\.)+[A-Za-z]{2,63}"""
)

internal fun validResetEmail(input: String): Boolean {
    val email = input.trim()
    return email.length <= 254 && email.indexOf('@') in 1..64 && emailPattern.matches(email)
}

internal fun passwordResetMessage(error: Exception?): String = passwordResetMessage(
    errorCode = error?.let { (it as? FirebaseAuthException)?.errorCode.orEmpty() },
    networkFailure = error is FirebaseNetworkException || error is IOException
)

internal fun passwordResetMessage(errorCode: String?, networkFailure: Boolean): String {
    return when {
        networkFailure -> "Connessione non disponibile. Riconnettiti a Internet e riprova."
        errorCode == null || errorCode == "ERROR_USER_NOT_FOUND" || errorCode == "ERROR_USER_DISABLED" ->
            "Se l’indirizzo è associato a un account, controlla la posta per impostare la password."
        else -> "Servizio temporaneamente indisponibile. Riprova più tardi."
    }
}

@Composable
internal fun PasswordReset(initial: String, close: () -> Unit, send: (String) -> Unit) {
    var email by remember { mutableStateOf(initial) }
    var tried by remember { mutableStateOf(false) }
    val invalid = tried && !validResetEmail(email)
    HomeDialog("Imposta o recupera password", close) {
        OutlinedTextField(
            email, { email = it }, Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            label = { Text("Email") }, isError = invalid,
            supportingText = { if (invalid) Text("Inserisci un indirizzo email valido.") }
        )
        Button({
            tried = true
            if (validResetEmail(email)) send(email)
        }, Modifier.fillMaxWidth()) { Text("Invia link") }
        TextButton(close) { Text("Annulla") }
    }
}
