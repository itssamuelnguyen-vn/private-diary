package app.privatediary.ui.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.data.db.TemplateEntity
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.templates.templateName

/** Which template to insert. */
@Composable
internal fun TemplatePicker(templates: List<TemplateEntity>, onPick: (TemplateEntity) -> Unit, onClose: () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.editor_insert_template)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                templates.forEach { template ->
                    DropdownMenuItem(
                        text = { Text(templateName(template)) },
                        onClick = {
                            onPick(template)
                            onClose()
                        },
                        modifier = Modifier.testTag(UiTags.TEMPLATE_PICK_PREFIX + template.id),
                    )
                }
            }
        },
    )
}
