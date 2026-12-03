package com.shizq.bika.feature.comicdetail.impl

import androidx.compose.runtime.Immutable
import com.shizq.bika.core.data.model.ComicDetail
import com.shizq.bika.core.data.model.RecommendedComic

data class ComicDetailControlsState(
    val downloadState: ComicDownloadState = ComicDownloadState.NotDownloaded,
    val resumeChapterOrder: Int = 1,
    val hasReadProgress: Boolean = false,
    val readingStatus: ComicReadingStatus? = null,
) {
    val isDownloaded: Boolean
        get() = downloadState is ComicDownloadState.Downloaded
}

sealed interface UnitedDetailsUiState {
    data object Initialize : UnitedDetailsUiState

    @Immutable
    data class Content(
        val id: String,
        val detail: ComicDetail = ComicDetail(),
        val recommendations: List<RecommendedComic> = emptyList(),
    ) : UnitedDetailsUiState

    data class Error(val cause: Throwable) : UnitedDetailsUiState
}
