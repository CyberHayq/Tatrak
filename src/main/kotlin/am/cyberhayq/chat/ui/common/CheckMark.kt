package am.cyberhayq.chat.ui.common

import am.cyberhayq.chat.ui.theme.iconFill
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The check box of a row that is itself the toggle: a white mark on the accent in both themes. */
@Composable
fun CheckMark(checked: Boolean) =
    Checkbox(
        checked = checked,
        onCheckedChange = null,
        colors = CheckboxDefaults.colors(checkedColor = iconFill(MaterialTheme.colorScheme.primary), checkmarkColor = Color.White),
    )
