package dev.teutonstudio.ccvisual.project

import java.util.UUID

data class ProjectFileTreeRow(val path: String, val documentId: UUID?, val depth: Int) {
    fun label(collapsed: Set<String>, entrypoint: UUID): String = "  ".repeat(depth) + when {
        documentId == null -> (if (path in collapsed) "> " else "v ") + path.substringAfterLast('/') + "/"
        else -> (if (documentId == entrypoint) "* " else "") + path.substringAfterLast('/')
    }
}
object ProjectFileTree {
    fun rows(files: ProjectFiles, collapsed: Set<String>): List<ProjectFileTreeRow> {
        val folders = files.documents.flatMap { doc ->
            val parts = doc.path.split('/')
            (1 until parts.size).map { parts.take(it).joinToString("/") }
        }.distinct()
        val result = mutableListOf<ProjectFileTreeRow>()
        fun visit(parent: String, depth: Int) {
            folders.filter { it.substringBeforeLast('/', "") == parent }.sorted().forEach { path ->
                result += ProjectFileTreeRow(path, null, depth)
                if (path !in collapsed) visit(path, depth + 1)
            }
            files.documents.filter { it.path.substringBeforeLast('/', "") == parent }.sortedBy { it.path }.forEach {
                result += ProjectFileTreeRow(it.path, it.id, depth)
            }
        }
        visit("", 0)
        return result
    }
}
