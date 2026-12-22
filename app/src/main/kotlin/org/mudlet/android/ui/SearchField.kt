package org.mudlet.android.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.mudlet.android.R

/** The field, over a list, that searches it for [query]; [placeholder] says what in, and [modifier] is given inside its margins, as the width of the list's items. */
@Composable
internal fun SearchField(query: String, placeholder: String, modifier: Modifier, onQuery: (String) -> Unit) {
    val tv = keyboardOnCentre()
    OutlinedTextField(
        query,
        onQuery,
        // Over the list: Compose gives a row the list's top cuts a touch area 24 dp above the cut, and takes it out of
        // whatever is drawn before the list, which left accessibility a field 40 dp high
        Modifier.zIndex(1f).padding(horizontal = 16.dp).then(modifier).padding(vertical = 8.dp).then(tv.modifier),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                HoverTip(stringResource(R.string.settings_search_clear)) { IconButton({ onQuery("") }) { Icon(painterResource(R.drawable.ic_close), it) } }
            }
        },
        singleLine = true,
        shape = CircleShape,
        readOnly = tv.readOnly,
    )
}
