package com.shizq.bika.ui.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FeedScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyPagingData_showsEmptyState() {
        setFeed()

        composeRule.onNodeWithTag(FeedTestTags.Empty).assertIsDisplayed()
    }

    @Test
    fun backButton_navigatesBack() {
        val destinations = mutableListOf<FeedDestination>()
        setFeed(onNavigate = destinations::add)

        composeRule.onNodeWithTag(FeedTestTags.Back).performClick()

        assertEquals(listOf(FeedDestination.Back), destinations)
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    private fun setFeed(
        state: FeedUiState = stateWithContent(),
        onAction: (FeedAction) -> Unit = {},
        onNavigate: (FeedDestination) -> Unit = {},
    ) {
        composeRule.setContent {
            // 不带加载状态的 PagingData.empty() 不会更新 loadState，refresh 会一直停在初始的 Loading：
            // 页面据此展示加载占位，其中无限旋转的进度条让 Compose 永远无法空闲。
            // 这里要表达的是「加载已结束且一条数据都没有」，所以显式给出已完成的加载状态。
            val comics = flowOf(
                PagingData.empty<com.shizq.bika.core.model.ComicSummary>(
                    sourceLoadStates = LoadStates(
                        refresh = LoadState.NotLoading(endOfPaginationReached = false),
                        prepend = LoadState.NotLoading(endOfPaginationReached = true),
                        append = LoadState.NotLoading(endOfPaginationReached = true),
                    ),
                ),
            ).collectAsLazyPagingItems()
            MaterialTheme {
                // 列表项封面参与共享元素转场，两个作用域都必须真实存在。
                // 这里没有导航宿主的 AnimatedContent，用恒可见的 AnimatedVisibility 提供等价作用域，
                // 既不触发进出场动画，也不会让 Compose 迟迟无法空闲。
                SharedTransitionLayout {
                    val sharedTransitionScope = this
                    AnimatedVisibility(visible = true) {
                        FeedScreen(
                            title = "测试列表",
                            state = state,
                            comics = comics,
                            currentTag = null,
                            onAction = onAction,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = this,
                            onNavigate = onNavigate,
                        )
                    }
                }
            }
        }
    }

    private fun stateWithContent(): FeedUiState = FeedUiState(
        data = FeedData(),
        preferencesReady = true,
    )
}
