package com.bookkeeping.app.ui.screen.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bookkeeping.app.notification.PurchaseNote
import com.bookkeeping.app.notification.ReceiptChange
import com.bookkeeping.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun StatementReviewSheet(changes: List<ReceiptChange>, finish: (Set<Long>) -> Unit) {
    val date = remember { SimpleDateFormat("MM月dd日 HH:mm", Locale.CHINA) }
    var selected by remember(changes) { mutableStateOf(changes.map { it.before.id }.toSet()) }
    IosSheet(
        title = "补全 " + selected.size + " 笔备注",
        onDismiss = { finish(emptySet()) },
        saveEnabled = selected.isNotEmpty(),
        onSave = { close -> close { finish(selected) } },
    ) { _ ->
        Text("仅更新匹配到的商家、商品及缺失的分类。不会新增账单或改动金额。", style = IosText.footnote,
            color = IosColor.secondaryLabel, modifier = Modifier.padding(vertical = 10.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 390.dp)) {
            items(changes, key = { it.before.id }) { change ->
                val tx = change.after
                val checked = tx.id in selected
                fun toggle() { selected = if (checked) selected - tx.id else selected + tx.id }
                val title = PurchaseNote.visible(tx)
                val subtitle = listOf(date.format(Date(tx.timestamp)), tx.merchant.takeUnless { it == title }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" · ")
                Row(Modifier.fillMaxWidth().iosClickable { toggle() }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IosCheck(checked) { toggle() }
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(title, style = IosText.subhead, color = IosColor.label, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = IosText.caption, color = IosColor.secondaryLabel)
                    }
                    Text(yuan(tx.amountCents), style = IosText.subhead, color = IosColor.label)
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(IosColor.separator))
            }
        }
    }
}
