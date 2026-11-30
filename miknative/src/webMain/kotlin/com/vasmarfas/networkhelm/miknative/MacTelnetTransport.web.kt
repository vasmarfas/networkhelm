package com.vasmarfas.networkhelm.miknative

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory

internal actual fun macTelnetTransport(): MacTelnetTransport = throw DeviceException(ErrorCategory.Unsupported, "a browser sends no UDP")
