package com.vasmarfas.networkhelm.app

import com.vasmarfas.networkhelm.ui.files.LocalFile

// ~/.ssh of this computer: the files of a path or a mask of ssh_config, with ~ and a path under ~/.ssh as OpenSSH takes them, and
// the account OpenSSH logs in with where a host names none
class SshHome(val user: String, val files: suspend (String) -> List<LocalFile>)

class SshHost(val name: String, val hostName: String, val port: Int?, val user: String, val identity: String?, val jump: List<String>)

// what ssh_config gives a name: the options of every Host block that matches it, the first value of an option winning
class SshConfig private constructor(private val blocks: List<Block>) {
    // a block of Match has no conditions, the import leaves it out
    private class Block(val conditions: List<List<String>>?) {
        val options = LinkedHashMap<String, List<String>>()
    }

    // the names of the Host lines without a mask, each once
    val aliases: List<String> = blocks.flatMap { block ->
        val conditions = block.conditions ?: return@flatMap emptyList()
        conditions.lastOrNull().orEmpty().filter { name -> name.none { it in "*?!" } && conditions.all { matches(name, it) } }
    }.distinct()

    fun host(name: String): SshHost {
        val values = HashMap<String, List<String>>()
        for (block in blocks) {
            val conditions = block.conditions ?: continue
            if (conditions.all { matches(name, it) }) for ((key, args) in block.options) if (key !in values) values[key] = args
        }
        fun value(key: String) = values[key]?.firstOrNull()
        val jump = value("proxyjump")?.takeIf { it != "none" }?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        return SshHost(name, value("hostname")?.replace("%h", name) ?: name, value("port")?.toIntOrNull(), value("user").orEmpty(), value("identityfile"), jump)
    }

    // a hop of ProxyJump, [user@]host[:port] or ssh://, takes the options of its host as ssh -J does, its own user and port first
    fun hop(spec: String): SshHost? {
        val plain = spec.removePrefix("ssh://")
        val target = parseAddress(plain.substringAfterLast('@')) ?: return null
        val host = host(target.host)
        return SshHost(host.name, host.hostName, target.port ?: host.port, plain.substringBeforeLast('@', "").ifEmpty { host.user }, host.identity, host.jump)
    }

    companion object {
        // OpenSSH reads Include 16 files deep
        private const val DEPTH = 16

        suspend fun read(text: String, include: suspend (String) -> List<String>): SshConfig {
            val blocks = mutableListOf<Block>()
            read(text, emptyList(), blocks, include, 0)
            return SshConfig(blocks)
        }

        // an Include inside a Host block applies only where that block does, and the lines after it stay in the block
        private suspend fun read(text: String, outer: List<List<String>>?, blocks: MutableList<Block>, include: suspend (String) -> List<String>, depth: Int) {
            var block = Block(outer).also { blocks += it }
            for (line in text.removePrefix("\uFEFF").lines()) {
                val trimmed = line.trim()
                val keyword = trimmed.takeWhile { it != ' ' && it != '\t' && it != '=' }
                if (keyword.isEmpty() || keyword.startsWith("#")) continue
                val args = words(trimmed.drop(keyword.length).trimStart().removePrefix("=").trimStart())
                when (keyword.lowercase()) {
                    "host" -> block = Block(outer?.let { it + listOf(args) }).also { blocks += it }
                    "match" -> block = Block(null).also { blocks += it }
                    "include" -> if (depth < DEPTH) {
                        for (path in args) for (included in include(path)) read(included, block.conditions, blocks, include, depth + 1)
                        block = Block(block.conditions).also { blocks += it }
                    }
                    else -> { val _ = block.options.getOrPut(keyword.lowercase()) { args } }
                }
            }
        }

        // the words of a line, a quoted one with its spaces. A word that starts with # ends the line
        private fun words(text: String): List<String> {
            val words = mutableListOf<String>()
            val word = StringBuilder()
            var quoted = false
            var started = false
            for (char in text) {
                when {
                    char == '"' -> {
                        quoted = !quoted
                        started = true
                    }
                    !quoted && (char == ' ' || char == '\t') -> if (started) {
                        words += word.toString()
                        word.clear()
                        started = false
                    }
                    !quoted && !started && char == '#' -> break
                    else -> {
                        word.append(char)
                        started = true
                    }
                }
            }
            if (started) words += word.toString()
            return words
        }

        // a Host line matches a name that one of its patterns matches and none of its negated ones, as OpenSSH does
        private fun matches(name: String, patterns: List<String>) =
            patterns.none { it.startsWith("!") && glob(name, it.drop(1)) } && patterns.any { !it.startsWith("!") && glob(name, it) }

        private fun glob(name: String, pattern: String): Boolean {
            var at = 0
            var from = 0
            var star = -1
            var mark = 0
            while (at < name.length) {
                when {
                    from < pattern.length && (pattern[from] == '?' || pattern[from].equals(name[at], ignoreCase = true)) -> {
                        at++
                        from++
                    }
                    from < pattern.length && pattern[from] == '*' -> {
                        star = from++
                        mark = at
                    }
                    star >= 0 -> {
                        from = star + 1
                        at = ++mark
                    }
                    else -> return false
                }
            }
            while (from < pattern.length && pattern[from] == '*') from++
            return from == pattern.length
        }
    }
}

// the saved routers of SSH the hosts of ssh_config make: a hop of ProxyJump comes in as a router of its own and is the via of the
// router behind it. identities are the IdentityFile of the routers by their address and user
class SshImport(val routers: List<SavedRouter>, val identities: Map<Pair<String, String>, String>, val skipped: Int)

fun sshImport(config: SshConfig, localUser: String): SshImport {
    val routers = LinkedHashMap<Pair<String, String>, SavedRouter>()
    val identities = HashMap<Pair<String, String>, String>()
    // the address of a router once the hops before it are in, null for a loop of ProxyJump or no address. The ProxyJump of a host
    // goes first, and a hop of a chain without one goes through the hop before it, as ssh -J a,b reaches b through a
    fun add(host: SshHost, before: String, comment: String, visiting: Set<String>): String? {
        if (host.name in visiting) return null
        var via = before
        if (host.jump.isNotEmpty()) {
            via = ""
            for (spec in host.jump) via = add(config.hop(spec) ?: return null, via, "", visiting + host.name) ?: return null
        }
        val address = formatAddress(host.hostName, host.port?.takeIf { it != 22 })
        if (parseAddress(address) == null) return null
        val key = address to host.user.ifEmpty { localUser }
        val known = routers[key]
        routers[key] = known?.copy(via = known.via.ifEmpty { via }, comment = known.comment.ifEmpty { comment })
            ?: SavedRouter(address, key.second, Access.Ssh, comment = comment, via = via)
        host.identity?.let { val _ = identities.getOrPut(key) { it } }
        return address
    }
    var skipped = 0
    for (alias in config.aliases) if (add(config.host(alias), "", alias, emptySet()) == null) skipped++
    return SshImport(routers.values.toList(), identities, skipped)
}
