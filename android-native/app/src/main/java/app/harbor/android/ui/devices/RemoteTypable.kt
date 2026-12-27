package app.harbor.android.ui.devices

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.harbor.android.data.devices.RemoteTyping
import app.harbor.android.i18n.I18n

/** While [active], a paired device's remote can type in this search box. Only for search boxes: never for a password or a key. */
@Composable
fun RemoteTypable(active: Boolean, text: String, hint: String, onText: (String) -> Unit, onSubmit: () -> Unit, onDone: () -> Unit) {
    val value by rememberUpdatedState(text)
    val change by rememberUpdatedState(onText)
    val submit by rememberUpdatedState(onSubmit)
    val done by rememberUpdatedState(onDone)
    DisposableEffect(active) {
        val field = RemoteTyping.Field(I18n.tr(hint), { value }, { change(it) }, { submit() }, { done() })
        if (active) RemoteTyping.add(field)
        onDispose { RemoteTyping.remove(field) }
    }
}
