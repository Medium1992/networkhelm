package com.vasmarfas.networkhelm.openwrt

import com.vasmarfas.networkhelm.model.DeviceException
import com.vasmarfas.networkhelm.model.ErrorCategory
import com.vasmarfas.networkhelm.ssh.SshSession

suspend fun installAcl(ssh: SshSession) {
    val script = "set -e\ncat > $ACL_FILE <<'EOF'\n$ACL\nEOF\n" +
        "grep -qx $ACL_FILE /etc/sysupgrade.conf || echo $ACL_FILE >> /etc/sysupgrade.conf\n" +
        "/etc/init.d/rpcd reload\n"
    val result = ssh.exec(script)
    if (result.exitStatus != 0) throw DeviceException(ErrorCategory.General, "the ACL was not laid on the router: ${result.error.ifBlank { result.output }}")
}

private const val ACL_FILE = "/usr/share/rpcd/acl.d/networkhelm.json"

internal val ACL = """
{
	"networkhelm": {
		"description": "NetworkHelm client",
		"read": {
			"ubus": {
				"uci": [ "configs", "get" ],
				"system": [ "board", "info" ],
				"networkhelm": [ "magitrickle", "mihomo" ],
				"file": [ "list", "read" ],
				"session": [ "access" ]
			},
			"file": {
				"/usr/share/luci/menu.d": [ "list" ],
				"/usr/share/luci/menu.d/*.json": [ "read" ],
				"/www/luci-static/resources/view/status/*-services.js": [ "read" ]
			},
			"uci": [ "openssl", "ubootenv", "ubihealthd", "snmpd" ]
		}
	},
	"networkhelm-magitrickle": {
		"description": "Edit MagiTrickle groups and rules",
		"write": {
			"ubus": {
				"networkhelm": [ "magitrickle_edit" ]
			}
		}
	}
}
""".trim()
