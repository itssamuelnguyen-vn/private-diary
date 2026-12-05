package app.privatediary.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme

/** A warning box: `dangerSoft` background, alert icon and `danger` text (no recovery key, OneDrive…). */
@Composable
fun Warning(text: String, tag: String, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CONTROL_RADIUS))
            .background(c.dangerSoft)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AppIcons.Alert, contentDescription = null, tint = c.danger, modifier = Modifier.size(18.dp))
        Text(text, style = AppTheme.type.small, color = c.danger, modifier = Modifier.testTag(tag))
    }
}

/** A note in a dialog (docs/design/desktop-ui.md section 7): `noteBg`, a shield icon, `noteInk` text. */
@Composable
fun NoteBox(text: String, tag: String, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CONTROL_RADIUS))
            .background(c.noteBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AppIcons.Shield, contentDescription = null, tint = c.noteInk, modifier = Modifier.size(18.dp))
        Text(text, style = AppTheme.type.small, color = c.noteInk, modifier = Modifier.testTag(tag))
    }
}
