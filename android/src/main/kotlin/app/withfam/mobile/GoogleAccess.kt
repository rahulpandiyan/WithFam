package app.withfam.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.credentials.*
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.*
import kotlinx.coroutines.launch

@Composable
internal fun GoogleAccess(m: FamilyModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf(false) }
    OutlinedButton(shape=MaterialTheme.shapes.medium, onClick={consent=true}, enabled=!m.busy && !choosing,
        modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {
        Image(painterResource(R.drawable.google_logo),null,Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(if(choosing) "Opening Google…" else "Continue with Google",color=MaterialTheme.colorScheme.onSurface)
    }
    if (consent) AlertDialog(onDismissRequest={consent=false},
        title={Text("Continue with Google")},
        text={Text("We’ll use your Google name and email to sign in or create an account. By continuing, you confirm you’re 18 or older. Your location stays private until you share it.")},
        dismissButton={TextButton({consent=false}) { Text("Cancel", color=MaterialTheme.colorScheme.onSurfaceVariant) }},
        confirmButton={ TextButton({
            consent=false
            choosing=true
            m.clearError()
            m.clearNotice()
            scope.launch {
                try {
                    val option = GetSignInWithGoogleOption.Builder(context.getString(R.string.default_web_client_id)).build()
                    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
                    val result = CredentialManager.create(context).getCredential(context,request).credential
                    require(result.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
                    m.googleLogin(GoogleIdTokenCredential.createFrom(result.data).idToken)
                } catch (_: GetCredentialCancellationException) {
                    // Returning to email is a normal choice.
                } catch (_: NoCredentialException) {
                    m.googleError("Add a Google account on this phone or use email below.")
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    m.googleError("Couldn’t open Google sign-in. Check Google Play services or use email.")
                } finally { choosing=false }
            }
        }) { Text("Continue", color=MaterialTheme.colorScheme.secondary) } })
}
