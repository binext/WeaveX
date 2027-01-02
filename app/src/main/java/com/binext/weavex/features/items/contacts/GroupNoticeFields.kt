package com.binext.weavex.features.items.contacts

import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.binext.weavex.ui.content.*
import h.Hchat.ui.miuix.PopupChoice
import h.Hchat.ui.miuix.TemplateVariable

@Composable
internal fun NoticeTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.primary,
        fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun NoticeHint(text: String) {
    Text(text, color = SettingsSurfaces.secondary(), fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
internal fun NoticeDivider() = HorizontalDivider(color = SettingsSurfaces.divider())

@Composable
internal fun NoticeSwitch(
    checked: Boolean, title: String, summary: String, onCheckedChange: (Boolean) -> Unit,
) = AppearanceSettingsSwitch(title, checked, summary, onCheckedChange = onCheckedChange)

@Composable
internal fun NoticeEntry(title: String, summary: String, onClick: () -> Unit) =
    SettingsValueEntry(title, null, summary, onClick)

@Composable
internal fun NoticeInput(title: String, summary: String, value: String, onValueChange: (String) -> Unit) {
    TextField(value, onValueChange, Modifier.fillMaxWidth(), label = { Text(title) },
        placeholder = { Text(summary) }, singleLine = true)
}

@Composable
internal fun NoticeNumber(title: String, summary: String, value: String, onValueChange: (String) -> Unit) {
    SettingsNumberField("$title（$summary）", value, onValueChange,
        if (value.toIntOrNull()?.let { it >= 0 } == true) null else "请填写非负整数")
}

@Composable
internal fun NoticeChoice(
    title: String, summary: String, options: List<PopupChoice<String>>,
    currentValue: String, onValueChanged: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        NoticeEntry(title, summary) { expanded = true }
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
internal fun NoticeVariableField(
    title: String, summary: String, value: String, variables: List<TemplateVariable>,
    minLines: Int = 1, onValueChange: (String) -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    }
    fun update(next: TextFieldValue) {
        field = next
        onValueChange(next.text)
    }
    TextField(field, ::update, Modifier.fillMaxWidth(), label = { Text(title) },
        minLines = minLines.coerceAtMost(3), maxLines = 6)
    if (summary.isNotBlank()) NoticeHint(summary)
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) { Text("插入占位符") }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            variables.forEach { variable ->
                DropdownMenuItem(text = { Text(variable.label) }, onClick = {
                    expanded = false
                    val range = field.selection
                    update(TextFieldValue(
                        field.text.replaceRange(range.min, range.max, variable.token),
                        TextRange(range.min + variable.token.length),
                    ))
                })
            }
        }
    }
}
