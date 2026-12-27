package com.binext.weavex.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
private fun centeredIndex(state: LazyListState): Int {
    val selection by remember(state) {
        derivedStateOf {
            val layout = state.layoutInfo
            val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index
                ?: state.firstVisibleItemIndex
        }
    }
    return selection
}

@Composable
private fun TimeWheel(state: LazyListState, count: Int, modifier: Modifier) {
    val selected = centeredIndex(state)
    val scope = rememberCoroutineScope()
    Box(modifier.height(120.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(40.dp)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = .12f), RoundedCornerShape(10.dp)))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(vertical = 40.dp),
            flingBehavior = rememberSnapFlingBehavior(lazyListState = state),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count) { index ->
                Box(Modifier.fillMaxWidth().height(40.dp).clickable { scope.launch { state.animateScrollToItem(index) } },
                    contentAlignment = Alignment.Center) {
                    Text(index.toString().padStart(2, '0'), fontSize = if (index == selected) 24.sp else 18.sp,
                        fontWeight = if (index == selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (index == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun CompactTimePickerDialog(initialHour: Int, initialMinute: Int, onDismiss: () -> Unit, title: String = "发送时间", onConfirm: (Int, Int) -> Unit) {
    var keyboard by remember { mutableStateOf(false) }
    var hourText by remember { mutableStateOf(initialHour.toString().padStart(2, '0')) }
    var minuteText by remember { mutableStateOf(initialMinute.toString().padStart(2, '0')) }
    val hours = rememberLazyListState(initialHour)
    val minutes = rememberLazyListState(initialMinute)
    val h = centeredIndex(hours)
    val m = centeredIndex(minutes)
    val scope = rememberCoroutineScope()
    val valid = (hourText.toIntOrNull() ?: -1) in 0..23 && (minuteText.toIntOrNull() ?: -1) in 0..59
    val settled = !hours.isScrollInProgress && !minutes.isScrollInProgress
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AlertDialogContent(
            modifier = Modifier.widthIn(max = 300.dp).padding(horizontal = 8.dp),
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (keyboard) {
                            OutlinedTextField(hourText, { hourText = it.filter(Char::isDigit).take(2) },
                                Modifier.weight(1f), singleLine = true, label = { Text("时") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            Text(":", fontSize = 22.sp)
                            OutlinedTextField(minuteText, { minuteText = it.filter(Char::isDigit).take(2) },
                                Modifier.weight(1f), singleLine = true, label = { Text("分") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        } else {
                            TimeWheel(hours, 24, Modifier.weight(1f))
                            Text(":", fontSize = 22.sp)
                            TimeWheel(minutes, 60, Modifier.weight(1f))
                        }
                    }
                    if (!keyboard) Row(Modifier.fillMaxWidth()) {
                        Text("时", Modifier.weight(1f), textAlign = TextAlign.Center)
                        Spacer(Modifier.width(20.dp))
                        Text("分", Modifier.weight(1f), textAlign = TextAlign.Center)
                    }
                    TextButton(onClick = {
                        if (keyboard) {
                            if (valid) {
                                val hh = hourText.toInt()
                                val mm = minuteText.toInt()
                                scope.launch { hours.scrollToItem(hh); minutes.scrollToItem(mm) }
                            }
                        } else {
                            hourText = h.toString().padStart(2, '0')
                            minuteText = m.toString().padStart(2, '0')
                        }
                        keyboard = !keyboard
                    }, enabled = if (keyboard) valid else settled, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(if (keyboard) "滚轮选择" else "键盘输入")
                    }
                }
            },
            dismissButton = { TextButton(onDismiss) { Text("取消") } },
            confirmButton = {
                Button(onClick = {
                    if (keyboard) onConfirm(hourText.toInt(), minuteText.toInt()) else onConfirm(h, m)
                }, enabled = if (keyboard) valid else settled) { Text("确定") }
            },
        )
    }
}
