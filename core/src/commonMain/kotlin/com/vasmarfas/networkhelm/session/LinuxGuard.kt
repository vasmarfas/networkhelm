package com.vasmarfas.networkhelm.session

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.model.LINK_LOST
import com.vasmarfas.networkhelm.openwrt.quote
import com.vasmarfas.networkhelm.ssh.ExecResult
import com.vasmarfas.networkhelm.ssh.SshSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

// a change that can cut the host off: what it touches is kept first and comes back by itself a minute later unless the session
// still answers after the change, and at once when a new login no longer gets in; the firewall, VPN and containers share it
internal class LinuxGuard(private val ssh: SshSession, private val root: Root, private val login: (suspend () -> Unit)?) {
    // whether a new login got in before the first change: a host that refuses the user a second session, or asks it for more than
    // the session gave, is checked through the session alone
    private var admitted: Boolean? = null

    // save writes what the change touches to $B, restore puts it back from $1; the tag names the folder it is kept in. A save of true
    // keeps nothing: restore undoes the change by a command
    class Backup(val tag: String, val save: String, val restore: String) {
        val undoes = save == "true"

        // removing armed claims the rollback. Only the timer leaves a result for a late reply
        val back = "rm \"\$1/armed\" || exit 75; " + if (undoes) "rm -rf \"\$1\" && { $restore; }" else "{ $restore; } && rm -rf \"\$1\""
        val later = "if rm \"\$1/armed\"; then if ( $restore ) 2> \"\$1/error\"; then " +
            "cd \"\$1\" && rm -rf ./* && touch restored; else touch \"\$1/failed\"; fi; fi"
    }

    // a change of several steps that failed in the middle is taken back at once. The host waits the seconds for the change and the checks
    // after it, and puts things back in a process of its own, which a kill that comes late does not stop halfway
    suspend fun guarded(backup: Backup, seconds: Int = 60, change: suspend (String) -> Unit) {
        val checked = admitted ?: admits().also { admitted = it }
        val folder = "/tmp/networkhelm-${backup.tag}."
        val armed = root.output(
            "B=\$(mktemp -d ${folder}XXXXXX) || exit 1\n{ ${backup.save}; } && touch \"\$B/armed\" || { rm -rf \"\$B\"; exit 1; }\n" +
                "nohup sh -c ${quote("sleep $seconds; { ${backup.later}; } &")} guard \"\$B\" >/dev/null 2>&1 </dev/null &\necho \"\$! \$B\"",
        ).trim().split(' ')
        val pid = armed.getOrNull(0)?.takeIf { it.all(Char::isDigit) } ?: throw DeviceException(ErrorCategory.Api, "the host did not keep what it had before the change: ${armed.joinToString(" ")}")
        val kept = armed.getOrNull(1)?.takeIf { it.startsWith(folder) } ?: throw DeviceException(ErrorCategory.Api, "the host did not keep what it had before the change")
        try {
            change(kept)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            restore(pid, backup, kept, seconds, e)
            throw if (e is DeviceException && e.message == LINK_LOST) DeviceException(ErrorCategory.ConnectionLost, "the connection was lost during the change: what the host had is back", e) else e
        }
        if (!answers()) throw DeviceException(ErrorCategory.ConnectionLost, lost(seconds))
        // a change that keeps the sessions that are open and drops new ones would lock the user out once this session ends
        if (checked && !admits()) {
            restore(pid, backup, kept, seconds, null)
            throw DeviceException(ErrorCategory.ArgumentValue, "after the change the host let no new SSH session in: what it had is back")
        }
        val kill = finish("kill $pid; rm ${quote("$kept/armed")} && rm -rf ${quote(kept)}", seconds, null)
        if (kill.exitStatus != 0) {
            delayed(kept, seconds, null)
            throw DeviceException(ErrorCategory.Api, "the change took longer than $seconds s, and the host put back what it had")
        }
    }

    private suspend fun delayed(kept: String, seconds: Int, cause: Exception?) {
        val result = finish(
            "B=${quote(kept)}; if [ -f \"\$B/restored\" ]; then echo restored; rm -f \"\$B/restored\"; rmdir \"\$B\"; " +
                "elif [ -f \"\$B/failed\" ]; then echo failed; cat \"\$B/error\" >&2; fi",
            seconds, cause,
        )
        when (result.output.trim()) {
            "restored" -> return
            "failed" -> {
                val reason = listOfNotNull(cause?.message, result.error.trim().ifEmpty { "rollback failed" }).joinToString("\n")
                throw DeviceException(ErrorCategory.Api, "the host did not put back what it had before the change and keeps it in $kept: $reason", cause)
            }
            else -> throw DeviceException(ErrorCategory.Api, "rollback not confirmed. Check $kept on the host", cause)
        }
    }

