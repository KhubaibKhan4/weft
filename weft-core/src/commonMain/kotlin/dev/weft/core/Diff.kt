@file:OptIn(ExperimentalSerializationApi::class)

package dev.weft.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

public class PatchException(message: String) : WeftException(message)

/**
 * Changes from one revision to the next. Nodes are addressed by `#id` or by position:
 * `` (root), `0`, `0/2`, or `0/@topBar` for a slot.
 */
@Serializable
public data class Patch(
    val base: Long? = null,
    val revision: Long,
    val ops: List<PatchOp>,
    /** The id of the document this belongs to. Required when patches are signed. */
    val document: String? = null,
) {
    public fun encode(): String = WeftJson.encodeToString(serializer(), this)

    public fun applyTo(document: Document): Document {
        if (this.document != null && this.document != document.id) throw PatchException("Patch is for '${this.document}', not '${document.id}'")
        if (base != null && base != document.revision) throw PatchException("Patch expects revision $base, but the client has ${document.revision}")
        return ops.fold(document) { doc, op -> op.applyTo(doc) }.copy(revision = revision)
    }

    public companion object {
        public fun decode(text: String): Patch = try { WeftJson.decodeFromString(serializer(), text) }
        catch (e: IllegalArgumentException) { throw PatchException("Not a valid patch: ${e.message?.lineSequence()?.first()}") }
    }
}

@Serializable
@JsonClassDiscriminator("op")
public sealed interface PatchOp {
    @Serializable @SerialName("replace") public data class Replace(val at: String, val node: Node) : PatchOp
    @Serializable @SerialName("remove") public data class Remove(val at: String) : PatchOp
    /** Inserts under the parent [at]. A negative [index] appends. */
    @Serializable @SerialName("insert") public data class Insert(val at: String, val index: Int, val node: Node) : PatchOp
    @Serializable @SerialName("move") public data class Move(val at: String, val from: Int, val to: Int) : PatchOp
    @Serializable @SerialName("props") public data class Props(val at: String, val set: JsonObject = JsonObject(emptyMap()), val unset: List<String> = emptyList()) : PatchOp
    /** Replaces everything about a node except its children and slots. */
    @Serializable @SerialName("node") public data class Shell(val at: String, val node: Node) : PatchOp
    /** Replaces document fields other than the tree, such as `strings` or `theme`. */
    @Serializable @SerialName("document") public data class Fields(val set: JsonObject = JsonObject(emptyMap()), val unset: List<String> = emptyList()) : PatchOp
    /** Pushes a live value. Unlike the document's `state`, it overwrites what the client has. */
    @Serializable @SerialName("state") public data class State(val path: String, val value: JsonElement) : PatchOp
}

private fun PatchOp.applyTo(doc: Document): Document {
    fun edit(at: String, change: (Node) -> Node?): Document {
        val segments = if (at.startsWith("#")) locate(doc.root, at.drop(1)) ?: throw PatchException("No node with id '${at.drop(1)}'")
        else at.split('/').filter { it.isNotEmpty() }
        return doc.copy(root = rewrite(doc.root, segments, 0, change) ?: throw PatchException("The root cannot be removed"))
    }
    return when (this) {
        is PatchOp.Replace -> edit(at) { node }
        is PatchOp.Remove -> edit(at) { null }
        is PatchOp.Insert -> edit(at) { p ->
            val i = if (index < 0) p.children.size else index
            if (i > p.children.size) throw PatchException("Insert index $i is out of range")
            p.copy(children = p.children.take(i) + node + p.children.drop(i))
        }
        is PatchOp.Move -> edit(at) { p ->
            if (from !in p.children.indices || to !in p.children.indices) throw PatchException("Move is out of range")
            p.copy(children = p.children.toMutableList().apply { add(to, removeAt(from)) })
        }
        is PatchOp.Props -> edit(at) { it.copy(props = JsonObject(it.props - unset.toSet() + set)) }
        is PatchOp.Shell -> edit(at) { node.copy(children = it.children, slots = it.slots) }
        is PatchOp.Fields -> {
            val json = WeftJson.encodeToJsonElement(Document.serializer(), doc).jsonObject
            WeftJson.decodeFromJsonElement(Document.serializer(), JsonObject(json - unset.toSet() + set))
        }
        is PatchOp.State -> doc
    }
}

