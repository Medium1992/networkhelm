package com.vasmarfas.networkhelm.uidefs

// a field stands in the form where every rule holds: the field a rule asks about, and what the answer must be; a rule that greys the field
// leaves it standing, as WinBox shows Src. Port of a rule without a protocol
class UiRule(val controller: UiNode, val pred: JgValue?, val grays: Boolean = false, val locks: Boolean = false, val branches: List<List<UiRule>> = emptyList())

class UiField(val label: String, val kind: String, val readonly: Boolean, val width: Int?, val node: UiNode, val needs: List<UiRule> = emptyList(), val autoset: Boolean = false)

// an inline tab is a heading of a section, and the sections of a window stand one under the other; graphs: the graphs the tab draws under its fields
class UiTab(val title: String, val items: List<UiField?>, val inline: Boolean = false, val graphs: List<UiNode> = emptyList(), val notes: Map<Int, List<String>> = emptyMap())

class UiFlag(val name: String, val letter: String, val node: UiNode? = null)

// beside: the tuple whose toolbar holds the button; below: the field the toolbar follows; neither: a button of the window
// row: counts the toolbars and the separators of the window, so that the buttons of one toolbar share a row and a separator between two toolbars leaves a gap.
// at: the place of the button among all buttons of the window, as its description orders them
// tab: the window of the entry the button opens, by its title, as Restore of Files
class UiLink(val label: String, val entry: String, val group: String? = null, val beside: UiNode? = null, val below: UiNode? = null, val needs: List<UiRule> = emptyList(), val row: Int = 0, val at: Int = 0, val tab: String? = null, val source: UiNode? = null)

// a button of a window: the number of the command of its handler, and where it stands
// global: the command takes no rows, as Reset All Counters beside Reset Counters of the same command
class UiDoit(val title: String, val number: Int, val confirm: Boolean, val needs: List<UiRule>, val tab: String, val beside: UiNode? = null, val below: UiNode? = null, val row: Int = 0, val at: Int = 0, val global: Boolean = false, val arrayIds: Boolean = false)

class UiForm(
    val tabs: List<UiTab>,
    val columns: List<UiField>,
    val flags: List<UiFlag>,
    val commands: List<String>,
    val links: List<UiLink>,
    val extras: List<UiField> = emptyList(),
    val doits: List<UiDoit> = emptyList(),
    val buttons: List<UiLink> = emptyList(),
    val active: Boolean = false,
)

private val valueKinds = setOf(
    "string", "number", "enm", "bool", "ipaddr", "ip6addr", "macaddr", "interval", "bignumber", "multi", "multinumber", "multistring", "bytes", "bigbytes",
    "addr", "network", "network6", "secret", "union", "tuple", "set", "integer", "fixedpoint", "decimal", "bigdecimal", "dateandtime", "age", "raw", "numberrange",
    "multiipaddr", "multinumberrange", "bitrate", "bigbitrate", "unit", "bigunit", "multimacnetwork", "multinetwork", "multibignumber", "multituple", "multibits",
    "script", "netmask", "clocktime", "multiip6addr", "multilinestring", "tristate", "multitristate", "version", "timezone", "date", "file", "password", "opt",
    "not", "group", "numflag", "stringarray", "multiraw", "bigbitchangerate", "bigchangerate", "changerate",
    "ipaddrandport", "hyperlink", "macnetwork", "numberrangelist", "clockdate", "packet", "numbar", "kbytes", "as",
    "bigfixedpoint", "bignumberrange", "biginterval", "multinetwork6", "multitristatearray", "tags",
)

private val holders = setOf("cond", "toolbar", "gridcell", "grid", "autoset")

// the conditions a part of a window names, and the fields they ask about: an object of a window has its own, and the window's stand behind them
private class Scope(val conds: Map<String, UiNode>, val fields: Map<String, UiNode>, val parent: Scope?, val inherited: List<UiRule>) {
    fun cond(name: String): UiNode? = conds[name] ?: parent?.cond(name)

    fun field(name: String): UiNode? = fields[name] ?: parent?.field(name)

    // a condition that names a field the window does not have asks nothing, and one that makes a field read-only leaves it standing;
    // one without hide greys a field out, and a tab, an object or a toolbar under such a condition goes all the same
    fun rules(name: String?, hiding: Boolean = false): List<UiRule> {
        val cond = name?.let(::cond) ?: return emptyList()
        val locks = cond.flag("makero")
        val grays = !locks && !hiding && !cond.flag("hide") && !cond.flag("hidedynamicly")
        fun tests(node: UiNode): List<UiRule> {
            return node.children.map { entry -> UiRule(entry.text("on")?.let(::field) ?: return emptyList(), entry.attrs["pred"], grays, locks) }
        }
        if (cond.text("oron") == null) return tests(cond)
        val seen = HashSet<UiNode>()
        val branches = mutableListOf<List<UiRule>>()
        var current = cond
        while (seen.add(current)) {
            val rules = tests(current)
            if (rules.isEmpty()) return emptyList()
            branches += rules
            current = current.text("oron")?.let(this::cond) ?: break
        }
        return listOf(UiRule(cond, null, grays, locks, branches))
    }

