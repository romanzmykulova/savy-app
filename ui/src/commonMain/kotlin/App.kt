package im.savy.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.intl.Locale

@Composable
fun SavyApp(modifier: Modifier = Modifier) = SavyTheme {
    CompositionLocalProvider(LocalWords provides wordsOf(Locale.current.language)) {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AddCompanyScreen() }
    }
}
