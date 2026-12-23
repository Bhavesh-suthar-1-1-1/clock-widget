package com.app.dialclock

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext

/**
 * v3.18 — smoothness: a dial preview bitmap renders off the UI thread
 * (Atmo's render-then-post shape: the heavy work never runs where input
 * is handled) and is posted to a state only this Image reads.
 *
 * How it works: every recomposition with changed [keys] publishes the
 * latest render lambda into a StateFlow. One worker loop renders them
 * one at a time on Dispatchers.Default — a new request that arrives
 * while a render is running replaces the pending one (StateFlow keeps
 * only the latest), so renders never pile up, never starve, and the
 * newest inputs are never stale. The UI thread only ever swaps the
 * finished bitmap in.
 *
 * Compose and Android may still reference a previously displayed bitmap
 * while drawing. Release old references instead of manually recycling them.
 */
@Composable
fun AsyncBitmapImage(
    render: () -> Bitmap,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    keys: List<Any?>
) {
    var bmp by remember(contentDescription) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(contentDescription) { mutableStateOf(false) }
    val renderFlow = remember(contentDescription) { MutableStateFlow<(() -> Bitmap)?>(null) }
    LaunchedEffect(renderFlow, keys) { renderFlow.value = render }
    LaunchedEffect(renderFlow) {
        renderFlow.filterNotNull().collect { fn ->
            val b = try {
                withContext(Dispatchers.Default) { fn() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AsyncBitmap", "Preview render failed", e)
                null
            }
            failed = b == null
            if (b != null) bmp = b
        }
    }
    val shown = bmp
    if (shown != null) {
        Image(
            bitmap = shown.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.High,
            modifier = modifier
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (failed) Text("Preview unavailable", color = Ui.TextMid, fontSize = 12.sp)
            else CircularProgressIndicator(Modifier.size(22.dp), color = Ui.Gold, strokeWidth = 2.dp)
        }
    }
}