    fun under(on: String?, nodes: List<UiNode>) = Scope(nodes.condsByName(), nodes.fieldsByName(), this, inherited + rules(on, hiding = true))
}

private fun List<UiNode>.condsByName(): Map<String, UiNode> = filter { it.kind == "cond" }.mapNotNull { cond -> cond.name?.let { it to cond } }.toMap()

private fun List<UiNode>.fieldsByName(): Map<String, UiNode> = buildMap {
    for (node in this@fieldsByName) {
        node.name?.takeIf { (node.kind in valueKinds || node.kind == "flag") && it !in this }?.let { put(it, node) }
        node.kind?.takeIf { (it == "dynamic" || it == "invalid") && it !in this }?.let { put(it, node) }
        if (node.kind == "group" || node.kind in holders) putAll(node.children.fieldsByName().filterKeys { it !in this })
        // the negation and the value of an optional field have names of their own, as Protocol-Not and Protocol-Num of a rule
        if (node.kind == "opt" || node.kind == "not") putAll(node.children.fieldsByName().filterKeys { it !in this })
    }
}

// the name the field without a name of a status bar reads under
internal const val STATUS_BAR = "Status Bar"

fun uiForm(window: UiNode): UiForm {
    val tabs = mutableListOf<UiTab>()
    var title = ""
    var items = mutableListOf<UiField?>()
    var graphs = mutableListOf<UiNode>()
    var notes = mutableMapOf<Int, MutableList<String>>()
    val columns = mutableListOf<UiField>()
    val extras = mutableListOf<UiField>()
    val flags = mutableListOf<UiFlag>()
    val commands = mutableListOf<String>()
    val links = mutableListOf<UiLink>()
    val doits = mutableListOf<UiDoit>()
    val buttons = mutableListOf<UiLink>()
    var around = emptyList<UiRule>()
    var inline = false
    var last: UiNode? = null
    var host: UiNode? = null
    var active = false
    var automatic = 0
    var row = 0
    var toolbars = 0
    var placed = 0

    fun close() {
        if (items.any { it != null } || graphs.isNotEmpty() || notes.isNotEmpty()) tabs += UiTab(title, items, inline, graphs, notes)
        items = mutableListOf()
        graphs = mutableListOf()
        notes = mutableMapOf()
    }

    // what a group holds is no part of a form, but the object model reads it as it reads the rest
    fun grouped(nodes: List<UiNode>) {
        for (node in nodes) {
            if (node.kind in valueKinds && node.name != null && !node.flag("nonpublic") && !node.flag("hide")) extras += field(node)
            if (node.kind == "group" || node.kind in holders) grouped(node.children)
        }
    }

    // top: the nodes are the window's own, so a button among them is a button of the window on every tab, as Blink of an ethernet
    fun walk(nodes: List<UiNode>, scope: Scope, top: Boolean = false) {
        for (node in nodes) {
            when (node.kind) {
                "tab" -> {
                    close()
                    title = node.name.orEmpty()
                    inline = node.flag("inline")
                    last = null
                    around = scope.rules(node.text("on"), hiding = true)
                }
                "separator" -> {
                    row++
                    if (items.isNotEmpty() && items.last() != null) items += null
                }
                "active" -> active = true
                "label" -> if (!node.flag("hide") && !node.flag("nonpublic") && node.text("on") == null && around.isEmpty() && scope.inherited.isEmpty()) {
                    node.label?.takeIf { it.isNotBlank() }?.let { notes.getOrPut(items.size) { mutableListOf() } += it }
                }
                "X_valuebar" -> if (node.name != null && !node.flag("nonpublic") && !node.flag("hide")) {
                    val bar = UiNode("number", node.attrs, node.children)
                    items += UiField(node.name.orEmpty(), "number", true, null, bar, around + scope.inherited + scope.rules(node.text("on")))
                    last = bar
                }
                "graph" -> if (node.name != null) graphs += node
                // the graphs of a box stand in its attribute, as Rate Graph and Packet Rate Graph of a rule
                "graphbox" -> graphs += (node.attrs["graphs"] as? JgList)?.items.orEmpty().mapNotNull { (it as? JgObject)?.let(::uiNode) }.filter { it.name != null }
                // a pane of a deck stands while the field the deck selects on holds one of its values, as Jump Target of a rule while the action is jump
                "deck" -> {
                    val chooser = node.text("selon")?.let(scope::field)
                    for (pane in (node.attrs["panes"] as? JgList)?.items.orEmpty().mapNotNull { (it as? JgObject)?.let(::uiNode) }) {
                        val values = pane.attrs["vals"]
                        val chosen = if (chooser != null && values != null) listOf(UiRule(chooser, JgObject(mapOf("type" to JgString("number"), "value" to values)))) else emptyList()
                        walk(pane.children, Scope(pane.children.condsByName(), pane.children.fieldsByName(), scope, scope.inherited + scope.rules(pane.text("on"), hiding = true) + chosen))
                    }
                }
                "statusbar" -> for (bar in node.children.filter { it.kind in valueKinds }) {
                    if (bar.name != null && bar.number("width") != null) columns += field(bar)
                    // the line above the buttons of a window, as link ok of an interface, has no name: it reads under a name of its own, as Status
                    // of an ethernet is a field of PON. The result of a query reads its status bar itself
                    if (bar.name == null && window.kind != "result") extras += field(UiNode(bar.kind, bar.attrs + mapOf("name" to JgString(STATUS_BAR), "ro" to JgNumber(1.0)), bar.children))
                }
                "columnalias" -> node.name?.let { columns += field(node) }
                "lookup" -> if (node.name != null && (window.flag("ro") || node.flag("ro")) && !node.flag("hide") && !node.flag("nonpublic") && (node.number("width") ?: 0) > 0) columns += field(node)
                "doit" -> node.name?.takeIf { it.isNotEmpty() && !node.flag("hide") && !node.flag("nonpublic") }?.let { name ->
                    val array = node.flag("arrayids")
                    if (array && (window.kind != "map" || node.flag("global"))) return@let
                    commands += name
                    node.number("cmd")?.let {
                        doits += UiDoit(
                            name, it.toInt(), array || node.text("confirm") != null, around + scope.inherited + scope.rules(node.text("on")),
                            if (top) "" else title.ifEmpty { "General" }, host, last.takeIf { host == null && toolbars > 0 }, row, placed++, node.flag("global"), array,
                        )
                    }
                }
                "contextmenu" -> if (!node.flag("nonpublic") && !node.flag("hide")) node.text("open")?.let { open ->
                    val needs = around + scope.inherited + scope.rules(node.text("on"))
                    if (node.flag("globalbutton")) links += UiLink(node.name.orEmpty(), open, needs = needs, tab = node.text("tab"))
                    else buttons += UiLink(node.name.orEmpty(), open, node.text("group"), host, last.takeIf { host == null && toolbars > 0 }, needs, row, placed++, node.text("tab"), node)
                }
                "enable" -> flags += UiFlag("disabled", "X")
                "dynamic" -> flags += UiFlag("dynamic", "D")
                "invalid" -> flags += UiFlag("invalid", "I")
                "flag" -> if (node.name != null) node.text("hint")?.takeIf { it.isNotEmpty() }?.let { flags += UiFlag(node.name.orEmpty(), it, node) }
                "object" -> walk(node.children, scope.under(node.text("on"), node.children))
                "autoset" -> {
                    automatic++
                    walk(node.children, node.text("on")?.let { scope.under(it, node.children) } ?: scope)
                    automatic--
                }
                in holders -> {
                    if (node.kind == "toolbar") {
                        row++
                        toolbars++
                    }
                    walk(node.children, node.text("on")?.let { scope.under(it, node.children) } ?: scope)
                    if (node.kind == "toolbar") toolbars--
                }
                in valueKinds -> {
                    if (node.name != null && !node.flag("nonpublic") && node.shownUnset()) {
                        val field = field(node, around + scope.inherited + scope.rules(node.text("on")), automatic > 0)
                        items += field
                        last = node
                        if (field.width != null && field.width > 0 || node.kind == "tuple" && node.children.any { (it.number("width") ?: 0) > 0 }) columns += field
                    }
                    if (node.kind == "group") grouped(node.children)
                    if (node.kind == "tuple") {
                        host = node
                        walk(node.children.filter { it.kind == "toolbar" }, scope.under(node.text("on"), emptyList()))
                        host = null
                    }
                }
            }
        }
    }
    walk(window.children, Scope(window.children.condsByName(), window.children.fieldsByName(), null, emptyList()), top = true)
    close()
    if (tabs.any { it.graphs.isNotEmpty() }) {
        val curves = tabs.flatMap { it.graphs }.flatMap { (it.attrs["curves"] as? JgList)?.items.orEmpty() }
            .mapNotNull { ((it as? JgObject)?.fields?.get("value") as? JgString)?.text }.toSet()
        for (pair in window.children.filter { it.kind == "tuple" && it.flag("nonpublic") }) {
            for (part in pair.children) {
                if (part.name in curves && part.text("id") != null) extras += UiField(part.name.orEmpty(), part.kind.orEmpty(), true, null, part)
            }
        }
    }
    return UiForm(tabs.map { tab -> UiTab(tab.title.ifEmpty { "General" }, tab.items.dropLastWhile { it == null }, tab.inline, tab.graphs, tab.notes) }, columns, flags, commands, links, extras, doits, buttons, active)
}

// an optional field marked hide is one WinBox 3 hid while unset, and WinBox 4 shows with its plus button, as Packet Mark of a rule
private fun UiNode.shownUnset() = !flag("hide") || kind == "opt" || flag("opt")

private fun field(node: UiNode, needs: List<UiRule> = emptyList(), autoset: Boolean = false) =
    UiField(node.label.orEmpty(), node.kind.orEmpty(), node.flag("ro"), node.number("width")?.toInt(), node, needs, autoset)
