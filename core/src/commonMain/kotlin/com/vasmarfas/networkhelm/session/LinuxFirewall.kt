package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.journal.EditKind
import com.vasmarfas.networkhelm.model.Argument
import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.Item
import com.vasmarfas.networkhelm.model.ValueType
import com.vasmarfas.networkhelm.openwrt.present
import com.vasmarfas.networkhelm.openwrt.quote
import com.vasmarfas.networkhelm.ssh.SshSession

// the firewalls of a Linux host, each where its tool is: ufw and firewalld through their own commands, nftables and
// iptables rule by rule, the sets of nftables and ipset element by element. Before a change the host keeps the rules it had and puts them
// back by itself a minute later unless the session still answers after the change, and at once when a new login no longer gets in
internal class LinuxFirewall(
    private val ssh: SshSession,
    private val root: Root,
    private val tools: suspend () -> Set<String>,
    private val guard: LinuxGuard,
) {
    val tables: Map<String, HostTable> = mapOf(
        "firewall" to HostTable(OVERVIEW, { listOf(Item("", overview())) }, settings = true, slow = true, present = { tools().any { it in FIREWALL_TOOLS } }),
        "firewall/ufw" to HostTable(
            UFW, ::ufwRules, slow = true, arguments = { UFW_ARGUMENTS }, add = ::addUfw, set = ::changeUfwRule, remove = ::removeUfw, move = ::moveUfw,
            present = { "ufw" in tools() }, shown = { kind, _, values, _ -> values.present().takeIf { kind == EditKind.Add }?.let { ufwRule(it, it["position"].orEmpty()) } },
        ),
        "firewall/ufw/settings" to HostTable(
            UFW_SETTINGS, { listOf(Item("", ufwSettings())) }, settings = true, slow = true, arguments = { UFW_SETTINGS_ARGUMENTS },
            set = { _, changes -> setUfw(changes) }, present = { "ufw" in tools() },
            shown = { kind, _, changes, _ -> if (kind == EditKind.Set) ufwSteps(changes).joinToString(" && ") else null },
        ),
        "firewall/firewalld" to HostTable(
            FIREWALLD, ::firewalldRules, slow = true, arguments = ::firewalldArguments, add = ::addFirewalld, set = ::changeFirewalld, remove = ::removeFirewalld,
            commands = listOf("reload", "runtime-to-permanent"), run = ::firewalldCommand, present = { "firewall-cmd" in tools() },
            shown = { kind, ids, values, _ -> firewalldShown(kind, ids, values) },
        ),
        "firewall/firewalld/zone" to HostTable(
            ZONE, ::zoneRows, slow = true, arguments = { ZONE_ARGUMENTS }, set = ::setZone, commands = listOf("set-default"), run = ::setDefaultZone,
            present = { "firewall-cmd" in tools() }, shown = { kind, ids, changes, _ -> ids.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { zoneSteps(it, changes).joinToString(" && ") } },
        ),
        "firewall/nftables" to HostTable(
            NFT_RULE, { nft().second }, slow = true, arguments = { NFT_ARGUMENTS }, add = ::addNft, set = ::changeNft, remove = ::removeNft, move = ::moveNft,
            commands = listOf("save"), run = { _, _ -> saveNft() }, present = { "nft" in tools() },
            shown = { kind, _, values, rows -> if (kind == EditKind.Add) nftAdding(values.present()) else rows.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { nftChange(it, values) } },
        ),
        "firewall/nftables/chain" to HostTable(NFT_CHAIN, { nft().first }, slow = true, present = { "nft" in tools() }),
        "firewall/nftables/set" to HostTable(
            NFT_SET, ::nftSets, slow = true, arguments = { NFT_SET_ARGUMENTS }, add = ::addNftSet, set = ::changeNftSet, remove = ::removeNftSets,
            commands = listOf("save"), run = { _, _ -> saveNft() }, present = { "nft" in tools() },
            shown = { kind, _, values, rows -> if (kind == EditKind.Add) nftSetAdding(values.present()) else rows.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { nftSetChange(it, values) } },
        ),
        "firewall/iptables" to rules(Family.Four),
        "firewall/iptables/chain" to chains(Family.Four),
        "firewall/ip6tables" to rules(Family.Six),
        "firewall/ip6tables/chain" to chains(Family.Six),
        "firewall/ipset" to HostTable(
            IPSET, ::ipsets, slow = true, arguments = { IPSET_ARGUMENTS }, add = ::addIpset, set = ::changeIpset, remove = ::removeIpsets,
            commands = listOf("save"), run = { _, _ -> saveIpsets() }, present = { "ipset" in tools() },
            shown = { kind, _, values, rows -> if (kind == EditKind.Add) ipsetAdding(values.present()) else rows.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { ipsetChange(it, values) } },
        ),
    )

    private enum class Family(val tool: String, val v4: Boolean) { Four("iptables", true), Six("ip6tables", false) }

    private suspend fun overview(): Map<String, String> {
        val present = tools()
        val ufw = if ("ufw" in present) ufwStatus() else ""
        val firewalld = if ("firewall-cmd" in present) root.exec("firewall-cmd --state").output.trim() else ""
        val nft = if ("nft" in present) "${nft().second.size}" else ""
        val four = if ("iptables-save" in present) "${iptables(Family.Four).second.size}" else ""
        val six = if ("ip6tables-save" in present) "${iptables(Family.Six).second.size}" else ""
        val backend = if ("iptables-save" in present) root.exec("iptables -V").output.substringAfter('(', "").substringBefore(')') else ""
        val manager = when {
            ufw == "active" -> "ufw"
            firewalld == "running" -> "firewalld"
            (four.toIntOrNull() ?: 0) + (six.toIntOrNull() ?: 0) > 0 -> "iptables"
            (nft.toIntOrNull() ?: 0) > 0 -> "nftables"
            else -> "none"
        }
        return linkedMapOf("manager" to manager, "ufw" to ufw, "firewalld" to firewalld, "nftables-rules" to nft, "iptables-rules" to four, "ip6tables-rules" to six, "iptables-backend" to backend)
    }

    // ufw speaks the language of the host
    private suspend fun ufwStatus() = root.output("LC_ALL=C ufw status").lineSequence().first().substringAfter("Status:").trim()

    // the rule files number the rules as ufw delete does, the IPv4 ones first, whether ufw is on or off
    private suspend fun ufwRules(): List<Item> = root.output("cat /etc/ufw/user.rules; echo $SECTION; cat /etc/ufw/user6.rules").split("$SECTION\n").let { parseUfwTuples(it[0], it.getOrElse(1) { "" }) }

    private suspend fun ufwSettings(): Map<String, String> {
        val (status, defaults, conf) = root.output("LC_ALL=C ufw status; echo $SECTION; cat /etc/default/ufw; echo $SECTION; cat /etc/ufw/ufw.conf").split("$SECTION\n") + List(3) { "" }
        fun value(text: String, key: String) = text.lines().firstOrNull { it.startsWith("$key=") }?.substringAfter('=')?.trim('"', ' ').orEmpty()
        fun policy(key: String) = POLICIES[value(defaults, key)].orEmpty()
        return linkedMapOf(
            "enabled" to "${status.lineSequence().first().substringAfter("Status:").trim() == "active"}",
            "logging" to value(conf, "LOGLEVEL").ifEmpty { if (value(conf, "LOGLEVEL").isEmpty() && value(conf, "ENABLED").isNotEmpty()) "low" else "" },
            "default-incoming" to policy("DEFAULT_INPUT_POLICY"),
            "default-outgoing" to policy("DEFAULT_OUTPUT_POLICY"),
            "default-routed" to policy("DEFAULT_FORWARD_POLICY"),
        )
    }

    private suspend fun addUfw(values: Map<String, String>): String {
        guard.guarded(UFW_BACKUP) { root.output(ufwRule(values, values["position"].orEmpty())) }
        return ""
    }

    // ufw makes a rule without addresses for both families, and one from the whole of a family for that family alone
    private fun ufwRule(values: Map<String, String>, position: String, six: Boolean? = null): String {
        val action = values["action"].orEmpty().ifEmpty { "allow" }.also { require(it in listOf("allow", "deny", "reject", "limit"), "action", it) }
        val direction = values["direction"].orEmpty().ifEmpty { "in" }.also { require(it in listOf("in", "out"), "direction", it) }
        val protocol = values["protocol"].orEmpty().ifEmpty { "any" }.also { require(it in listOf("any", "tcp", "udp"), "protocol", it) }
        val from = values["from"].orEmpty().ifEmpty { "any" }.also { require(it == "any" || ADDRESS.matches(it), "from", it) }
        val to = values["to"].orEmpty().ifEmpty { "any" }.also { require(it == "any" || ADDRESS.matches(it), "to", it) }
        val port = values["to-port"].orEmpty().also { require(it.isEmpty() || PORTS.matches(it), "to-port", it) }
        val source = values["from-port"].orEmpty().also { require(it.isEmpty() || PORTS.matches(it), "from-port", it) }
        val face = values["interface"].orEmpty().also { require(it.isEmpty() || NAME.matches(it), "interface", it) }
        val network = if (six == null || from != "any" || to != "any") from else if (six) "::/0" else "0.0.0.0/0"
        require(position.isEmpty() || position.toIntOrNull() != null, "position", position)
        return buildList {
            add("ufw")
            if (position.isNotEmpty()) add("insert $position")
            add(action)
            add(direction)
            if (face.isNotEmpty()) add("on $face")
            if (protocol != "any") add("proto $protocol")
            add("from $network")
            if (source.isNotEmpty()) add("port $source")
            add("to $to")
            if (port.isNotEmpty()) add("port $port")
            values["comment"]?.ifEmpty { null }?.let { add("comment ${quote(it)}") }
        }.joinToString(" ")
    }

    private suspend fun removeUfw(ids: List<String>) {
        val rules = ufwRules()
        guardedSteps(UFW_BACKUP, ufwRemoval(rules, ids.map { rules.found("ufw", it) }))
    }

    // the numbers go down from the last, so each still points at its rule
    private fun ufwRemoval(rules: List<Item>, gone: List<Item>) = rules.filter { it in gone }.reversed().map { "ufw --force delete ${it["number"]}" }

    // each command of ufw and firewalld takes up to a second or two, so a change of many rules has more time than a minute
    private suspend fun guardedSteps(backup: LinuxGuard.Backup, steps: List<String>) =
        guard.guarded(backup, maxOf(60, 30 + 2 * steps.size)) { root.output(steps.joinToString(" && ")) }

    private suspend fun changeUfwRule(id: String?, changes: Map<String, String?>) {
        val rules = ufwRules()
        val old = rules.found("ufw", id)
        val was = ufwValues(old)
        val values = was + changes.filterKeys { it in was }.mapValues { it.value.orEmpty() }
        if (values == was) return
        val gone = listOfNotNull(old, twin(old, rules))
        // an address is of one family: the rule of the other goes, and a rule new to a family comes last in it
        val six = listOf("from", "to").map { values[it].orEmpty() }.firstOrNull { it.isNotEmpty() && it != "any" }?.let { ':' in it }
        val placed = gone.filter { six == null || it.six == six }.map { rule -> UfwPlaced(values, rule.six, rules.dropWhile { it != rule }.firstOrNull { it.six == rule.six && it !in gone }) }
        placeUfw(rules, gone, placed.ifEmpty { listOf(UfwPlaced(values, six == true, null)) })
    }

    // a rule stays among those of its family: it goes before the first of them from the place on, its IPv6 twin before the twin of that,
    // or to the end
    private suspend fun moveUfw(ids: List<String>, before: String?) {
        val rules = ufwRules()
        val moved = ids.map { rules.found("ufw", it) }
        val place = before?.let { rules.found("ufw", it) }
        val twins = moved.mapNotNull { twin(it, rules) }.filter { it !in moved }
        val gone = moved + twins
        val after = if (place == null) emptyList() else rules.dropWhile { it != place }.filter { it !in gone }
        placeUfw(
            rules, gone,
            moved.map { rule -> UfwPlaced(ufwValues(rule), rule.six, after.firstOrNull { it.six == rule.six }) } +
                twins.map { rule -> UfwPlaced(ufwValues(rule), true, after.firstNotNullOfOrNull { twin(it, rules)?.takeIf { twin -> twin !in gone } }) },
        )
    }

    private val Item.six get() = this["v6"] == "true"

    // a rule and the one of its family it comes in before; without one it goes to the end
    private class UfwPlaced(val values: Map<String, String>, val six: Boolean, val next: Item?)

    // ufw numbers the IPv4 rules first and takes a number only from the family of the rule, so a rule and its IPv6 twin come in as two.
    // Those of IPv6 come first, and none of them moves a place of IPv4
    private suspend fun placeUfw(rules: List<Item>, gone: List<Item>, added: List<UfwPlaced>) {
        val left = rules.filter { it !in gone }.toMutableList<Item?>()
        val steps = ufwRemoval(rules, gone) + added.sortedByDescending { it.six }.map { rule ->
            val at = rule.next?.let { left.indexOf(it) }
            if (at != null) left.add(at, null)
            ufwRule(rule.values, at?.let { "${it + 1}" }.orEmpty(), rule.six)
        }
        guardedSteps(UFW_BACKUP, steps)
    }

    private fun ufwValues(rule: Item): Map<String, String> {
        if (rule["direction"] !in listOf("in", "out")) throw DeviceException(ErrorCategory.ArgumentValue, "a ufw rule of routing is removed and added again")
        if (listOf("to-port", "from-port").any { rule[it].orEmpty().let { port -> port.isNotEmpty() && !PORTS.matches(port) } }) {
            throw DeviceException(ErrorCategory.ArgumentValue, "a ufw rule of an application profile is removed and added again")
        }
        return listOf("action", "direction", "protocol", "from", "from-port", "to", "to-port", "interface", "comment").associateWith { rule[it].orEmpty() }
    }

    // the IPv6 rule ufw adds beside an IPv4 one for any address
    private fun twin(rule: Item, rules: List<Item>): Item? {
        if (rule["v6"] == "true" || rule["from"].orEmpty().isNotEmpty() || rule["to"].orEmpty().isNotEmpty()) return null
        val same = listOf("action", "direction", "protocol", "from", "from-port", "to", "to-port", "interface", "comment")
        return rules.firstOrNull { other -> other["v6"] == "true" && same.all { other[it] == rule[it] } }
    }

    private suspend fun setUfw(changes: Map<String, String?>) {
        val steps = ufwSteps(changes)
        if (steps.isEmpty()) return
        if (changes["enabled"] in ValueType.Flag.on) sshAllowedByUfw()
        guardedSteps(UFW_BACKUP, steps)
    }

    private fun ufwSteps(changes: Map<String, String?>): List<String> = buildList {
        for ((key, chain) in listOf("default-incoming" to "incoming", "default-outgoing" to "outgoing", "default-routed" to "routed")) {
            changes[key]?.ifEmpty { null }?.let { require(it in listOf("allow", "deny", "reject"), key, it); add("ufw default $it $chain") }
        }
        changes["logging"]?.ifEmpty { null }?.let { require(it in listOf("off", "low", "medium", "high", "full"), "logging", it); add("ufw logging $it") }
        changes["enabled"]?.let { if (it in ValueType.Flag.on) add("ufw --force enable") else add("ufw disable") }
    }

    // ufw on keeps the session it runs in and drops a new one, so it does not go on without a rule for the port of the session
    private suspend fun sshAllowedByUfw() {
        val port = ssh.exec("echo \$SSH_CONNECTION").output.trim().split(' ').getOrNull(3) ?: return
        val added = root.output("ufw show added").lines()
        val allowed = added.any { line ->
            val words = line.split(' ')
            ("allow" in words || "limit" in words) && "out" !in words &&
                (words.any { it == port || it == "$port/tcp" } || port == "22" && words.any { it.equals("OpenSSH", ignoreCase = true) || it == "ssh" })
        }
        if (!allowed) throw DeviceException(ErrorCategory.ArgumentValue, "ufw would let this session be and keep the next login out: allow $port/tcp first")
    }

    private suspend fun zones(): List<FirewalldZone> = parseFirewalldZones(root.output("firewall-cmd --list-all-zones"))

    private suspend fun firewalldRules(): List<Item> = zones().flatMap { zone ->
        zone.entries.map { (kind, value) ->
            Item("${zone.name}|$kind|$value", linkedMapOf("zone" to zone.name, "kind" to kind, "value" to value, "active" to "${zone.active}"))
        }
    }

    private suspend fun zoneRows(): List<Item> = zones().map { zone ->
        Item(
            zone.name,
            linkedMapOf(
                "name" to zone.name, "default" to "${zone.default}", "active" to "${zone.active}", "target" to zone.values["target"].orEmpty(),
                "interfaces" to zone.values["interfaces"].orEmpty(), "sources" to zone.values["sources"].orEmpty(), "services" to zone.values["services"].orEmpty(),
                "ports" to zone.values["ports"].orEmpty(), "masquerade" to "${zone.values["masquerade"] == "yes"}", "forward" to "${zone.values["forward"] == "yes"}",
            ),
        )
    }

    private suspend fun firewalldArguments(): List<Argument> {
        val zones = zones()
        return listOf(
            Argument("zone", ValueType.Enumeration(closed = true), zones.map { it.name }, default = zones.firstOrNull { it.default }?.name),
            Argument("kind", ValueType.Enumeration(closed = true), KINDS.values.toList(), default = "service"),
            Argument("value", ValueType.Text(), description = "ssh, 8080/tcp, 192.0.2.0/24, eth0 or a rich rule"),
            Argument("active", ValueType.Text(), readOnly = true),
        )
    }

    private suspend fun addFirewalld(values: Map<String, String>): String {
        val line = firewalldAdding(values)
        val id = listOf("zone", "kind", "value").joinToString("|") { values[it].orEmpty() }
        guard.guarded(firewalldBackup(listOf(id), added = true)) { root.output(line) }
        return id
    }

    private fun firewalldAdding(values: Map<String, String>): String {
        val zone = values["zone"].orEmpty().also { require(NAME.matches(it), "zone", it) }
        val kind = values["kind"].orEmpty().also { require(it in KINDS.values, "kind", it) }
        val value = values["value"].orEmpty().also { require(it.isNotEmpty() && '\n' !in it, "value", it) }
        val option = quote(if (kind == "interface") "--change-interface=$value" else "--add-$kind=$value")
        return "firewall-cmd --zone=$zone $option && firewall-cmd --permanent --zone=$zone $option"
    }

    private suspend fun removeFirewalld(ids: List<String>) {
        guardedSteps(firewalldBackup(ids, added = false), ids.map(::firewalldRemoval))
    }

    // what a change of entries puts back: each goes where it was, in what runs, in what is kept or in both. A reload of the files would drop
    // all that only runs, as a port opened until a reboot or the bans of fail2ban, and leave an interface of NetworkManager, which keeps the
    // zone in its own profile, where the change moved it. A value firewalld does not take fails here, before anything has changed
    private fun firewalldBackup(ids: List<String>, added: Boolean): LinuxGuard.Backup {
        val steps = ids.flatMapIndexed { index, id ->
            val (zone, kind, value) = firewalldEntry(id)
            fun option(verb: String) = quote(if (value.isEmpty()) "--$verb-$kind" else "--$verb-$kind=$value")
            listOf("" to "now", " --permanent" to "kept").map { (way, name) ->
                val tool = "firewall-cmd$way"
                if (kind == "interface") {
                    "{ $tool ${quote("--get-zone-of-interface=$value")} > \"\$B/$name$index\" 2>/dev/null || [ \$? = 2 ]; }" to
                        "if [ -s \"\$1/$name$index\" ]; then $tool --zone=\"\$(cat \"\$1/$name$index\")\" ${option("change")}; else $tool --zone=$zone ${option("remove")}; fi"
                } else {
                    "{ $tool --zone=$zone ${option("query")} >/dev/null && touch \"\$B/$name$index\" || [ \$? = 1 ]; }" to
                        "if [ ${if (added) "! " else ""}-e \"\$1/$name$index\" ]; then $tool --zone=$zone ${option(if (added) "remove" else "add")}; fi"
                }
            }
        }
        return LinuxGuard.Backup("firewall", steps.joinToString(" && ") { it.first }, steps.joinToString(" && ") { it.second })
    }

    private fun firewalldRemoval(id: String): String {
        val (zone, kind, value) = firewalldEntry(id)
        require(NAME.matches(zone) && kind in KINDS.values, "rule", id)
        val option = quote("--remove-$kind=$value")
        // what the runtime has the permanent configuration may lack
        return "firewall-cmd --zone=$zone $option && { firewall-cmd --permanent --zone=$zone $option >/dev/null 2>&1; true; }"
    }

    private fun firewalldEntry(id: String) = id.split('|', limit = 3).takeIf { it.size == 3 } ?: throw DeviceException(ErrorCategory.MissingItem, "firewalld has no $id")

    // firewalld keeps no order: the new entry goes in, then the old one out
    private suspend fun changeFirewalld(id: String?, changes: Map<String, String?>) {
        val was = listOf("zone", "kind", "value").zip(firewalldEntry(id.orEmpty())).toMap()
        val values = was.mapValues { (name, old) -> changes[name]?.ifEmpty { null } ?: old }
        if (values == was) return
        addFirewalld(values)
        removeFirewalld(listOf(id.orEmpty()))
    }

    private fun firewalldShown(kind: EditKind, ids: List<String>, values: Map<String, String?>): String? = when (kind) {
        EditKind.Add -> firewalldAdding(values.present())
        EditKind.Set -> ids.singleOrNull()?.let { id ->
            val was = listOf("zone", "kind", "value").zip(firewalldEntry(id)).toMap()
            val now = was.mapValues { (name, old) -> values[name]?.ifEmpty { null } ?: old }
            if (now == was) "" else "${firewalldAdding(now)} && ${firewalldRemoval(id)}"
        }
        else -> null
    }

    private suspend fun firewalldCommand(command: String, arguments: Map<String, String>): List<Item> {
        when (command) {
            "reload" -> guard.guarded(FIREWALLD_BACKUP) { root.output("firewall-cmd --reload") }
            "runtime-to-permanent" -> root.output("firewall-cmd --runtime-to-permanent")
            else -> throw DeviceException(ErrorCategory.MissingItem, "firewalld has no command $command")
        }
        return emptyList()
    }

    private suspend fun setZone(id: String?, changes: Map<String, String?>) {
        val steps = zoneSteps(id.orEmpty(), changes)
        if (steps.isEmpty()) return
        val reloads = !changes["target"].isNullOrEmpty()
        guardedSteps(if (reloads) FIREWALLD_BACKUP else firewalldBackup(listOf("$id|masquerade|"), added = changes["masquerade"] in ValueType.Flag.on), steps)
    }

    private fun zoneSteps(id: String, changes: Map<String, String?>): List<String> {
        val zone = id.takeIf { NAME.matches(it) } ?: throw DeviceException(ErrorCategory.MissingItem, "firewalld has no zone $id")
        return buildList {
            changes["masquerade"]?.let {
                val option = if (it in ValueType.Flag.on) "--add-masquerade" else "--remove-masquerade"
                add("firewall-cmd --zone=$zone $option && firewall-cmd --permanent --zone=$zone $option")
            }
            // the target is a setting of the permanent configuration only, and comes into force with a reload
            changes["target"]?.ifEmpty { null }?.let { require(it in TARGETS, "target", it); add("firewall-cmd --permanent --zone=$zone --set-target=${quote(it)} && firewall-cmd --reload") }
        }
    }

    private suspend fun setDefaultZone(command: String, arguments: Map<String, String>): List<Item> {
        val zone = arguments["number"].orEmpty().also { require(NAME.matches(it), "zone", it) }
        val backup = LinuxGuard.Backup("firewall", "firewall-cmd --get-default-zone > \"\$B/zone\"", "firewall-cmd --set-default-zone=\"\$(cat \"\$1/zone\")\"")
        guard.guarded(backup) { root.output("firewall-cmd --set-default-zone=$zone") }
        return emptyList()
    }

    private suspend fun nft() = parseNftRuleset(root.output("nft -a list ruleset"))

    // only the tables of the change are kept: a whole ruleset put back would take the rules of Docker with it. A copy nft would not load
    // again stops the change before it begins
    private suspend fun guardedNft(tables: List<String>, line: String) {
        val kept = tables.distinct()
        madeByIptables(kept).firstOrNull()?.let {
            throw DeviceException(ErrorCategory.Unsupported, "the table $it was made by iptables, which could not read it after an edit with nft: change its rules on the iptables tab")
        }
        guard.guarded(LinuxGuard.Backup("firewall", "{ ${nftCopy(kept).joinToString(" && ")}; } > \"\$B/rules\" && nft -c -f \"\$B/rules\"", "nft -f \"\$1/rules\"")) { root.output(line) }
    }

    // a table that takes the place of itself alone when the copy is loaded
    private fun nftCopy(tables: List<String>) = tables.map { "echo 'add table $it; delete table $it' && nft list table $it" }

    // iptables has parts of its own in a rule. nft prints them in its words, and iptables, with Docker and fail2ban that work through it,
    // turns down a table once nft has written them so
    private suspend fun madeByIptables(tables: List<String>): List<String> =
        root.output(tables.joinToString("") { "nft --debug=netlink list table $it 2>/dev/null | grep -q '\\[ \\(match\\|target\\) name' && echo '$it'; " } + "true").lines().filter { it.isNotEmpty() }

    // the family and the table of a form, and of a rule or a set by its id
    private fun nftTable(values: Map<String, String>) = "${values["family"].orEmpty().ifEmpty { "inet" }} ${values["table"]}"
    private fun nftTable(id: String) = id.split('/').take(2).joinToString(" ")

    private suspend fun addNft(values: Map<String, String>): String {
        val line = nftAdding(values)
        guardedNft(listOf(nftTable(values)), line)
        return ""
    }

    private fun nftAdding(values: Map<String, String>): String {
        val family = values["family"].orEmpty().ifEmpty { "inet" }.also { require(it in NFT_FAMILIES, "family", it) }
        val table = values["table"].orEmpty().also { require(NAME.matches(it), "table", it) }
        val chain = values["chain"].orEmpty().also { require(NAME.matches(it), "chain", it) }
        val rule = values["rule"].orEmpty().trim().also { require(it.isNotEmpty() && '\n' !in it, "rule", it) }
        return "nft add rule $family $table $chain ${quote(rule)}"
    }

    private suspend fun removeNft(ids: List<String>) {
        val steps = ids.map { id -> nftRule(id).let { (family, table, chain, handle) -> "nft delete rule $family $table $chain handle $handle" } }
        guardedNft(ids.map { nftTable(it) }, steps.joinToString(" && "))
    }

    private fun nftRule(id: String): List<String> {
        val parts = id.split('/')
        if (parts.size != 4 || parts[0] !in NFT_FAMILIES || !NAME.matches(parts[1]) || !NAME.matches(parts[2]) || parts[3].toIntOrNull() == null) {
            throw DeviceException(ErrorCategory.MissingItem, "nftables has no rule $id")
        }
        return parts
    }

    // the comment is a field of the window apart from the rule, and goes back into it
    private fun nftText(rule: String, comment: String) = rule.trim() + if (comment.isEmpty() || " comment " in " $rule ") "" else " comment \"${comment.replace("\"", "")}\""

    private suspend fun changeNft(id: String?, changes: Map<String, String?>) {
        val old = nft().second.firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "nftables has no rule $id")
        val line = nftChange(old, changes).ifEmpty { return }
        guardedNft(listOf(nftTable(old.id)), line)
    }

    private fun nftChange(old: Item, changes: Map<String, String?>): String {
        val (family, table, chain, handle) = nftRule(old.id)
        val rule = changes["rule"] ?: old["rule"].orEmpty()
        val comment = changes["comment"] ?: old["comment"].orEmpty()
        if (rule == old["rule"] && comment == old["comment"]) return ""
        require(rule.isNotBlank() && '\n' !in rule, "rule", rule)
        return "nft replace rule $family $table $chain handle $handle ${quote(nftText(rule, comment))}"
    }

    // a rule of nftables cannot move: it goes and comes back before the rule it is put above, in the same chain
    private suspend fun moveNft(ids: List<String>, before: String?) {
        val rules = nft().second
        val moved = ids.map { id -> rules.firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "nftables has no rule $id") }
        val (family, table, chain) = nftRule(moved.first().id)
        val same = rules.filter { it.id.startsWith("$family/$table/$chain/") }
        if (moved.any { it !in same }) throw DeviceException(ErrorCategory.ArgumentValue, "a rule moves within its chain")
        val anchor = before?.let { id -> same.dropWhile { it.id != id }.firstOrNull { it !in moved } ?: throw DeviceException(ErrorCategory.ArgumentValue, "$id is no rule of the chain") }
        val steps = moved.map { "nft delete rule $family $table $chain handle ${it["handle"]}" } + moved.map { rule ->
            val text = quote(nftText(rule["rule"].orEmpty(), rule["comment"].orEmpty()))
            if (anchor == null) "nft add rule $family $table $chain $text" else "nft insert rule $family $table $chain position ${anchor["handle"]} $text"
        }
        guardedNft(listOf("$family $table"), steps.joinToString(" && "))
    }

    private suspend fun nftSets() = parseNftSets(root.output("nft -a list ruleset"))

    private suspend fun addNftSet(values: Map<String, String>): String {
        val line = nftSetAdding(values)
        guardedNft(listOf(nftTable(values)), line)
        return ""
    }

    // nft add set inet filter blocklist '{ type ipv4_addr; flags interval; }' and its elements after it
    private fun nftSetAdding(values: Map<String, String>): String {
        val family = values["family"].orEmpty().ifEmpty { "inet" }.also { require(it in NFT_FAMILIES, "family", it) }
        val table = values["table"].orEmpty().also { require(NAME.matches(it), "table", it) }
        val name = values["name"].orEmpty().also { require(NAME.matches(it), "name", it) }
        val type = values["type"].orEmpty().trim().also { require(SET_TYPE.matches(it), "type", it) }
        val flags = values["flags"].orEmpty().also { require(it.isEmpty() || SET_FLAGS.matches(it), "flags", it) }
        val timeout = values["timeout"].orEmpty().also { require(it.isEmpty() || SET_TIMEOUT.matches(it), "timeout", it) }
        val spec = listOfNotNull(if (type.startsWith("typeof ")) type else "type $type", flags.ifEmpty { null }?.let { "flags $it" }, timeout.ifEmpty { null }?.let { "timeout $it" })
        val elements = setElements(values["elements"].orEmpty())
        return "nft add set $family $table $name ${quote(spec.joinToString("; ", "{ ", "; }"))}" + if (elements.isEmpty()) "" else " && " + elementLine("add", listOf(family, table, name), elements)
    }

    // nft changes no type, flags or timeout of a set in place: the form changes its elements, those gone first
    private fun nftSetChange(old: Item, changes: Map<String, String?>): String {
        listOf("family", "table", "name", "type", "flags", "timeout").firstOrNull { changes[it] != null && changes[it] != old[it].orEmpty() }?.let {
            throw DeviceException(ErrorCategory.ArgumentValue, "$it: a set keeps it, and is removed and added again for another")
        }
        val set = nftSetId(old.id)
        val was = setElements(old["elements"].orEmpty())
        if ("elements" !in changes) return ""
        val now = setElements(changes["elements"].orEmpty())
        return listOfNotNull(
            (was - now.toSet()).ifEmpty { null }?.let { elementLine("delete", set, it) },
            (now - was.toSet()).ifEmpty { null }?.let { elementLine("add", set, it) },
        ).joinToString(" && ")
    }

    private suspend fun changeNftSet(id: String?, changes: Map<String, String?>) {
        val old = nftSets().firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "nftables has no set $id")
        val line = nftSetChange(old, changes).ifEmpty { return }
        guardedNft(listOf(nftTable(old.id)), line)
    }

    private suspend fun removeNftSets(ids: List<String>) {
        val steps = ids.map { id -> "nft delete set ${nftSetId(id).joinToString(" ")}" }
        guardedNft(ids.map { nftTable(it) }, steps.joinToString(" && "))
    }

    private fun nftSetId(id: String): List<String> =
        id.split('/').takeIf { it.size == 3 && it[0] in NFT_FAMILIES && NAME.matches(it[1]) && NAME.matches(it[2]) } ?: throw DeviceException(ErrorCategory.MissingItem, "nftables has no set $id")

    private fun setElements(text: String): List<String> =
        text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.onEach { element -> require(element.none { it in "{};\n" }, "elements", element) }

    private fun elementLine(verb: String, set: List<String>, elements: List<String>) = "nft $verb element ${set.joinToString(" ")} ${quote(elements.joinToString(", ", "{ ", " }"))}"

    // the file the nftables service loads at boot; ufw and firewalld write the ruleset again when they start, and what works through iptables
    // makes its tables again. A flush of the whole ruleset would empty those tables at each reload, and at boot what iptables loaded first.
    // A file nft would not load leaves the old one, whose copy from before the first save stays beside it
    private suspend fun saveNft(): List<Item> {
        if (ufwOwns()) throw DeviceException(ErrorCategory.Unsupported, "ufw or firewalld keeps the rules of this host and writes them again when it starts")
        val tables = root.output("nft list tables").lines().map { it.removePrefix("table ").trim() }.filter { it.isNotEmpty() }
        val own = tables - madeByIptables(tables).toSet()
        if (own.isEmpty() && tables.isNotEmpty()) throw DeviceException(ErrorCategory.Unsupported, "iptables made every table of this host: they are saved on the iptables tab")
        return saveForBoot(
            "s=nftables; for f in /etc/nftables.conf /etc/sysconfig/nftables.conf /etc/nftables.nft; do [ -f \"\$f\" ] && break; done; [ -f \"\$f\" ] || f=/etc/nftables.conf; " +
                "{ ${(listOf("echo '#!/usr/sbin/nft -f'") + nftCopy(own)).joinToString(" && ")}; } > \"\$f.new\" && nft -c -f \"\$f.new\" && " +
                "{ [ ! -f \"\$f\" ] || [ -f \"\$f.networkhelm-old\" ] || cp -p \"\$f\" \"\$f.networkhelm-old\"; } && mv \"\$f.new\" \"\$f\" || { rm -f \"\$f.new\"; exit 1; }",
        )
    }

    // nothing reads the file while the service of the distribution is not there or off, and the rules would be gone after a restart
    private suspend fun saveForBoot(command: String): List<Item> {
        val service = root.output("$command && $NOT_AT_BOOT").trim()
        if (service.isNotEmpty()) throw DeviceException(ErrorCategory.General, "saved, but not loaded at boot: $service is not installed or not enabled")
        return emptyList()
    }

    private suspend fun ufwOwns(): Boolean {
        val present = tools()
        return "ufw" in present && ufwStatus() == "active" || "firewall-cmd" in present && root.exec("firewall-cmd --state").output.trim() == "running"
    }

    private suspend fun iptables(family: Family) = parseIptablesSave(root.output("${family.tool}-save -c"))

    private fun rules(family: Family) = HostTable(
        IPT_RULE, { iptables(family).second }, slow = true, arguments = { IPT_ARGUMENTS },
        add = { values -> addRule(family, values) }, set = { id, changes -> changeRule(family, id, changes) }, remove = { ids -> removeRules(family, ids) },
        move = { ids, before -> moveRules(family, ids, before) },
        commands = listOf("save"), run = { _, _ -> saveIptables(family) }, present = { "${family.tool}-save" in tools() },
        shown = { kind, _, values, rows -> if (kind == EditKind.Add) ruleAdding(family, values.present()) else rows.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { ruleChange(family, it, values) } },
    )

    private fun chains(family: Family) = HostTable(
        IPT_CHAIN, { iptables(family).first }, slow = true, arguments = { IPT_CHAIN_ARGUMENTS },
        add = { values -> addChain(family, values) }, set = { id, changes -> setPolicy(family, id, changes) }, remove = { ids -> removeChains(family, ids) },
        present = { "${family.tool}-save" in tools() },
        shown = { kind, ids, values, _ -> if (kind == EditKind.Add) chainAdding(family, values.present()) else ids.singleOrNull()?.takeIf { kind == EditKind.Set }?.let { policyLine(family, it, values) } },
    )

    private suspend fun addRule(family: Family, values: Map<String, String>): String {
        val line = ruleAdding(family, values)
        guard.guarded(backup(family, values["table"].orEmpty().ifEmpty { "filter" })) { root.output(line) }
        return ""
    }

    private fun ruleAdding(family: Family, values: Map<String, String>): String {
        val table = values["table"].orEmpty().ifEmpty { "filter" }.also { require(it in IPT_TABLES, "table", it) }
        val chain = values["chain"].orEmpty().ifEmpty { "INPUT" }.also { require(NAME.matches(it), "chain", it) }
        val position = values["position"].orEmpty().also { require(it.isEmpty() || it.toIntOrNull() != null, "position", it) }
        val where = if (position.isEmpty()) "-A $chain" else "-I $chain $position"
        return "${family.tool} -w -t $table $where ${spec(values["rule"].orEmpty())}"
    }

    // Docker and fail2ban put their rules above the others at any time, so the numbers are of the rules as they stand now. Those of a
    // chain go down from the last, and each still points at its rule
    private suspend fun removeRules(family: Family, ids: List<String>) {
        val rules = iptables(family).second
        val gone = ids.map { rules.found(family.tool, it) }.sortedWith(compareBy<Item>({ it["table"] }, { it["chain"] }).thenByDescending { it["number"]?.toInt() })
        guard.guarded(backup(family)) { root.output(gone.joinToString(" && ") { "${family.tool} -w -t ${it["table"]} -D ${it["chain"]} ${it["number"]}" }) }
    }

    private fun spec(rule: String) = words(rule).ifEmpty { throw DeviceException(ErrorCategory.ArgumentValue, "a rule needs its matches and its action, as -p tcp --dport 22 -j ACCEPT") }.joinToString(" ") { quote(it) }

    // a rule changed in its chain keeps its place; one sent to another chain goes to its end
    private suspend fun changeRule(family: Family, id: String?, changes: Map<String, String?>) {
        val old = iptables(family).second.found(family.tool, id)
        val line = ruleChange(family, old, changes).ifEmpty { return }
        guard.guarded(backup(family, changes["table"])) { root.output(line) }
    }

    private fun ruleChange(family: Family, old: Item, changes: Map<String, String?>): String {
        val (table, chain, number) = listOf("table", "chain", "number").map { old[it].orEmpty() }
        val rule = changes["rule"] ?: old["rule"].orEmpty()
        val newTable = changes["table"]?.ifEmpty { null } ?: table
        val newChain = changes["chain"]?.ifEmpty { null } ?: chain
        if (rule == old["rule"] && newTable == table && newChain == chain) return ""
        require(newTable in IPT_TABLES, "table", newTable)
        require(NAME.matches(newChain), "chain", newChain)
        return if (newTable == table && newChain == chain) {
            "${family.tool} -w -t $table -R $chain $number ${spec(rule)}"
        } else {
            "${family.tool} -w -t $newTable -A $newChain ${spec(rule)} && ${family.tool} -w -t $table -D $chain $number"
        }
    }

    // the moved rules leave their chain from the last up and come back in their order before the rule they are put above
    private suspend fun moveRules(family: Family, ids: List<String>, before: String?) {
        val rules = iptables(family).second
        val moved = ids.map { rules.found(family.tool, it) }
        val (table, chain) = listOf("table", "chain").map { moved.first()[it].orEmpty() }
        val same = rules.filter { it["table"] == table && it["chain"] == chain }
        if (moved.any { it !in same }) throw DeviceException(ErrorCategory.ArgumentValue, "a rule moves within its chain")
        val left = same.filter { it !in moved }
        val anchor = before?.let { id -> same.dropWhile { it.id != id }.firstOrNull { it !in moved } }
        val place = anchor?.let { left.indexOf(it) + 1 } ?: (left.size + 1)
        val steps = moved.sortedByDescending { it["number"]?.toIntOrNull() ?: 0 }.map { "${family.tool} -w -t $table -D $chain ${it["number"]}" } +
            moved.mapIndexed { index, rule -> "${family.tool} -w -t $table -I $chain ${place + index} ${spec(rule["rule"].orEmpty())}" }
        guard.guarded(backup(family)) { root.output(steps.joinToString(" && ")) }
    }

    private suspend fun addChain(family: Family, values: Map<String, String>): String {
        root.output(chainAdding(family, values))
        return "${values["table"].orEmpty().ifEmpty { "filter" }}/${values["chain"].orEmpty()}"
    }

    private fun chainAdding(family: Family, values: Map<String, String>): String {
        val table = values["table"].orEmpty().ifEmpty { "filter" }.also { require(it in IPT_TABLES, "table", it) }
        val chain = values["chain"].orEmpty().also { require(NAME.matches(it), "chain", it) }
        return "${family.tool} -w -t $table -N $chain"
    }

    private suspend fun setPolicy(family: Family, id: String?, changes: Map<String, String?>) {
        val line = policyLine(family, id.orEmpty(), changes).ifEmpty { return }
        guard.guarded(backup(family)) { root.output(line) }
    }

    private fun policyLine(family: Family, id: String, changes: Map<String, String?>): String {
        val (table, chain) = id.split('/').takeIf { it.size == 2 && it[0] in IPT_TABLES && NAME.matches(it[1]) } ?: throw DeviceException(ErrorCategory.MissingItem, "${family.tool} has no chain $id")
        val policy = changes["policy"]?.ifEmpty { null } ?: return ""
        require(policy == "ACCEPT" || policy == "DROP", "policy", policy)
        return "${family.tool} -w -t $table -P $chain $policy"
    }

    private suspend fun removeChains(family: Family, ids: List<String>) {
        val steps = ids.map { id ->
            val (table, chain) = id.split('/').takeIf { it.size == 2 && it[0] in IPT_TABLES && NAME.matches(it[1]) } ?: throw DeviceException(ErrorCategory.MissingItem, "${family.tool} has no chain $id")
            "${family.tool} -w -t $table -F $chain && ${family.tool} -w -t $table -X $chain"
        }
        guard.guarded(backup(family)) { root.output(steps.joinToString(" && ")) }
    }

    // where the service of each family of distributions loads the rules at boot
    private suspend fun saveIptables(family: Family): List<Item> {
        if (ufwOwns()) throw DeviceException(ErrorCategory.Unsupported, "ufw or firewalld keeps the rules of this host and writes them again when it starts")
        val (alpine, arch, redHat, debian) = if (family.v4) {
            listOf("/etc/iptables/rules-save", "/etc/iptables/iptables.rules", "/etc/sysconfig/iptables", "/etc/iptables/rules.v4")
        } else {
            listOf("/etc/iptables/rules6-save", "/etc/iptables/ip6tables.rules", "/etc/sysconfig/ip6tables", "/etc/iptables/rules.v6")
        }
        val plugin = if (family.v4) "15-ip4tables" else "25-ip6tables"
        return saveForBoot(
            "s=${family.tool}; if [ -f /etc/alpine-release ]; then f=$alpine; elif [ -f /etc/arch-release ]; then f=$arch; elif [ -d /etc/sysconfig ]; then f=$redHat; " +
                "else f=$debian; s=netfilter-persistent; [ -e /usr/share/netfilter-persistent/plugins.d/$plugin ] || s=iptables-persistent; fi; " +
                "mkdir -p \"\${f%/*}\" && tmp=\$(mktemp \"\$f.XXXXXX\") || exit 1; " +
                "trap 'rm -f \"\$tmp\"' EXIT; ${family.tool}-save > \"\$tmp\" || exit 1; " +
                "if grep -Eiq '^:(DOCKER|f2b|fail2ban)(-|[[:space:]])' \"\$tmp\"; then echo 'iptables includes Docker or fail2ban chains, boot rules unchanged' >&2; exit 1; " +
                "else [ \"\$?\" = 1 ] || exit 1; fi; mv \"\$tmp\" \"\$f\"",
        )
    }

    // iptables-save leaves out a table nothing has used yet, and what the change puts there would stay: an empty one in the copy takes it out
    private fun backup(family: Family, table: String? = null): LinuxGuard.Backup {
        val empty = if (table.isNullOrEmpty()) "" else " && { grep -qx '\\*$table' \"\$B/rules\" || printf '*$table\\nCOMMIT\\n' >> \"\$B/rules\"; }"
        return LinuxGuard.Backup("firewall", "${family.tool}-save > \"\$B/rules\"$empty", "${family.tool}-restore < \"\$1/rules\"")
    }

    private suspend fun ipsets() = parseIpsetSave(root.output("ipset save"))

    private suspend fun addIpset(values: Map<String, String>): String {
        val line = ipsetAdding(values)
        guard.guarded(IPSET_BACKUP) { root.output(line) }
        return ""
    }

    // ipset create blocked hash:net family inet timeout 600 and an add for each element after it
    private fun ipsetAdding(values: Map<String, String>): String {
        val name = values["name"].orEmpty().also { require(IPSET_NAME.matches(it), "name", it) }
        val type = values["type"].orEmpty().also { require(it in IPSET_TYPES, "type", it) }
        val family = values["family"].orEmpty().also { require(it.isEmpty() || it in IPSET_FAMILIES, "family", it) }
        val timeout = values["timeout"].orEmpty().also { require(it.all(Char::isDigit), "timeout", it) }
        val options = values["options"].orEmpty().split(' ').filter { it.isNotEmpty() }.onEach { require(IPSET_WORD.matches(it), "options", it) }
        val create = listOf("ipset create $name $type") + listOfNotNull(family.ifEmpty { null }?.let { "family $it" }, timeout.ifEmpty { null }?.let { "timeout $it" }) + options
        return (listOf(create.joinToString(" ")) + ipsetElements(values["elements"].orEmpty()).map { "ipset add $name $it" }).joinToString(" && ")
    }

    // ipset renames a set in place and changes no type, family, timeout or options of it: the form renames it and changes its elements
    private fun ipsetChange(old: Item, changes: Map<String, String?>): String {
        listOf("type", "family", "timeout", "options").firstOrNull { changes[it] != null && changes[it] != old[it].orEmpty() }?.let {
            throw DeviceException(ErrorCategory.ArgumentValue, "$it: a set keeps it, and is removed and added again for another")
        }
        require(IPSET_NAME.matches(old.id), "name", old.id)
        val renamed = changes["name"]?.takeIf { it != old.id }?.also { require(IPSET_NAME.matches(it), "name", it) }
        val set = renamed ?: old.id
        val was = ipsetElements(old["elements"].orEmpty())
        val now = changes["elements"]?.let(::ipsetElements) ?: was
        return (
            listOfNotNull(renamed?.let { "ipset rename ${old.id} $it" }) +
                (was - now.toSet()).map { "ipset del $set $it" } + (now - was.toSet()).map { "ipset add $set $it" }
            ).joinToString(" && ")
    }

    private suspend fun changeIpset(id: String?, changes: Map<String, String?>) {
        val old = ipsets().firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "ipset has no set $id")
        val line = ipsetChange(old, changes).ifEmpty { return }
        guard.guarded(IPSET_BACKUP) { root.output(line) }
    }

    private suspend fun removeIpsets(ids: List<String>) {
        val steps = ids.map { id -> if (IPSET_NAME.matches(id)) "ipset destroy $id" else throw DeviceException(ErrorCategory.MissingItem, "ipset has no set $id") }
        guard.guarded(IPSET_BACKUP) { root.output(steps.joinToString(" && ")) }
    }

    // an element has no blank in it, and one of hash:ip,port has commas: the elements are cut at blanks and at a comma before one
    private fun ipsetElements(text: String): List<String> =
        text.split(IPSET_SEPARATOR).map { it.trim().trimEnd(',') }.filter { it.isNotEmpty() }.onEach { require(IPSET_WORD.matches(it), "elements", it) }

    // the service of RHEL saves the sets itself, Alpine loads a file for each set from /etc/ipset.d, the rest the output of ipset save
    private suspend fun saveIpsets(): List<Item> = saveForBoot(SAVE_IPSETS)

    private fun List<Item>.found(tool: String, id: String?) = firstOrNull { it.id == id } ?: throw DeviceException(ErrorCategory.MissingItem, "$tool has no rule $id")

    private fun require(valid: Boolean, field: String, value: String) {
        if (!valid) throw DeviceException(ErrorCategory.ArgumentValue, "$field: $value is not a value it takes")
    }

    private companion object {
        val NAME = Regex("[A-Za-z0-9_.@:-]+")
        val ADDRESS = Regex("[0-9A-Fa-f.:/]+")
        val PORTS = Regex("[0-9:,]+")
        val POLICIES = mapOf("DROP" to "deny", "ACCEPT" to "allow", "REJECT" to "reject")
        val TARGETS = listOf("default", "ACCEPT", "DROP", "%%REJECT%%")
        val NFT_FAMILIES = listOf("inet", "ip", "ip6", "arp", "bridge", "netdev")
        val IPT_TABLES = listOf("filter", "nat", "mangle", "raw", "security")

        // the sets there now are emptied and the gone ones made again before the elements come back. Only the missing ones are created:
        // a set whose hash grew since would refuse its old create line and stop the restore
        val IPSET_BACKUP = LinuxGuard.Backup(
            "firewall",
            "ipset save > \"\$B/ipsets\"",
            $$"""ipset list -n > "$1/now" && awk 'FILENAME == ARGV[1] { now[$0]; print "flush " $0; next } !($1 == "create" && ($2 in now))' "$1/now" "$1/ipsets" | ipset -exist restore""",
        )

        val OVERVIEW = listOf("manager", "ufw", "firewalld", "nftables-rules", "iptables-rules", "ip6tables-rules", "iptables-backend")
        val UFW = listOf("number", "action", "direction", "protocol", "to", "to-port", "from", "from-port", "interface", "comment", "v6")
        val UFW_ARGUMENTS = listOf(
            Argument("action", ValueType.Enumeration(closed = true), listOf("allow", "deny", "reject", "limit"), default = "allow"),
            Argument("direction", ValueType.Enumeration(closed = true), listOf("in", "out"), default = "in"),
            Argument("protocol", ValueType.Enumeration(closed = true), listOf("any", "tcp", "udp"), default = "any"),
            Argument("to-port", ValueType.Text(), optional = true, description = "22, 8000:8100 or 80,443"),
            Argument("from-port", ValueType.Text(), optional = true),
            Argument("from", ValueType.Text(), optional = true, default = "any"),
            Argument("to", ValueType.Text(), optional = true, default = "any"),
            Argument("interface", ValueType.Text(), optional = true),
            Argument("comment", ValueType.Text(), optional = true),
            Argument("position", ValueType.Integer(min = 1), optional = true),
        )
        val UFW_SETTINGS = listOf("enabled", "logging", "default-incoming", "default-outgoing", "default-routed")
        val UFW_SETTINGS_ARGUMENTS = listOf(
            Argument("enabled", ValueType.YesNo),
            Argument("logging", ValueType.Enumeration(closed = true), listOf("off", "low", "medium", "high", "full")),
            Argument("default-incoming", ValueType.Enumeration(closed = true), listOf("allow", "deny", "reject")),
            Argument("default-outgoing", ValueType.Enumeration(closed = true), listOf("allow", "deny", "reject")),
            Argument("default-routed", ValueType.Enumeration(closed = true), listOf("allow", "deny", "reject")),
        )
        val FIREWALLD = listOf("zone", "kind", "value", "active")
        val KINDS = linkedMapOf(
            "services" to "service", "ports" to "port", "protocols" to "protocol", "sources" to "source", "interfaces" to "interface",
            "rich rules" to "rich-rule", "forward-ports" to "forward-port", "source-ports" to "source-port", "icmp-blocks" to "icmp-block",
        )
        val ZONE = listOf("name", "default", "active", "target", "interfaces", "sources", "services", "ports", "masquerade", "forward")
        val ZONE_ARGUMENTS = listOf(
            Argument("masquerade", ValueType.YesNo),
            Argument("target", ValueType.Enumeration(closed = true), TARGETS),
        )
        val NFT_RULE = listOf("family", "table", "chain", "handle", "rule", "comment", "packets", "bytes")
        val NFT_ARGUMENTS = listOf(
            Argument("family", ValueType.Enumeration(closed = true), NFT_FAMILIES, default = "inet"),
            Argument("table", ValueType.Text()),
            Argument("chain", ValueType.Text()),
            Argument("rule", ValueType.Text(), description = "tcp dport 22 accept"),
        )
        val NFT_CHAIN = listOf("family", "table", "chain", "type", "hook", "priority", "policy", "rules")
        val NFT_SET = listOf("family", "table", "name", "type", "flags", "timeout", "count", "elements")
        val NFT_SET_ARGUMENTS = listOf(
            Argument("family", ValueType.Enumeration(closed = true), NFT_FAMILIES, default = "inet"),
            Argument("table", ValueType.Text()),
            Argument("name", ValueType.Text()),
            Argument("type", ValueType.Text(), description = "ipv4_addr, inet_service or typeof ip saddr"),
            Argument("flags", ValueType.Text(), optional = true, description = "interval,timeout"),
            Argument("timeout", ValueType.Text(), optional = true, description = "1h"),
            Argument("elements", ValueType.Text(), optional = true, description = "192.0.2.1, 198.51.100.0/24"),
        )
        val SET_TYPE = Regex("[A-Za-z0-9_. ]+")
        val SET_FLAGS = Regex("[a-z,]+")
        val SET_TIMEOUT = Regex("[0-9][0-9a-z]*")
        val IPT_RULE = listOf("table", "chain", "number", "rule", "target", "comment", "packets", "bytes")
        val IPT_ARGUMENTS = listOf(
            Argument("table", ValueType.Enumeration(closed = true), IPT_TABLES, default = "filter"),
            Argument("chain", ValueType.Text(), default = "INPUT"),
            Argument("rule", ValueType.Text(), description = "-p tcp --dport 22 -j ACCEPT"),
            Argument("position", ValueType.Integer(min = 1), optional = true),
        )
        val IPT_CHAIN = listOf("table", "chain", "policy", "packets", "bytes", "rules")
        val IPT_CHAIN_ARGUMENTS = listOf(
            Argument("table", ValueType.Enumeration(closed = true), IPT_TABLES, default = "filter"),
            Argument("chain", ValueType.Text()),
            Argument("policy", ValueType.Enumeration(closed = true), listOf("ACCEPT", "DROP")),
        )
        val IPSET = listOf("name", "type", "family", "timeout", "options", "count", "elements")
        val IPSET_TYPES = listOf(
            "hash:ip", "hash:net", "hash:ip,port", "hash:net,port", "hash:ip,port,ip", "hash:ip,port,net", "hash:net,port,net", "hash:net,net",
            "hash:ip,mark", "hash:net,iface", "hash:mac", "hash:ip,mac", "bitmap:ip", "bitmap:ip,mac", "bitmap:port", "list:set",
        )
        val IPSET_FAMILIES = listOf("inet", "inet6")
        val IPSET_ARGUMENTS = listOf(
            Argument("name", ValueType.Text(maxLength = 31)),
            Argument("type", ValueType.Enumeration(closed = true), IPSET_TYPES, default = "hash:ip"),
            Argument("family", ValueType.Enumeration(closed = true), IPSET_FAMILIES, optional = true),
            Argument("timeout", ValueType.Integer(min = 0), optional = true, description = "seconds"),
            Argument("options", ValueType.Text(), optional = true, description = "hashsize 4096 counters comment, range 0-1023 for bitmap"),
            Argument("elements", ValueType.Text(), optional = true, description = "192.0.2.1, 198.51.100.0/24 or 192.0.2.1,tcp:80"),
        )
        val IPSET_NAME = Regex("[A-Za-z0-9_.@:-]{1,31}")
        val IPSET_WORD = Regex("[A-Za-z0-9_.:/,@-]+")
        val IPSET_SEPARATOR = Regex(",?\\s+")
        val SAVE_IPSETS = $$"""s=ipset; if [ -x /usr/libexec/ipset/ipset.start-stop ]; then /usr/libexec/ipset/ipset.start-stop save; """ +
            $$"""elif [ -f /etc/alpine-release ]; then mkdir -p /etc/ipset.d && ipset save | awk -v d=/etc/ipset.d '$1 == "create" { if (f) close(f); f = d "/" $2 } """ +
            $$"""{ sub(/^[a-z]+ [^ ]+ /, ""); print > f }' && for f in /etc/ipset.d/*; do """ +
            $$"""if [ -f "$f" ] && ! ipset -n list "${f##*/}" >/dev/null 2>&1; then rm -f "$f"; fi; done; """ +
            $$"""else if [ -f /etc/arch-release ]; then f=/etc/ipset.conf; elif [ -d /etc/sysconfig ]; then f=/etc/sysconfig/ipset; """ +
            $$"""else f=/etc/iptables/ipsets; s=netfilter-persistent; [ -e /usr/share/netfilter-persistent/plugins.d/10-ipset ] || s=ipset-persistent; fi; """ +
            $$"""mkdir -p "${f%/*}" && ipset save > "$f.new" && mv "$f.new" "$f"; fi"""

        // prints the service s when it does not start at boot; a host with neither systemd nor OpenRC has nothing to ask
        val NOT_AT_BOOT = $$"""{ if [ -d /run/systemd/system ]; then systemctl is-enabled -q "$s" 2>/dev/null; """ +
            $$"""elif command -v rc-update >/dev/null 2>&1; then rc-update show 2>/dev/null | grep -q "^ *$s |"; fi || echo "$s"; }"""
    }
}

