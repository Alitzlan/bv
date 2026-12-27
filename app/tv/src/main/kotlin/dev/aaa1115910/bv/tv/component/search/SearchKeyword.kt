package dev.aaa1115910.bv.tv.component.search

import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DenseListItem
import androidx.tv.material3.Text
import coil.compose.AsyncImage

@Composable
fun SearchKeyword(
    modifier: Modifier = Modifier,
    keyword: String,
    leadingIcon: String,
    trailingIcon: @Composable() (() -> Unit)? = null,
    onClick: () -> Unit
) {
    DenseListItem(
        modifier = modifier,
        selected = false,
        onClick = onClick,
        headlineContent = {
            Text(text = keyword, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = if (leadingIcon.isBlank()) null else {
            {
                AsyncImage(
                    modifier = Modifier.height(16.dp),
                    model = leadingIcon,
                    contentDescription = null,
                    contentScale = ContentScale.FillHeight
                )
            }
        },
        trailingContent = trailingIcon
    )
}
