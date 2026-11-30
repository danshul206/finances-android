@file:OptIn(ExperimentalMaterial3Api::class)

package `in`.anshul.finances.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.core.Dates
import `in`.anshul.finances.core.Money
import `in`.anshul.finances.data.Account
import `in`.anshul.finances.data.Tx
import `in`.anshul.finances.ui.icons.AppIcons
import `in`.anshul.finances.ui.theme.LocalMoneyColors

/** Round tinted badge holding one of the app icons. */
@Composable
fun IconBadge(icon: ImageVector, container: Color, content: Color, size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(size * 0.55f)) }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun kindColors(tx: Tx): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme
    val money = LocalMoneyColors.current
    return when (tx.kind) {
        "income", "refund", "cashback" -> money.positiveContainer to money.positive
        "transfer", "card_payment" -> cs.secondaryContainer to cs.onSecondaryContainer
        "borrow", "emi" -> money.warningContainer to money.warning
        "adjustment" -> cs.tertiaryContainer to cs.onTertiaryContainer
        else -> cs.surfaceContainerHighest to cs.onSurfaceVariant
    }
}

fun txIcon(tx: Tx): ImageVector = when (tx.kind) {
    "expense", "fee", "income" -> AppIcons.category(tx.category)
    "adjustment" -> AppIcons.Sync
    else -> AppIcons.kind(tx.kind)
}

private fun nameOf(id: String, accounts: List<Account>) = accounts.firstOrNull { it.id == id }?.name ?: ""

fun txTitle(tx: Tx, accounts: List<Account>): String = when {
    tx.kind == "transfer" && tx.fromAccount.isNotEmpty() && tx.toAccount.isNotEmpty() ->
        "${nameOf(tx.fromAccount, accounts)} to ${nameOf(tx.toAccount, accounts)}"
    tx.merchant.isNotBlank() -> tx.merchant
    else -> `in`.anshul.finances.engine.Ingest.kindLabel(tx.kind)
}

/** One short line under the title: the category for spending, otherwise what kind of movement it was. */
fun txSubtitle(tx: Tx, accounts: List<Account>): String = when (tx.kind) {
    "expense", "fee" -> tx.category.ifBlank { "Other" }
    "income" -> tx.category.ifBlank { "Received" }
    "transfer" -> "Between your accounts"
    "card_payment" -> nameOf(tx.toAccount, accounts).ifBlank { "Card or loan" } + " payment"
    "emi" -> "EMI" + nameOf(tx.toAccount, accounts).let { if (it.isBlank()) "" else " · $it" }
    "borrow" -> "Borrowed"
    "adjustment" -> "Correction"
    else -> `in`.anshul.finances.engine.Ingest.kindLabel(tx.kind)
}

/** +1 money in from outside, -1 money spent, 0 moved between your own accounts. */
fun txSign(tx: Tx): Int = when (tx.kind) {
    "income", "refund", "cashback", "borrow" -> 1
    "expense", "fee" -> -1
    "adjustment" -> if (tx.toAccount.isNotEmpty()) 1 else -1
    else -> 0
}

/**
 * A transaction row. [accountId] shows the amount from that account's point of view and,
 * with [balanceAfter], the running balance like a passbook.
 */
@Composable
fun TxRow(tx: Tx, accounts: List<Account>, modifier: Modifier = Modifier, accountId: String? = null, balanceAfter: Double? = null, onClick: () -> Unit) {
    val (bg, fg) = kindColors(tx)
    val money = LocalMoneyColors.current
    val sign = if (accountId != null) (if (tx.toAccount == accountId) 1 else -1) else txSign(tx)
    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { IconBadge(txIcon(tx), bg, fg) },
        headlineContent = { Text(txTitle(tx, accounts), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tx.needsReview) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
                    Spacer(Modifier.width(6.dp))
                }
                Text(txSubtitle(tx, accounts), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    when (sign) {
                        1 -> "+" + Money.format(tx.amount)
                        -1 -> "−" + Money.format(tx.amount)
                        else -> Money.format(tx.amount)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (sign == 1) money.positive else MaterialTheme.colorScheme.onSurface,
                )
                if (balanceAfter != null) {
                    Text(
                        Money.format(balanceAfter), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

/** A field that opens a bottom sheet of choices. Used for accounts and categories. */
@Composable
fun <T> PickerField(
    label: String,
    value: String,
    options: List<T>,
    optionLabel: (T) -> String,
    optionIcon: ((T) -> ImageVector)? = null,
    onPick: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    var open by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { open = true }, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value.ifBlank { "Choose" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(AppIcons.ChevronDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
    if (open) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = state) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 24.dp, bottom = 8.dp))
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.navigationBarsPadding()) {
                items(options) { o ->
                    ListItem(
                        modifier = Modifier.clickable { onPick(o); open = false },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = if (optionIcon != null) {
                            { IconBadge(optionIcon(o), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, 36.dp) }
                        } else null,
                        headlineContent = {
                            Text(
                                optionLabel(o),
                                fontWeight = if (optionLabel(o) == value) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        trailingContent = if (optionLabel(o) == value) {
                            { Icon(AppIcons.Check, null, tint = MaterialTheme.colorScheme.primary) }
                        } else null,
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBadge(icon, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant, 64.dp)
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun InfoCard(icon: ImageVector, title: String, body: String, container: Color, content: Color, onClick: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    Surface(
        color = container, contentColor = content, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .then(if (onClick != null) Modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onClick) else Modifier),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                action?.invoke()
            }
        }
    }
}

fun accountLabel(a: Account): String = if (a.last4.isNotBlank()) "${a.name} ·· ${a.last4}" else a.name