// any of these brings the window of the firewall into the menu
internal val FIREWALL_TOOLS = setOf("ufw", "firewall-cmd", "nft", "iptables-save", "ip6tables-save", "conntrack")

internal class FirewalldZone(val name: String, val default: Boolean, val active: Boolean, val values: Map<String, String>, val entries: List<Pair<String, String>>)

private const val SECTION = "--nh-section--"

// ### tuple ### allow tcp 80 0.0.0.0/0 1000:2000 192.0.2.0/24 in_eth0 comment=72642062: action, protocol, port and address of the
// destination, port and address of the source, the application profiles if any, the direction with the interface. The tuple is the id: a
// number goes to another rule once one comes in above
internal fun parseUfwTuples(v4: String, v6: String): List<Item> {
    fun tuples(text: String, six: Boolean) = text.lines().filter { it.startsWith("### tuple ### ") }.map { it.removePrefix("### tuple ### ").trim().split(' ') to six }
    // a profile with ports of two protocols, as Samba, has a tuple for each, and ufw counts them as one rule
    val rules = (tuples(v4, false) + tuples(v6, true)).withIndex().groupBy { (index, tuple) -> ufwProfile(tuple.first) ?: index }.values.map { same -> same.map { it.value } }
    return rules.mapIndexed { index, same ->
        val (all, six) = same.first()
        val comment = all.lastOrNull()?.takeIf { it.startsWith("comment=") }
        val words = if (comment != null) all.dropLast(1) else all
        val apps = words.size >= 9
        val way = words.getOrElse(if (apps) 8 else 6) { "in" }
        fun any(value: String) = value.takeIf { it != "any" && it != "-" && it != "0.0.0.0/0" && it != "::/0" }.orEmpty()
        val faces = way.split('!').filter { '_' in it }
        Item(
            words.joinToString(" "),
            linkedMapOf(
                "number" to "${index + 1}",
                "action" to words[0].removePrefix("route:"),
                "direction" to if (words[0].startsWith("route:")) "route" else way.substringBefore('_'),
                "protocol" to same.map { (tuple, _) -> any(tuple.getOrElse(1) { "" }) }.filter { it.isNotEmpty() }.distinct().joinToString(", "),
                "to" to any(words.getOrElse(3) { "" }),
                "to-port" to (if (apps) any(words[6]) else "").ifEmpty { any(words.getOrElse(2) { "" }) },
                "from" to any(words.getOrElse(5) { "" }),
                "from-port" to (if (apps) any(words[7]) else "").ifEmpty { any(words.getOrElse(4) { "" }) },
                "interface" to if (faces.size > 1) faces.joinToString(", ") { "${it.substringBefore('_')} ${it.substringAfter('_')}" } else faces.singleOrNull()?.substringAfter('_').orEmpty(),
                "comment" to comment?.removePrefix("comment=")?.chunked(2)?.mapNotNull { it.toIntOrNull(16)?.toByte() }?.toByteArray()?.decodeToString().orEmpty(),
                "v6" to "$six",
            ),
        )
    }
}

