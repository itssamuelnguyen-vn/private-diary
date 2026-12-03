package app.privatediary.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import app.privatediary.ui.components.NoPersonalizedLearning

/** Follows the system light/dark setting (choosing it comes with Settings, phase 3). */
@Composable
fun DiaryTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        Surface {
            // SPEC 9.1 (T4): every text input of the app, present and future, gets the no-learning flag.
            NoPersonalizedLearning(content = content)
        }
    }
}
