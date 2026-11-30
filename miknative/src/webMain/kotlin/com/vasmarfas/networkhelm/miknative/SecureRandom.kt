@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vasmarfas.networkhelm.miknative

import kotlin.io.encoding.Base64

internal actual fun secureRandomBytes(size: Int): ByteArray = Base64.decode(random(size))

private fun random(size: Int): String = js(
    """(() => {
        const bytes = crypto.getRandomValues(new Uint8Array(size));
        let text = '';
        for (let i = 0; i < bytes.length; i++) text += String.fromCharCode(bytes[i]);
        return btoa(text);
    })()""",
)
