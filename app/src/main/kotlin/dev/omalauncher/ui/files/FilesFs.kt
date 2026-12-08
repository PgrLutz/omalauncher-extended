package dev.omalauncher.ui.files

import android.net.Uri
import dev.omalauncher.storage.PhoneFolders
import dev.omalauncher.storage.PhoneStorage
import dev.omalauncher.linux.GuestEntry
import dev.omalauncher.linux.GuestFs
import dev.omalauncher.linux.copyName
import java.io.File
import java.io.IOException

/** The phone folders the user granted have no Linux path: "phone:/Camera/2026". */
internal class FilesFs(
    private val guest: GuestFs,
    private val phone: PhoneFolders,
) {
    fun isPhone(path: String) = path.startsWith(PHONE)

    private fun inPhone(path: String) = guest.normalize(path.removePrefix(PHONE)).removePrefix("/")

    fun normalize(path: String) = if (isPhone(path)) PHONE + "/" + inPhone(path) else guest.normalize(path)

    fun resolve(path: String) = if (isPhone(path)) normalize(path) else guest.resolve(path)

    fun isDir(path: String) = if (isPhone(path)) inPhone(path).isEmpty() || doc(path).isDir else guest.isDir(path)

    fun uri(path: String): Uri? = if (isPhone(path) && inPhone(path).isNotEmpty()) doc(path).uri else null

    fun isPhoneFolder(path: String) = isPhone(path) && inPhone(path).let { it.isNotEmpty() && '/' !in it }

    fun host(path: String): File = guest.host(path)

    fun list(
        dir: String,
        showHidden: Boolean,
    ): List<GuestEntry> {
        if (!isPhone(dir)) return guest.list(dir, showHidden)
        val docs = if (inPhone(dir).isEmpty()) phone.folders().map { it.root } else phone.list(doc(dir))
        return docs
            .filter { showHidden || !it.name.startsWith('.') }
            .map { GuestEntry(it.name, "$PHONE/${it.path}", it.isDir, isLink = false, size = it.size, modified = it.modified, children = null) }
    }

    fun mkdir(
        dir: String,
        name: String,
    ): String = if (isPhone(dir)) phonePath(phone.mkdir(writable(dir), name)) else guest.mkdir(dir, name)

    fun createFile(
        dir: String,
        name: String,
    ): String = if (isPhone(dir)) phonePath(phone.createFile(writable(dir), name)) else guest.createFile(dir, name)

    fun rename(
        path: String,
        name: String,
    ): String {
        if (!isPhone(path)) return guest.rename(path, name)
        if (isPhoneFolder(path)) throw IOException(NOT_THE_FOLDER)
        val doc = doc(path)
        val dir = doc.path.substringBeforeLast('/')
        if (name != doc.name && phone.child(doc(PHONE + "/" + dir), name) != null) throw IOException("$name already exists")
        return phonePath(phone.rename(doc, name))
    }

    fun delete(path: String) {
        if (!isPhone(path)) return guest.delete(path)
        if (isPhoneFolder(path)) throw IOException(NOT_THE_FOLDER)
        phone.delete(doc(path))
    }

    fun paste(
        paths: List<String>,
        dir: String,
        move: Boolean,
    ) {
        if (paths.none(::isPhone) && !isPhone(dir)) return guest.paste(paths, dir, move)
        val folders = phone.folders()
        val target = if (isPhone(dir)) writable(dir) else null
        val taken = target?.let { phone.list(it).mapTo(HashSet()) { d -> d.name } }
        for (path in paths) {
            if (move && isPhoneFolder(path)) throw IOException(NOT_THE_FOLDER)
            val from = normalize(resolve(path))
            val to = normalize(resolve(dir))
            if (to == from || to.startsWith("$from/")) throw IOException("can't put a folder inside itself")
            if (move && to == normalize(parentOf(from))) continue
            when {
                isPhone(path) && target != null && taken != null -> {
                    val srcPath = inPhone(path)
                    val src = phone.find(srcPath, folders) ?: throw IOException("no $srcPath")
                    val name = freeName(taken, src.name)
                    if (move && src.tree == target.tree && name == src.name) {
                        val moved =
                            runCatching {
                                val srcParent = doc("$PHONE/${srcPath.substringBeforeLast('/')}")
                                phone.moveDocument(src, srcParent, target)
                            }.getOrNull()
                        if (moved != null) {
                            taken += name
                            continue
                        }
                    }
                    val made = copyWithin(src, target, name)
                    taken += name
                    if (move) {
                        try {
                            delete(path)
                        } catch (e: Throwable) {
                            runCatching { phone.delete(made) }
                            throw e
                        }
                    }
                }
                isPhone(path) -> {
                    val srcPath = inPhone(path)
                    val src = phone.find(srcPath, folders) ?: throw IOException("no $srcPath")
                    val destDir = guest.resolve(dir)
                    val destName = guest.freeName(destDir, src.name)
                    val destPath = guest.child(destDir, destName)
                    phone.copyIn(src, guest.host(destPath, followLast = false))
                    if (move) {
                        try {
                            delete(path)
                        } catch (e: Throwable) {
                            runCatching { guest.delete(destPath) }
                            throw e
                        }
                    }
                }
                else -> {
                    // A phone folder can't hold a link.
                    val phoneTarget = target ?: writable(dir)
                    val phoneTaken = taken ?: phone.list(phoneTarget).mapTo(HashSet()) { d -> d.name }
                    val name = freeName(phoneTaken, path.substringAfterLast('/'))
                    val made = phone.copyOut(guest.host(path), phoneTarget, name, knownFree = true)
                    phoneTaken += name
                    if (move) {
                        try {
                            delete(path)
                        } catch (e: Throwable) {
                            runCatching { phone.delete(made) }
                            throw e
                        }
                    }
                }
            }
        }
    }

    private fun copyWithin(
        src: PhoneFolders.Doc,
        dir: PhoneFolders.Doc,
        name: String,
    ): PhoneFolders.Doc {
        if (!src.isDir) return phone.copyDocument(src, dir, name, knownFree = true)
        val made = phone.mkdirFresh(dir, name)
        try {
            for (c in phone.list(src)) copyWithin(c, made, c.name)
            return made
        } catch (e: Throwable) {
            runCatching { phone.delete(made) }
            throw e
        }
    }

    private fun parentOf(path: String) = path.substringBeforeLast('/').ifEmpty { "/" }

    private fun doc(path: String): PhoneFolders.Doc = phone.find(inPhone(path)) ?: throw IOException("no ${inPhone(path)}")

    private fun writable(dir: String): PhoneFolders.Doc {
        if (inPhone(dir).isEmpty()) throw IOException(NOT_HERE)
        return doc(dir).also { if (!it.isDir) throw IOException("${it.name} isn't a folder") }
    }

    private fun phonePath(doc: PhoneFolders.Doc) = "$PHONE/${doc.path}"

    companion object {
        const val PHONE = "phone:"
        private const val NOT_THE_FOLDER = "a phone folder itself is added and removed in settings (permissions)"
        private const val NOT_HERE = "add phone folders in settings (permissions); files go in them"

        /** /sdcard has only Linux's own files; a folder the user granted has everyone's. */
        fun viaGrant(
            path: String,
            grants: List<Pair<String, String>>,
        ): String? {
            val inStorage = path.takeIf { it.startsWith(PhoneStorage.GUEST + "/") }?.removePrefix(PhoneStorage.GUEST + "/") ?: return null
            val (at, name) =
                grants
                    .filter { (at, _) -> at.isNotEmpty() && (inStorage == at || inStorage.startsWith("$at/")) }
                    .maxByOrNull { it.first.length } ?: return null
            return ("$PHONE/$name/" + inStorage.removePrefix(at).trim('/')).trimEnd('/')
        }

        /** Names as [GuestFs.paste] does. */
        fun freeName(
            taken: Collection<String>,
            name: String,
        ): String = copyName(name) { it in taken }
    }
}
