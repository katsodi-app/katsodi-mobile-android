package watch.katsodi.app.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import watch.katsodi.app.data.auth.AuthState
import watch.katsodi.app.domain.Links
import watch.katsodi.app.ui.ShellViewModel
import watch.katsodi.app.ui.components.ButtonKind
import watch.katsodi.app.ui.components.KButton
import watch.katsodi.app.ui.components.KIconButton
import watch.katsodi.app.ui.components.KTextField
import watch.katsodi.app.ui.components.PageHero
import watch.katsodi.app.ui.components.gutter
import watch.katsodi.app.ui.icons.KIcons
import watch.katsodi.app.ui.openExternal
import watch.katsodi.app.ui.theme.K

/**
 * Sign in (spec §7.1). The password goes to Supabase only and is never stored;
 * the screen is FLAG_SECURE so it does not appear in recents screenshots.
 */
@Composable
fun SignInScreen(vm: ShellViewModel, onDone: () -> Unit) {
    val c = K.colors
    val s = K.strings
    val context = LocalContext.current
    val auth by vm.auth.collectAsStateWithLifecycle()
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(auth) {
        if (auth is AuthState.SignedIn) onDone()
    }
    val working = auth == AuthState.Authenticating
    val error = (auth as? AuthState.SignedOut)?.errorKey
    val submit = { if (!working) vm.session.signIn(email, password) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = gutter(), vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        KIconButton(KIcons.get("back"), s["back"], onDone)
        Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PageHero(null, s["signInDisplay"], s["signInAccent"], s["signInIntro"])
            KTextField(
                email, { email = it }, s["email"],
                Modifier.fillMaxWidth(),
                icon = "user", maxLength = 320,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            )
            KTextField(
                password, { password = it }, s["password"],
                Modifier.fillMaxWidth(),
                icon = "lock", maxLength = 128,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    KButton(s[if (shown) "androidHidePassword" else "androidShowPassword"], { shown = !shown }, kind = ButtonKind.Quiet)
                },
            )
            if (error != null) Text(s[error], color = c.danger, style = MaterialTheme.typography.bodyMedium)
            KButton(
                s[if (working) "signInWorking" else "signIn"], submit, Modifier.fillMaxWidth(),
                kind = ButtonKind.Accent, large = true, enabled = !working,
            )
            Text(s["signInWebsiteHint"], color = c.muted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KButton(s["signUpOnWebsite"], { openExternal(context, Links.SIGN_UP) }, kind = ButtonKind.Quiet)
                KButton(s["forgotPasswordOnWebsite"], { openExternal(context, Links.FORGOT_PASSWORD) }, kind = ButtonKind.Quiet)
            }
            if (vm.session.sessionOnly) Text(s["androidSessionOnly"], color = c.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
