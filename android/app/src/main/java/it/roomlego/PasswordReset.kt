package it.roomlego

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