private fun locate(node: Node, id: String): List<String>? {
    if (node.id == id) return emptyList()
    node.children.forEachIndexed { i, c -> locate(c, id)?.let { return listOf("$i") + it } }
    node.slots.forEach { (name, c) -> locate(c, id)?.let { return listOf("@$name") + it } }
    return null
}

private fun rewrite(node: Node, at: List<String>, depth: Int, change: (Node) -> Node?): Node? {
    if (depth == at.size) return change(node)
    val segment = at[depth]
    fun missing(): Nothing = throw PatchException("No node at '${at.joinToString("/")}'")
    if (segment.startsWith("@")) {
        val name = segment.drop(1)
        val next = rewrite(node.slots[name] ?: missing(), at, depth + 1, change)
        return node.copy(slots = if (next == null) node.slots - name else node.slots + (name to next))
    }
    val i = segment.toIntOrNull() ?: missing()
    val next = rewrite(node.children.getOrNull(i) ?: missing(), at, depth + 1, change)
    return node.copy(children = node.children.toMutableList().apply { if (next == null) removeAt(i) else set(i, next) })
}

/** Computes a [Patch], so a server can push small updates without anyone writing patches by hand. */
public object Diff {
    public fun between(old: Document, new: Document): Patch {
        val ops = mutableListOf<PatchOp>()
        fun fields(d: Document) = WeftJson.encodeToJsonElement(Document.serializer(), d).jsonObject - setOf("root", "revision")
        val a = fields(old); val b = fields(new)
        val changed = b.filter { (k, v) -> a[k] != v }
        val unset = (a.keys - b.keys).toList()
        if (changed.isNotEmpty() || unset.isNotEmpty()) ops += PatchOp.Fields(JsonObject(changed), unset)
        node(old.root, new.root, "", ops)
        return Patch(old.revision, new.revision, ops, old.id)
    }

    /** Turns any copy at revision [base] into [new], for when the server no longer has the old copy to compare with. */
    @OptIn(ExperimentalSerializationApi::class)
    public fun full(base: Long, new: Document): Patch {
        val set = JsonObject(WeftJson.encodeToJsonElement(Document.serializer(), new).jsonObject - setOf("root", "revision"))
        val unset = Document.serializer().descriptor.let { d -> (0 until d.elementsCount).map(d::getElementName) } - set.keys - setOf("root", "revision")
        return Patch(base, new.revision, listOf(PatchOp.Fields(set, unset), PatchOp.Replace("", new.root)), new.id)
    }

    private fun node(a: Node, b: Node, at: String, ops: MutableList<PatchOp>) {
        if (a == b) return
        if (a.type != b.type || a.id != b.id || a.slots.keys != b.slots.keys) { ops += PatchOp.Replace(at, b); return }
        if (a.shell() != b.shell()) {
            if (a.shell().copy(props = b.props) == b.shell()) {
                ops += PatchOp.Props(at, JsonObject(b.props.filter { (k, v) -> a.props[k] != v }), (a.props.keys - b.props.keys).toList())
            } else ops += PatchOp.Shell(at, b.shell())
        }
        b.slots.forEach { (name, slot) -> node(a.slots.getValue(name), slot, join(at, "@$name"), ops) }
        children(a, b, at, ops)
    }

    private fun Node.shell() = copy(children = emptyList(), slots = emptyMap())
    private fun join(at: String, segment: String) = if (at.isEmpty()) segment else "$at/$segment"

    private fun children(a: Node, b: Node, at: String, ops: MutableList<PatchOp>) {
        // Nodes with an id match by id. The rest match in order among nodes of the same type.
        val free = a.children.indices.toMutableList()
        val match = b.children.map { n ->
            free.firstOrNull { i -> a.children[i].let { it.type == n.type && it.id == n.id } }?.also { free.remove(it) }
        }
        free.sortedDescending().forEach { ops += PatchOp.Remove(join(at, "$it")) }
        val working = a.children.indices.filter { it !in free }.toMutableList<Int?>()
        b.children.forEachIndexed { i, n ->
            val source = match[i]
            if (source == null) {
                ops += PatchOp.Insert(at, i, n)
                working.add(i, null)
            } else {
                val from = working.indexOf(source)
                if (from != i) { ops += PatchOp.Move(at, from, i); working.add(i, working.removeAt(from)) }
            }
        }
        b.children.forEachIndexed { i, n -> match[i]?.let { node(a.children[it], n, join(at, "$i"), ops) } }
    }
}
