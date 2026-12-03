package me.rerere.rikkahub.ui.pages.extensions.workspace

internal data class WorkspaceFileLoadState(
    val attempt: Int = 0,
    val loading: Boolean = true,
    val error: String? = null,
) {
    fun retry(): WorkspaceFileLoadState =
        if (loading || error == null) this else WorkspaceFileLoadState(attempt + 1)

    fun finished(attempt: Int, error: String?): WorkspaceFileLoadState =
        if (!loading || this.attempt != attempt) this else copy(loading = false, error = error)
}
