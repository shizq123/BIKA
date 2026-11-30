package com.shizq.bika.ui.leaderboard

import androidx.compose.foundation.lazy.LazyListState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shizq.bika.core.coroutine.FlowRestarter
import com.shizq.bika.core.coroutine.restartable
import com.shizq.bika.core.data.model.ComicLocalStatus
import com.shizq.bika.core.data.model.User
import com.shizq.bika.core.data.repository.ComicsRepository
import com.shizq.bika.core.data.repository.LeaderboardPeriod
import com.shizq.bika.core.data.repository.ReadingHistoryRepository
import com.shizq.bika.core.data.repository.UserPreferencesRepository
import com.shizq.bika.core.domain.filter.ComicFilterPolicy
import com.shizq.bika.core.domain.filter.FeedCriteria
import com.shizq.bika.core.domain.filter.GlobalContentPolicy
import com.shizq.bika.core.domain.filter.compileFilterPolicy
import com.shizq.bika.core.model.ComicSummary
import com.shizq.bika.core.result.Result
import com.shizq.bika.core.result.asResult
import com.shizq.bika.util.injectLocalStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class LeaderboardViewModel @Inject constructor(
    private val comics: ComicsRepository,
    readingHistory: ReadingHistoryRepository,
    userPreferences: UserPreferencesRepository,
) : ViewModel() {
    private val leaderboardRestarter = FlowRestarter()

    val scrollStates = List(4) { LazyListState() }

    /**
     * 网络数据：一次性加载（排行榜数据本身不需要轮询）。
     *
     * Lazily：排行榜由 ViewModelStoreNavEntryDecorator 管理生命周期，进入详情页
     * 超过 5 秒再返回时不能重建这条流，否则会重新拉取四个榜单。
     */
    private val leaderboards: StateFlow<Result<AllLeaderboards>> = combine(
        leaderboardFlow(LeaderboardPeriod.Day),
        leaderboardFlow(LeaderboardPeriod.Week),
        leaderboardFlow(LeaderboardPeriod.Month),
        flow { emit(comics.getKnightLeaderboard()) },
    ) { daily, weekly, monthly, knights ->
        AllLeaderboards(
            dailyComics = daily,
            weeklyComics = weekly,
            monthlyComics = monthly,
            knightUsers = knights,
        )
    }
        .asResult()
        .restartable(leaderboardRestarter)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = Result.Loading,
        )

    /**
     * 全局内容规则（屏蔽主题、屏蔽标签），与 Feed 共用同一套匹配实现。
     * 排行榜沿用既有行为，不应用全局「阅读状态」筛选。
     */
    private val contentPolicy: Flow<ComicFilterPolicy> = userPreferences.userData
        .map { prefs ->
            compileFilterPolicy(
                local = FeedCriteria(),
                global = GlobalContentPolicy(
                    blockedTopicsEnabled = prefs.filter.globalTopicBlockEnabled,
                    blockedTopics = prefs.filter.globalBlockedTopics.toSet(),
                    blockedTags = prefs.filter.blockedTags,
                ),
            )
        }
        .distinctUntilChanged()

    /**
     * 本地状态与内容规则在这一层叠加到网络结果上。这一层用 WhileSubscribed：
     * 页面压在回退栈里时停掉数据库与偏好订阅；已算出的状态会保留，返回时不会闪回加载态，
     * 网络结果则由上面常驻的 [leaderboards] 持有，不会重新请求。
     *
     * 本地状态映射不含页码，阅读器翻页时的进度写入不会让它发射新值。
     */
    val leaderboardUiState: StateFlow<LeaderboardUiState> = combine(
        leaderboards,
        readingHistory.comicLocalStatuses,
        contentPolicy,
    ) { result, statuses, policy ->
        when (result) {
            is Result.Error -> LeaderboardUiState.Error(
                result.exception.message ?: "Unknown Error",
            )

            Result.Loading -> LeaderboardUiState.Loading
            is Result.Success -> {
                val allData = result.data
                LeaderboardUiState.Success(
                    dailyList = allData.dailyComics.localized(statuses, policy),
                    weeklyList = allData.weeklyComics.localized(statuses, policy),
                    monthlyList = allData.monthlyComics.localized(statuses, policy),
                    knightList = allData.knightUsers,
                )
            }
        }
    }
        .catch { emit(LeaderboardUiState.Error(it.message ?: "Unknown Error")) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = LeaderboardUiState.Loading,
        )

    fun refresh() {
        leaderboardRestarter.restart()
    }

    private fun List<ComicSummary>.localized(
        statuses: Map<String, ComicLocalStatus>,
        policy: ComicFilterPolicy,
    ): List<ComicSummary> {
        val injected = injectLocalStatus(statuses)
        return if (policy.isEmpty) injected else injected.filter(policy::matches)
    }

    // 这里只发射原始网络数据，本地状态由上层 combine 注入
    private fun leaderboardFlow(period: LeaderboardPeriod) = flow { emit(comics.getLeaderboard(period)) }

    private data class AllLeaderboards(
        val dailyComics: List<ComicSummary>,
        val weeklyComics: List<ComicSummary>,
        val monthlyComics: List<ComicSummary>,
        val knightUsers: List<User>,
    )
}

sealed interface LeaderboardUiState {
    data class Success(
        val dailyList: List<ComicSummary>,
        val weeklyList: List<ComicSummary>,
        val monthlyList: List<ComicSummary>,
        val knightList: List<User>
    ) : LeaderboardUiState

    data class Error(val message: String) : LeaderboardUiState
    data object Loading : LeaderboardUiState
}
