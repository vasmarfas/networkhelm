package com.vasmarfas.networkhelm.app

// what the command line of the desktop app asks to open: an address, or a saved router by its name or address, with a user.
// alone: a copy of the app of its own, which neither hands the router to a copy that runs nor takes the starts of later ones
data class Launch(val address: String? = null, val saved: String? = null, val user: String? = null, val alone: Boolean = false) {
    val opens: Boolean get() = address != null || saved != null
}

// NetworkHelm 192.0.2.1 --user admin, NetworkHelm --saved=Office, --new for a copy of its own. An option the app does not know is
// passed over: the launcher of macOS adds one of its own
fun parseLaunch(args: List<String>): Launch {
    var launch = Launch()
    val words = args.iterator()
    while (words.hasNext()) {
        val word = words.next()
        fun value() = (if ('=' in word) word.substringAfter('=') else if (words.hasNext()) words.next() else null)?.takeIf { it.isNotBlank() }
        launch = when {
            word.substringBefore('=') == "--saved" -> launch.copy(saved = value())
            word.substringBefore('=') == "--user" -> launch.copy(user = value())
            word == "--new" -> launch.copy(alone = true)
            word.startsWith("-") || launch.address != null -> launch
            else -> launch.copy(address = word)
        }
    }
    return launch
}
