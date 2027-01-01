package androidx.activity.compose

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.khronos.webgl.get

@JsFun("""(done) => { const i = document.createElement('input'); i.type = 'file'; i.style.display = 'none'; document.body.append(i); i.onchange = () => { const f = i.files[0]; i.remove(); if (f) f.arrayBuffer().then(b => done(f.name, b)); }; i.oncancel = () => i.remove(); i.click(); }""") private external fun ask(done: (String, ArrayBuffer) -> Unit)

class Launcher<T>(private val go: (T) -> Unit) { fun launch(v: T) = go(v) }

/** Opening a file asks the browser for one. There is no real G-code here to save, so that only says so. */
@Composable
fun rememberLauncherForActivityResult(@Suppress("UNUSED_PARAMETER") c: ActivityResultContracts.OpenDocument, heard: (Uri?) -> Unit): Launcher<Array<String>> { val now by rememberUpdatedState(heard); return remember { Launcher { ask { name, b -> val a = Int8Array(b); now(Uri(name, ByteArray(a.length) { a[it] })) } } } }
@Composable
fun rememberLauncherForActivityResult(@Suppress("UNUSED_PARAMETER") c: ActivityResultContracts.CreateDocument, heard: (Uri?) -> Unit): Launcher<String> { val now by rememberUpdatedState(heard); return remember { Launcher { now(Uri(it, ByteArray(0))) } } }
