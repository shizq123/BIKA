@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.shizq.bika.ui.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.cachedIn
import androidx.paging.filter
import androidx.paging.map
import com.shizq.bika.core.data.model.ComicLocalStatus
import com.shizq.bika.core.data.repository.ComicsRepository
import com.shizq.bika.core.data.repository.ReadingHistoryRepository
import com.shizq.bika.core.data.repository.UserPreferencesRepository
import com.shizq.bika.core.domain.filter.ComicFilterPolicy
import com.shizq.bika.core.domain.filter.FeedCriteria
import com.shizq.bika.core.domain.filter.GlobalContentPolicy
import com.shizq.bika.core.domain.filter.ReadingProgressFilter
import com.shizq.bika.core.domain.filter.compileFilterPolicy
import com.shizq.bika.core.model.ComicSummary
import com.shizq.bika.core.model.FavoriteTag
import com.shizq.bika.core.model.SortOrder
import com.shizq.bika.navigation.DiscoveryAction
import com.shizq.bika.paging.AdvancedSearchPagingSource
import com.shizq.bika.paging.ChannelPagingSource
import com.shizq.bika.paging.FavouriteComicsPagingSource
import com.shizq.bika.paging.FixedPagePagingSource
import com.shizq.bika.paging.KnightPagingSource
import com.shizq.bika.paging.RecentUpdatesPagingSource
import com.shizq.bika.paging.SinglePagePagingSource
import com.shizq.bika.util.injectFromHistoryMap
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Feed 生命周期适配层；Paging 3 是列表数据与加载状态的唯一数据源。 */
@HiltViewModel(assistedFactory = FeedViewModel.Factory::class)
class FeedViewModel @AssistedInject constructor(
    private val userPreferences: UserPreferencesRepository,
    private val readingHistory: ReadingHistoryRepository,
    private val comics: ComicsRepository,
    private val channelPagingSourceFactory: ChannelPagingSource.Factory,
    private val knightPagingSourceFactory: KnightPagingSource.Factory,
    private val advancedSearchPagingSourceFactory: AdvancedSearchPagingSource.Factory,
    private val favouriteComicsPagingSourceFactory: FavouriteComicsPagingSource.Factory,
    private val recentUpdatesPagingSourceProvider: jakarta.inject.Provider<RecentUpdatesPagingSource>,
    @Assisted val currentAction: DiscoveryAction,
) : ViewModel() {

    private val query = MutableStateFlow(FeedQuery())
    private val supportsPagination = currentAction != DiscoveryAction.ToCollections &&
        currentAction != DiscoveryAction.ToRandom
    private val pagingController = FeedPagingController(supportsPagination)

    init {
        viewModelScope.launch {
            combine(
                query.map { it.sort }.distinctUntilChanged(),
                userPreferences.userData
                    .map { it.app.continuousScrollEnabled }
                    .distinctUntilChanged(),
            ) { sort, continuous -> sort to continuous }
                .collect { (sort, continuous) -> pagingController.configure(sort, continuous) }
        }
    }

    val uiState = combine(
        query,
        userPreferences.userData,
        pagingController.state,
    ) { query, preferences, paging ->
        val filter = preferences.filter
        FeedUiState(
            data = FeedData(
                query = query,
                favoriteTags = filter.favoriteTags,
                globalPolicy = GlobalContentPolicy(
                    blockedTopicsEnabled = filter.globalTopicBlockEnabled,
                    blockedTopics = filter.globalBlockedTopics.toSet(),
                    readingStatusEnabled = filter.globalReadingStatusEnabled,
                    globalReadingStatuses = ReadingProgressFilter.parseSet(filter.globalReadingStatuses),
                    blockedTags = filter.blockedTags,
                ),
            ),
            preferencesReady = paging.request?.let {
                it.sort == query.sort && it.continuousScrollEnabled ==
                    (preferences.app.continuousScrollEnabled || !supportsPagination)
            } == true,
            pagination = FeedPagination(
                continuousScrollEnabled = paging.request?.continuousScrollEnabled
                    ?: preferences.app.continuousScrollEnabled,
                currentPage = paging.request?.page ?: 1,
                totalPages = paging.totalPages,
                supportsPagination = supportsPagination,
                revision = paging.request?.revision ?: 0,
            ),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = FeedUiState(),
    )

    /**
     * 独立订阅本地状态映射，在 UI 渲染卡片时 O(1) 注入，避免触发 Paging 流重建影响滚动位置。
     *
     * 映射里不含页码（见 [ComicLocalStatus]），阅读器每秒一次的进度写入只要没改变
     * 「读到哪一话 / 读完没有」，StateFlow 就不会发射新值，卡片不重组、Paging 流也不重建。
     *
     * WhileSubscribed：页面压在回退栈里时停掉数据库订阅；最后一个值会保留，
     * 返回时先用旧值渲染，再由重新订阅带来的查询结果更新。
     */
    val historyByComicId: StateFlow<Map<String, ComicLocalStatus>> = readingHistory.comicLocalStatuses
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyMap(),
        )

    private val filterPolicy: Flow<ComicFilterPolicy> = uiState
        .filter { it.preferencesReady }
        .map { state ->
            compileFilterPolicy(
                local = state.data.query.criteria,
                global = state.data.globalPolicy,
            )
        }
        .distinctUntilChanged()

    // 仅在启用阅读状态筛选时才订阅历史库参与过滤，平时维持单次空映射，避免阅读记录变更重建 Paging 流影响滚动恢复。
    private val activeReadingHistory: Flow<Map<String, ComicLocalStatus>> = filterPolicy
        .map { it.readingStatuses.isNotEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { needHistory ->
            if (needHistory) historyByComicId else flowOf(emptyMap())
        }

    private var pagingScope: CoroutineScope? = null

    internal val pagingSession = pagingController.state
        .map { it.request }
        .filterNotNull()
        .distinctUntilChanged()
        .mapLatest { request ->
            pagingScope?.cancel()
            val scope = CoroutineScope(
                viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]),
            ).also { pagingScope = it }
            val remotePages = Pager(
                config = PagingConfig(
                    pageSize = PAGE_SIZE,
                    initialLoadSize = PAGE_SIZE,
                    prefetchDistance = 4,
                    enablePlaceholders = false,
                ),
                pagingSourceFactory = {
                    val source = createPagingSource(request.sort)
                    val selected = if (request.continuousScrollEnabled) {
                        source
                    } else {
                        FixedPagePagingSource(source, request.page)
                    }
                    pagingController.track(request, selected)
                },
            ).flow.cachedIn(scope)
            FeedPagingSession(
                request = request,
                comics = combine(
                    remotePages,
                    filterPolicy,
                    activeReadingHistory,
                ) { pagingData, policy, historyMap ->
                    when {
                        policy.isEmpty -> pagingData
                        policy.readingStatuses.isEmpty() -> pagingData.filter(policy::matches)
                        else -> pagingData
                            .map { it.injectFromHistoryMap(historyMap) }
                            .filter(policy::matches)
                    }
                }.cachedIn(scope),
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun createPagingSource(sort: SortOrder): PagingSource<Int, ComicSummary> =
        when (val action = currentAction) {
            is DiscoveryAction.Channel -> channelPagingSourceFactory.create(action.name, sort)
            is DiscoveryAction.Knight -> knightPagingSourceFactory.create(action.id, sort)
            is DiscoveryAction.AdvancedSearch -> advancedSearchPagingSourceFactory.create(action.name, sort)
            DiscoveryAction.ToFavourite -> favouriteComicsPagingSourceFactory.create(sort)
            DiscoveryAction.ToRecent -> recentUpdatesPagingSourceProvider.get()
            DiscoveryAction.ToCollections -> SinglePagePagingSource {
                comics.getCollectionComics()
            }
            DiscoveryAction.ToRandom -> SinglePagePagingSource {
                comics.getRandomComics()
            }
        }

    fun dispatch(action: FeedAction) {
        when (action) {
            FeedAction.ClearFilters -> query.update {
                it.copy(criteria = it.criteria.clear())
            }

            is FeedAction.ChangeSort -> query.update { it.copy(sort = action.sort) }

            FeedAction.PreviousPage -> pagingController.state.value.request?.let {
                pagingController.changePage(it.page - 1)
            }

            FeedAction.NextPage -> pagingController.state.value.request?.let {
                if (it.page < Int.MAX_VALUE) pagingController.changePage(it.page + 1)
            }

            is FeedAction.JumpToPage -> pagingController.changePage(action.page)

            is FeedAction.ToggleIncludedTopic -> query.update {
                it.copy(criteria = it.criteria.toggleIncludedTopic(action.topic))
            }

            is FeedAction.ToggleExcludedTopic -> toggleFilterOption(
                isGlobal = uiState.value.excludeTopicsGlobal,
                value = action.topic,
                removeLocal = { topic ->
                    if (topic in excludedTopics) copy(excludedTopics = excludedTopics - topic) else this
                },
                toggleLocal = FeedCriteria::toggleExcludedTopic,
                toggleGlobal = { userPreferences.toggleGlobalExcludedTopic(action.topic) },
            )

            is FeedAction.ToggleStatus -> query.update {
                it.copy(criteria = it.criteria.toggleStatus(action.status))
            }

            is FeedAction.ToggleReadingStatus -> toggleFilterOption(
                isGlobal = uiState.value.readingStatusGlobal,
                value = action.status,
                removeLocal = { status ->
                    if (status in readingStatuses) copy(readingStatuses = readingStatuses - status) else this
                },
                toggleLocal = FeedCriteria::toggleReadingStatus,
                toggleGlobal = { userPreferences.toggleGlobalReadingStatus(action.status.name) },
            )

            is FeedAction.ToggleEpisodeRange -> query.update {
                it.copy(criteria = it.criteria.toggleEpisodeRange(action.range))
            }

            is FeedAction.TogglePageRange -> query.update {
                it.copy(criteria = it.criteria.togglePageRange(action.range))
            }

            is FeedAction.SetGlobalTopicFilter -> setGlobalFilterEnabled(
                enabled = action.enabled,
                drainLocal = {
                    val drained = excludedTopics
                    (if (drained.isEmpty()) this else copy(excludedTopics = emptySet())) to drained
                },
                enableGlobal = { topics -> userPreferences.enableGlobalTopicBlock(topics.toList()) },
                disableGlobal = { userPreferences.setExcludeTopicsGlobal(false) },
            )

            is FeedAction.SetGlobalReadingStatusFilter -> setGlobalFilterEnabled(
                enabled = action.enabled,
                drainLocal = {
                    val drained = readingStatuses
                    (if (drained.isEmpty()) this else copy(readingStatuses = emptySet())) to drained
                },
                enableGlobal = { statuses ->
                    userPreferences.enableGlobalReadingStatus(statuses.mapTo(linkedSetOf()) { it.name })
                },
                disableGlobal = { userPreferences.setReadingStatusGlobal(false) },
            )

            is FeedAction.AddFavorite -> persist {
                userPreferences.updateFavoriteTags { tags ->
                    addFavoriteTagToList(tags, action.tag)
                }
            }

            is FeedAction.RemoveFavorite -> persist {
                userPreferences.updateFavoriteTags { tags ->
                    removeFavoriteTagFromList(tags, action.tag)
                }
            }

            is FeedAction.RenameFavorite -> {
                val name = normalizeFavoriteTagName(action.name) ?: return
                persist {
                    userPreferences.updateFavoriteTags { tags ->
                        renameFavoriteTagInList(tags, action.tag, name)
                    }
                }
            }

            is FeedAction.MoveFavorite -> persist {
                userPreferences.updateFavoriteTags { tags ->
                    moveFavoriteTagInList(tags, action.fromIndex, action.toIndex)
                }
            }

            is FeedAction.AddCustomFavorite -> {
                val name = normalizeFavoriteTagName(action.name) ?: return
                persist {
                    userPreferences.updateFavoriteTags { tags ->
                        addFavoriteTagToList(
                            tags,
                            FavoriteTag(
                                name = name,
                                actionType = FeedActionType.AdvancedSearch.storageValue,
                            ),
                        )
                    }
                }
            }
        }
    }

    private inline fun <T> toggleFilterOption(
        isGlobal: Boolean,
        value: T,
        crossinline removeLocal: FeedCriteria.(T) -> FeedCriteria,
        crossinline toggleLocal: FeedCriteria.(T) -> FeedCriteria,
        crossinline toggleGlobal: suspend () -> Unit,
    ) {
        if (isGlobal) {
            query.update { current ->
                val updated = current.criteria.removeLocal(value)
                if (updated === current.criteria) current else current.copy(criteria = updated)
            }
            persist { toggleGlobal() }
        } else {
            query.update { it.copy(criteria = it.criteria.toggleLocal(value)) }
        }
    }

    private inline fun <T> setGlobalFilterEnabled(
        enabled: Boolean,
        crossinline drainLocal: FeedCriteria.() -> Pair<FeedCriteria, Set<T>>,
        crossinline enableGlobal: suspend (Set<T>) -> Unit,
        crossinline disableGlobal: suspend () -> Unit,
    ) {
        if (enabled) {
            var local = emptySet<T>()
            query.update { current ->
                val (nextCriteria, drained) = current.criteria.drainLocal()
                local = drained
                if (drained.isEmpty()) current else current.copy(criteria = nextCriteria)
            }
            persist { enableGlobal(local) }
        } else {
            persist { disableGlobal() }
        }
    }

    private fun persist(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    @AssistedFactory
    interface Factory {
        fun create(action: DiscoveryAction): FeedViewModel
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