// what ufw knows a rule of a profile by: the profile or the port at each end, the addresses and the way with its interfaces
private fun ufwProfile(tuple: List<String>): List<String>? {
    val words = tuple.filterNot { it.startsWith("comment=") }
    if (words.size < 9) return null
    return listOf(words[6].takeIf { it != "-" } ?: words[2], words[3], words[7].takeIf { it != "-" } ?: words[4], words[5], words[8])
}

internal fun parseFirewalldZones(text: String): List<FirewalldZone> {
    val zones = mutableListOf<FirewalldZone>()
    var name: String? = null
    var flags = ""
    val values = linkedMapOf<String, String>()
    // the port forwards and the rich rules, which come a line each below their name
    val listed = mutableListOf<Pair<String, String>>()
    var key = ""
    fun close() {
        val zone = name ?: return
        val entries = values.filterKeys { it in FIREWALLD_KINDS }.flatMap { (key, value) ->
            value.split(' ').filter { it.isNotEmpty() }.map { FIREWALLD_KINDS.getValue(key) to it }
        } + listed
        zones += FirewalldZone(zone, "default" in flags, "active" in flags, values.toMap(), entries)
        values.clear()
        listed.clear()
    }
    for (line in text.lines()) {
        when {
            line.isBlank() -> Unit
            line.startsWith("\t") -> FIREWALLD_KINDS[key]?.let { listed += it to line.trim() }
            !line.startsWith(" ") -> {
                close()
                name = line.substringBefore(" (").trim()
                flags = line.substringAfter(" (", "").substringBefore(')')
            }
            ':' in line -> {
                key = line.substringBefore(':').trim()
                values[key] = line.substringAfter(':').trim()
            }
        }
    }
    close()
    return zones
}

