package io.debugtools.cases

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The names of an app's case files: `<case>.<tag>-case.json` for each case and `<tag>-cases.json` for "share all",
 * so the files say which app they are for. Never change an app's [tag]: its saved cases would stop being listed.
 */
data class CaseFileNames(val tag: String = "debug") {
    val suffix: String get() = ".$tag-case.json"

    /** The file "share all" writes: every case of the folder in one file, read back by an import. */
    val bundle: String get() = "$tag-cases.json"
}

/** What an import did: the cases added to the folder, and the files that held none. */
data class ImportResult(val saved: Int, val skipped: Int)

/** The folder the cases are kept in: one text file per case. */
interface CaseFiles {
    /** The folder's name, as the tester picked it. */
    val name: String
    fun list(): List<String>
    fun read(file: String): String?
    fun write(file: String, text: String)
    fun delete(file: String)

    /** A content URI of [file] that other apps can be granted to read, to share it; null when there is none. */
    fun uri(file: String): Uri? = null
}

/**
 * A folder the tester picked with the system's folder picker (`ACTION_OPEN_DOCUMENT_TREE`). Android keeps the
 * app's access to it across restarts once the grant is persisted, and the files stay when the app is uninstalled:
 * after a reinstall the tester picks the same folder and the cases come back. It needs no permission.
 */
class TreeCaseFiles(private val context: Context, private val tree: Uri) : CaseFiles {

    private val resolver get() = context.contentResolver
    private val folder: Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    override val name: String
        get() = query(folder, DocumentsContract.Document.COLUMN_DISPLAY_NAME).firstOrNull()?.second ?: tree.lastPathSegment.orEmpty()

    override fun list(): List<String> = children().map { it.second }

    override fun read(file: String): String? =
        find(file)?.let { uri -> resolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }

    override fun write(file: String, text: String) {
        val uri = find(file) ?: DocumentsContract.createDocument(resolver, folder, MIME, file) ?: error("Cannot create $file")
        resolver.openOutputStream(uri, "wt")?.use { it.write(text.encodeToByteArray()) } ?: error("Cannot write $file")
    }

    override fun delete(file: String) {
        find(file)?.let { DocumentsContract.deleteDocument(resolver, it) }
    }

    override fun uri(file: String): Uri? = find(file)

    private fun find(file: String): Uri? = children().firstOrNull { it.second == file }
        ?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.first) }

    /** The folder's files as (document id, display name). */
    private fun children(): List<Pair<String, String>> = query(
        DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(folder)),
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    )

    private fun query(uri: Uri, column: String): List<Pair<String, String>> {
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, column)
        return resolver.query(uri, columns, null, null, null)?.use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) }
        }.orEmpty()
    }

    private companion object {
        const val MIME = "application/json"
    }
}

/**
 * The saved use cases, read from [files] (null until the tester picks a folder). Nothing is read until [reload],
 * and every call touches the folder, so call them off the main thread.
 */
class CaseStore(
    private var files: CaseFiles? = null,
    /** How the app names its case files, so cases saved by another app in the same folder are not listed. */
    val names: CaseFileNames = CaseFileNames(),
) {

    private val _cases = MutableStateFlow<List<SavedCase>>(emptyList())

    /** Each case's file in the folder, by case id: a case keeps the file it was found or first written in. */
    private val fileOf = mutableMapOf<String, String>()

    /** Newest first. */
    val cases: StateFlow<List<SavedCase>> = _cases.asStateFlow()

    private val _folder = MutableStateFlow<String?>(null)

    /** The picked folder's name; null while there is none. */
    val folder: StateFlow<String?> = _folder.asStateFlow()

    fun useFolder(next: CaseFiles?) {
        files = next
        reload()
    }

    fun reload() {
        val folder = files
        _folder.value = runCatching { folder?.name }.getOrNull()
        _cases.value = if (folder == null) {
            emptyList()
        } else {
            runCatching {
                fileOf.clear()
                folder.list()
                    .filter { it.endsWith(names.suffix) }
                    .mapNotNull { file -> folder.read(file)?.let(SavedCase::fromJson)?.also { fileOf[it.id] = file } }
                    .sortedByDescending { it.savedAt }
            }.getOrDefault(emptyList())
        }
    }

    /** False when there is no folder or it cannot be written. */
    fun save(case: SavedCase): Boolean {
        val folder = files ?: return false
        return runCatching {
            val file = fileOf[case.id] ?: freeFileName(folder, case.name)
            folder.write(file, SavedCase.toJson(case))
            fileOf[case.id] = file
        }
            .onSuccess { _cases.value = (listOf(case) + _cases.value.filterNot { it.id == case.id }) }
            .isSuccess
    }

    /** The case's file name in the folder: its name, as the tester reads it on a shared file. */
    fun fileNameOf(case: SavedCase): String = fileOf[case.id] ?: "${case.id}${names.suffix}"

    /** The case's file, to share it with another app; null without a folder or a file. */
    fun uriOf(case: SavedCase): Uri? = runCatching { files?.uri(fileNameOf(case)) }.getOrNull()

    /** `<name><suffix>` (`Oud.debug-case.json`), or `<name> 2…` when another case's file has that name. */
    private fun freeFileName(folder: CaseFiles, name: String): String {
        val taken = (folder.list() + fileOf.values).toSet()
        val base = fileSafe(name)
        return generateSequence(1) { it + 1 }
            .map { n -> if (n == 1) "$base${names.suffix}" else "$base $n${names.suffix}" }
            .first { it !in taken }
    }

    /**
     * Adds the cases in [texts] (each the text of a case file another tester shared) to the folder, keeping their
     * ids, so importing the same file twice keeps one case. Null when there is no folder to keep them in.
     */
    fun import(texts: List<String>): ImportResult? {
        if (files == null) return null
        val perFile = texts.map(SavedCase::allFrom)
        val saved = perFile.flatten().distinctBy { it.id }.count(::save)
        return ImportResult(saved = saved, skipped = perFile.count { it.isEmpty() })
    }

    /**
     * Every case of the folder in one file ([CaseFileNames.bundle], written over each time and never listed as a
     * case), to share them at once; null without a folder, a case or a file.
     */
    fun bundleUri(): Uri? {
        val folder = files ?: return null
        val cases = _cases.value.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            folder.write(names.bundle, SavedCase.toBundle(cases))
            folder.uri(names.bundle)
        }.getOrNull()
    }

    fun delete(case: SavedCase) {
        val folder = files ?: return
        runCatching { folder.delete(fileNameOf(case)) }
        fileOf.remove(case.id)
        _cases.value = _cases.value.filterNot { it.id == case.id }
    }

    private companion object {
        const val MAX_NAME = 60
        private val UNSAFE = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

        /** The case's name as a file name: characters no file system takes become spaces, and an empty name `case`. */
        fun fileSafe(name: String): String =
            name.replace(UNSAFE, " ").replace(Regex("\\s+"), " ").trim().take(MAX_NAME).trim().ifEmpty { "case" }
    }
}
