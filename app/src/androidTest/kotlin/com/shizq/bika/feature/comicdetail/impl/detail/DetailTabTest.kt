package com.shizq.bika.feature.comicdetail.impl.detail

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.shizq.bika.core.data.model.ComicDetail
import com.shizq.bika.core.data.model.RecommendedComic
import com.shizq.bika.core.designsystem.theme.BikaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DetailTabTest {

    @get:Rule
    val composeRule = createComposeRule()

    // 被测进程是真实的 BikaApplication，图片请求走的是线上那个 Coil ImageLoader：
    // 一旦填 http(s) 地址就会真的访问图床，测试结果随之取决于外网是否可达。
    // 所以封面一律指向随调试包打包的本地素材：file:///android_asset 由 Coil 的 Asset 抓取器在本地解析，
    // DomainFallbackInterceptor 只接管图床域名，遇到非 http 地址直接放行。
    // 详情页用的是不带重试的 AsyncImage，即使素材缺失也只是一次性失败，不会留下让 Compose 无法空闲的重试任务。
    private val localCover = "file:///android_asset/static/feed_sample.png"

    private val detail = ComicDetail(
        id = "comic-1",
        title = "测试漫画",
        author = "测试作者",
        chineseTeam = "测试汉化组",
        uploaderId = "uploader-1",
        cover = localCover,
        description = "这是一段测试简介",
        categories = listOf("分类甲"),
        tags = listOf("标签甲", "标签乙", "标签丙"),
    )

    private val recommendations = listOf(
        RecommendedComic("rec-1", "推荐漫画一", localCover, "作者A"),
        RecommendedComic("rec-2", "推荐漫画二", localCover, "作者B"),
        RecommendedComic(
            "rec-3",
            "这是一个非常非常长的推荐漫画标题用来验证名称是否会被截断显示",
            localCover,
            "作者C",
        ),
    )

    private val recommendationRow =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
            hasAnyAncestor(hasTestTag(DETAIL_LIST_TAG))

    @Test
    fun `猜你喜欢逐一展示推荐漫画的标题`() {
        setDetailTab()

        recommendations.forEach { comic ->
            scrollToRecommendation(comic.title)
            // 卡片的点击语义会把标题合并进卡片节点，查未合并的树才能断言标题文字本身可见
            composeRule.onNodeWithText(comic.title, useUnmergedTree = true).assertIsDisplayed()
        }
    }

    @Test
    fun `无障碍点击推荐卡片回报对应漫画的标识`() {
        val clicked = mutableListOf<String>()
        setDetailTab(onRecommendedComicClick = clicked::add)

        recommendations.forEach { comic ->
            scrollToRecommendation(comic.title)
            // 读屏等无障碍服务不产生触摸事件，而是直接调用卡片暴露的点击语义动作；
            // performClick 实际注入的是触摸手势，覆盖不到这条路径
            composeRule.onNodeWithText(comic.title)
                .performSemanticsAction(SemanticsActions.OnClick)
        }

        composeRule.runOnIdle {
            assertEquals(recommendations.map { it.id }, clicked)
        }
    }

    @Test
    fun `触摸推荐卡片封面回报对应漫画的标识`() {
        val clicked = mutableListOf<String>()
        setDetailTab(onRecommendedComicClick = clicked::add)

        recommendations.forEach { comic ->
            scrollToRecommendation(comic.title)
            // 用户点的多半是封面而不是标题：手势落在图片上，必须穿过图片命中外层卡片的点击区域。
            // 未合并的树里只有封面图片自身带这条内容描述
            composeRule.onNode(hasContentDescription(comic.title), useUnmergedTree = true)
                .performTouchInput { click() }
        }

        composeRule.runOnIdle {
            assertEquals(recommendations.map { it.id }, clicked)
        }
    }

    /**
     * 推荐区排在纵向懒加载列表靠后的位置，卡片又放在横向懒加载列表里：
     * 两层都只组合视口内的条目，不逐层滚动的话目标节点在语义树里根本不存在。
     */
    private fun scrollToRecommendation(title: String) {
        composeRule.onNodeWithTag(DETAIL_LIST_TAG).performScrollToNode(recommendationRow)
        composeRule.onNode(recommendationRow).performScrollToNode(hasText(title))
    }

    private fun setDetailTab(onRecommendedComicClick: (String) -> Unit = {}) {
        composeRule.setContent {
            BikaTheme(dynamicColor = false) {
                DetailTab(
                    detail = detail,
                    recommendations = recommendations,
                    onRecommendedComicClick = onRecommendedComicClick,
                    onTranslateClick = {},
                    onAuthorClick = {},
                    onUploaderClick = { _, _ -> },
                    navigationToTagBlock = {},
                    // DetailTab 把 modifier 交给最外层的纵向列表，借它标记滚动容器即可定位，无需给生产代码加标签
                    modifier = Modifier.testTag(DETAIL_LIST_TAG),
                )
            }
        }
    }

    private companion object {
        const val DETAIL_LIST_TAG = "detail-list"
    }
}