    // a command that undoes a change that failed may have nothing to undo
    private suspend fun restore(pid: String, backup: Backup, kept: String, seconds: Int, cause: Exception?) {
        val result = finish("kill $pid; sh -c ${quote(backup.back)} restore ${quote(kept)}", seconds, cause)
        if (result.exitStatus == 75) return delayed(kept, seconds, cause)
        if (result.exitStatus == 0 || backup.undoes && cause != null && cause.message != LINK_LOST) return
        val reason = listOfNotNull(cause?.message, result.error.trim().ifEmpty { "exit ${result.exitStatus}" }).joinToString("\n")
        val place = if (backup.undoes) "" else " and keeps it in $kept"
        throw DeviceException(ErrorCategory.Api, "the host did not put back what it had before the change$place: $reason", cause)
    }

    // a change that cut the session leaves the putting back to the host, which does it by itself when the time is over
    private suspend fun finish(command: String, seconds: Int, cause: Exception?): ExecResult = try {
        root.exec(command)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw DeviceException(ErrorCategory.ConnectionLost, lost(seconds), cause ?: e)
    }

    private fun lost(seconds: Int) = "the host stopped answering. Check the rollback after $seconds s"

    // as the probe of the session, the login has a job of its own: a connection a firewall drops does not give up when its caller does
    suspend fun admits(): Boolean {
        val login = login ?: return false
        val attempt = CoroutineScope(currentCoroutineContext().minusKey(Job)).async { login() }
        return try {
            withTimeoutOrNull(GUARD_LOGIN) { attempt.await() } != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    // the probe has a job of its own: a command over a connection that went silent does not give up when its caller does
    private suspend fun answers(): Boolean {
        val probe = CoroutineScope(currentCoroutineContext().minusKey(Job)).async { ssh.exec("true") }
        return try {
            withTimeoutOrNull(GUARD_CHECK) { probe.await() } != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        val GUARD_CHECK = 10.seconds
        val GUARD_LOGIN = 20.seconds
    }
}

// what ufw and firewalld had before a change, kept by the guard; the firewall and the NAT of the VPN take them both. The default policies
// of ufw stand apart from its rules, and a ufw that is on reads both again with reload alone: enable leaves it as it runs
internal val UFW_BACKUP = LinuxGuard.Backup(
    "firewall",
    "cp -a /etc/ufw \"\$B/ufw\" && cp -a /etc/default/ufw \"\$B/default\"",
    "rm -rf /etc/ufw && cp -a \"\$1/ufw\" /etc/ufw && cp -a \"\$1/default\" /etc/default/ufw && if grep -q '^ENABLED=yes' /etc/ufw/ufw.conf; then ufw reload; else ufw disable; fi",
)

// a reload puts the files of firewalld into force and forgets what only ran, as a port opened until a reboot. What ran without being kept is
// added again then, and what was kept and did not run is taken out
internal val FIREWALLD_BACKUP = LinuxGuard.Backup(
    "firewall",
    $$"""cp -a /etc/firewalld "$B/firewalld" && firewall-cmd --list-all-zones > "$B/now" && firewall-cmd --permanent --list-all-zones > "$B/kept"""",
    $$"""
        rm -rf /etc/firewalld && cp -a "$1/firewalld" /etc/firewalld && firewall-cmd --reload && {
        for list in now kept; do awk '
            /^[^ \t]/ { zone = $1; next }
            /^\t/ { print zone "|" kind "|" substr($0, 2); next }
            { kind = substr($0, 3, index($0, ":") - 3); sub(/s$/, "", kind); sub(" ", "-", kind) }
            kind == "masquerade" && $2 == "yes" { print zone "|" kind "|" }
            kind ~ /^(interface|source|service|port|protocol|forward-port|source-port|icmp-block)$/ { for (i = 2; i <= NF; i++) print zone "|" kind "|" $i }
        ' "$1/$list" > "$1/$list.entries"; done
        differ() { grep -vxF -f "$1" "$2" | { failed=0; while IFS="|" read -r zone kind value; do
            verb=$3; [ "$verb $kind" = "add interface" ] && verb=change
            firewall-cmd --zone="$zone" "--$verb-$kind${value:+=$value}" || failed=1
        done; [ $failed = 0 ]; }; }
        differ "$1/now.entries" "$1/kept.entries" remove; removed=$?
        differ "$1/kept.entries" "$1/now.entries" add && [ $removed = 0 ]; }
    """.trimIndent(),
)
