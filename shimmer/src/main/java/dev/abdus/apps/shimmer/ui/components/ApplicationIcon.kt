package dev.abdus.apps.shimmer.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

/** Draw the real adaptive launcher icon, including its background and original colors. */
@Composable
fun ApplicationIcon(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap = remember(context) {
        context.packageManager.getApplicationIcon(context.applicationInfo).toBitmap(144, 144).asImageBitmap()
    }
    Image(bitmap, contentDescription = "应用图标", modifier = modifier.size(48.dp))
}