private val FIREWALLD_KINDS = mapOf(
    "services" to "service", "ports" to "port", "protocols" to "protocol", "sources" to "source", "interfaces" to "interface",
    "rich rules" to "rich-rule", "forward-ports" to "forward-port", "source-ports" to "source-port", "icmp-blocks" to "icmp-block",
)

// table inet filter { # handle 1 / chain input { # handle 1 / type filter hook input priority filter; policy accept; / rule # handle 4
internal fun parseNftRuleset(text: String): Pair<List<Item>, List<Item>> {
    val chains = mutableListOf<Item>()
    val rules = mutableListOf<Item>()
    var family = ""
    var table = ""
    var chain: String? = null
    var head = emptyMap<String, String>()
    var count = 0
    fun close() {
        val name = chain ?: return
        chains += Item("$family/$table/$name", linkedMapOf("family" to family, "table" to table, "chain" to name) + head + ("rules" to "$count"))
        chain = null
    }
    for (line in text.lines()) {
        val depth = line.takeWhile { it == '\t' }.length
        val body = line.trim()
        when {
            depth == 0 && body.startsWith("table ") -> {
                close()
                body.split(' ').let {
                    family = it.getOrElse(1) { "" }
                    table = it.getOrElse(2) { "" }
                }
            }
            depth == 1 && body.startsWith("chain ") -> {
                close()
                chain = body.split(' ').getOrElse(1) { "" }
                head = emptyMap()
                count = 0
            }
            depth == 1 -> close()
            depth == 2 && chain != null && body.startsWith("type ") && " hook " in body -> {
                val words = body.split(' ', ';').filter { it.isNotEmpty() }
                fun after(word: String) = words.indexOf(word).takeIf { it >= 0 }?.let { words.getOrNull(it + 1) }.orEmpty()
                head = linkedMapOf("type" to after("type"), "hook" to after("hook"), "priority" to body.substringAfter(" priority ", "").substringBefore(';').trim(), "policy" to after("policy"))
            }
            depth == 2 && chain != null && " # handle " in body -> {
                val handle = body.substringAfterLast(" # handle ").trim()
                var rule = body.substringBeforeLast(" # handle ")
                val counter = Regex("""counter packets (\d+) bytes (\d+)""").find(rule)
                if (counter != null) rule = rule.replace(counter.value, "counter")
                val comment = Regex(""" comment "((?:[^"\\]|\\.)*)"""").find(rule)
                if (comment != null) rule = rule.replace(comment.value, "")
                count++
                rules += Item(
                    "$family/$table/$chain/$handle",
                    linkedMapOf(
                        "family" to family, "table" to table, "chain" to chain.orEmpty(), "handle" to handle, "rule" to rule.trim(),
                        "comment" to comment?.groupValues?.get(1).orEmpty(), "packets" to counter?.groupValues?.get(1).orEmpty(), "bytes" to counter?.groupValues?.get(2).orEmpty(),
                    ),
                )
            }
        }
    }
    close()
    return chains to rules
}

// set blocklist { # handle 3 / type ipv4_addr / flags interval,timeout / timeout 1h / elements = { 192.0.2.1 timeout 1h expires 59m, 198.51.100.0/24 }
// within its table: a long list of elements goes on over the next lines, and an element keeps its key without the timeout, expiry,
// counter and comment nft prints after it
internal fun parseNftSets(text: String): List<Item> {
    val sets = mutableListOf<Item>()
    var family = ""
    var table = ""
    var name: String? = null
    val head = mutableMapOf<String, String>()
    val keys = mutableListOf<String>()
    var elements: String? = null
    fun close() {
        val set = name ?: return
        sets += Item(
            "$family/$table/$set",
            linkedMapOf(
                "family" to family, "table" to table, "name" to set, "type" to head["type"].orEmpty(), "flags" to head["flags"].orEmpty(),
                "timeout" to head["timeout"].orEmpty(), "count" to "${keys.size}", "elements" to keys.joinToString(", "),
            ),
        )
        name = null
        head.clear()
        keys.clear()
    }
    fun take(more: String) {
        val joined = listOfNotNull(elements?.ifEmpty { null }, more).joinToString(" ")
        val parts = closedElements(joined)
        elements = if (parts == null) joined else null
        parts?.forEach { part -> elementKey(part).takeIf { it.isNotEmpty() }?.let { keys += it } }
    }
    for (line in text.lines()) {
        val depth = line.takeWhile { it == '\t' }.length
        val body = line.trim()
        val word = body.substringBefore(' ')
        when {
            elements != null -> take(body)
            depth == 0 && word == "table" -> {
                close()
                body.split(' ').let {
                    family = it.getOrElse(1) { "" }
                    table = it.getOrElse(2) { "" }
                }
            }
            depth == 1 && word == "set" -> {
                close()
                name = body.split(' ').getOrElse(1) { "" }
            }
            depth == 1 -> close()
            depth != 2 || name == null -> Unit
            body.startsWith("elements = {") -> {
                elements = ""
                take(body.removePrefix("elements = {"))
            }
            word == "typeof" -> head["type"] = body
            word in listOf("type", "flags", "timeout") -> head[word] = body.substringAfter(' ')
        }
    }
    close()
    return sets
}

// the elements up to the brace that closes them, cut at the commas outside the quotes of a comment, or null while they go on
private fun closedElements(text: String): List<String>? {
    val parts = mutableListOf<String>()
    var quoted = false
    var start = 0
    for ((index, char) in text.withIndex()) {
        when {
            char == '"' -> quoted = !quoted
            quoted -> Unit
            char == ',' -> {
                parts += text.substring(start, index)
                start = index + 1
            }
            char == '}' -> return parts + text.substring(start, index)
        }
    }
    return null
}

private fun elementKey(element: String): String =
    element.substring(0, listOf(" timeout ", " expires ", " counter ", " comment ").mapNotNull { mark -> element.indexOf(mark).takeIf { it >= 0 } }.minOrNull() ?: element.length).trim()

// *filter / :INPUT ACCEPT [0:0] / [22:4854] -A INPUT -p tcp --dport 22 -j ACCEPT / COMMIT
internal fun parseIptablesSave(text: String): Pair<List<Item>, List<Item>> {
    val chains = linkedMapOf<String, MutableMap<String, String>>()
    val rules = mutableListOf<Item>()
    var table = ""
    val numbers = mutableMapOf<String, Int>()
    val seen = HashMap<String, Int>()
    for (line in text.lines()) {
        when {
            line.startsWith("*") -> table = line.drop(1).trim()
            line.startsWith(":") -> {
                val words = line.drop(1).split(' ')
                val counters = words.getOrNull(2).orEmpty().trim('[', ']').split(':')
                chains["$table/${words[0]}"] = linkedMapOf(
                    "table" to table, "chain" to words[0], "policy" to words.getOrElse(1) { "" }.takeIf { it != "-" }.orEmpty(),
                    "packets" to counters.getOrElse(0) { "" }, "bytes" to counters.getOrElse(1) { "" }, "rules" to "0",
                )
            }
            "-A " in line && (line.startsWith("-A ") || line.startsWith("[")) -> {
                val counters = if (line.startsWith("[")) line.substringBefore(']').drop(1).split(':') else emptyList()
                val spec = line.substringAfter("-A ")
                val chain = spec.substringBefore(' ')
                val rule = spec.substringAfter(' ', "")
                val number = (numbers["$table/$chain"] ?: 0) + 1
                numbers["$table/$chain"] = number
                val key = "$table/$chain/$rule"
                val count = (seen[key] ?: 0) + 1
                seen[key] = count
                chains["$table/$chain"]?.set("rules", "$number")
                val parts = try {
                    words(rule)
                } catch (e: DeviceException) {
                    rule.split(' ')
                }
                fun after(option: String) = parts.indexOf(option).takeIf { it >= 0 }?.let { parts.getOrNull(it + 1) }.orEmpty()
                rules += Item(
                    if (count == 1) key else "$key#$count",
                    linkedMapOf(
                        "table" to table, "chain" to chain, "number" to "$number", "rule" to rule, "target" to after("-j").ifEmpty { after("-g") },
                        "comment" to after("--comment"), "packets" to counters.getOrElse(0) { "" }, "bytes" to counters.getOrElse(1) { "" },
                    ),
                )
            }
        }
    }
    return chains.map { (id, values) -> Item(id, values) } to rules
}

// create blocked hash:net family inet hashsize 1024 maxelem 65536 timeout 600 / add blocked 192.0.2.0/24 timeout 599 packets 0 bytes 0:
// an element keeps its key without the timeout, counters and comment ipset prints after it
internal fun parseIpsetSave(text: String): List<Item> {
    val sets = linkedMapOf<String, Map<String, String>>()
    val elements = mutableMapOf<String, MutableList<String>>()
    for (line in text.lines()) {
        val words = line.trim().split(' ')
        val name = words.getOrNull(1) ?: continue
        when (words[0]) {
            "create" -> {
                val options = words.drop(3).toMutableList()
                fun take(key: String): String {
                    val at = options.indexOf(key).takeIf { it >= 0 && it + 1 < options.size } ?: return ""
                    options.removeAt(at)
                    return options.removeAt(at)
                }
                sets[name] = linkedMapOf("name" to name, "type" to words.getOrElse(2) { "" }, "family" to take("family"), "timeout" to take("timeout"), "options" to options.joinToString(" "))
                elements[name] = mutableListOf()
            }
            "add" -> elements[name]?.add(words.getOrElse(2) { "" })
        }
    }
    return sets.map { (name, values) ->
        val keys = elements[name].orEmpty()
        Item(name, values + linkedMapOf("count" to "${keys.size}", "elements" to keys.joinToString(", ")))
    }
}
