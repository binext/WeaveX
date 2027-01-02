package com.binext.weavex.ui.content

import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.ui.miuix.PopupChoice
import h.Hchat.ui.miuix.TemplateVariable

@Composable
internal fun SettingsSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary,
        fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun SettingsHint(text: String) {
    Text(text, color = SettingsSurfaces.secondary(), fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
internal fun SettingsDivider() = HorizontalDivider(color = SettingsSurfaces.divider())

@Composable
internal fun SettingsSwitch(
    checked: Boolean, title: String, summary: String, onCheckedChange: (Boolean) -> Unit,
) = AppearanceSettingsSwitch(title, checked, summary, onCheckedChange = onCheckedChange)

@Composable
internal fun SettingsEntry(title: String, summary: String, onClick: () -> Unit) =
    SettingsValueEntry(title, null, summary, onClick)

@Composable
internal fun SettingsInputField(title: String, summary: String, value: String, minLines: Int = 1, onValueChange: (String) -> Unit) {
    TextField(value, onValueChange, Modifier.fillMaxWidth(), label = { Text(title) },
        placeholder = { Text(summary) }, minLines = minLines, singleLine = minLines == 1)
}

@Composable
internal fun SettingsNumber(title: String, summary: String, value: String, onValueChange: (String) -> Unit) {
    SettingsNumberField("$title（$summary）", value, onValueChange,
        if (value.toIntOrNull()?.let { it >= 0 } == true) null else "请填写非负整数")
}

@Composable
internal fun <T> SettingsMenu(
    title: String, summary: String, options: List<PopupChoice<T>>,
    currentValue: T, onValueChanged: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SettingsEntry(title, summary) { expanded = true }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label, fontWeight = if (option.value == currentValue) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { expanded = false; onValueChanged(option.value) },
                )
            }
        }
    }
}

@Composable
internal fun SettingsVariableField(
    title: String, summary: String, value: String, variables: List<TemplateVariable>,
    minLines: Int = 1, multipleFields: Boolean = true, onValueChange: (String) -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    }
    fun update(next: TextFieldValue) {
        field = next
        onValueChange(next.text)
    }
    val group = LocalSettingsTokenGroup.current
    TextField(
        field, ::update,
        Modifier.fillMaxWidth().onFocusChanged {
            if (it.isFocused && multipleFields) group?.focus(title)
        },
        label = { Text(title) }, minLines = minLines.coerceAtMost(3), maxLines = 6,
    )
    if (summary.isNotBlank() && summary != "支持变量" && summary != "支持下方变量") SettingsHint(summary)
    val tokens = remember(variables) { variables.map { it.label to it.token } }
    SettingsTokenPicker(tokens, fieldKey = if (multipleFields) title else null) {
        update(field.insertSettingsToken(it))
    }
}
