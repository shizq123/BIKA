@file:OptIn(ExperimentalCoroutinesApi::class)

package com.shizq.bika.feature.comicdetail.impl.statemachine

import android.util.Log
import com.freeletics.flowredux2.FlowReduxStateMachineFactory
import com.freeletics.flowredux2.initializeWith
import com.shizq.bika.core.coroutine.runCatchingApi
import com.shizq.bika.core.data.repository.ComicsRepository
import com.shizq.bika.core.data.repository.ReadingHistoryRepository
import com.shizq.bika.feature.comicdetail.impl.UnitedDetailsAction
import com.shizq.bika.feature.comicdetail.impl.UnitedDetailsUiState
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class UnitedDetailsStateMachine @AssistedInject constructor(
    private val comics: ComicsRepository,
    private val readingHistory: ReadingHistoryRepository,
    // 原名 id：与"评论 id"在状态机和 ViewModel 里同名同类型，传错编译器不拦
    @Assisted private val comicId: String,
) : FlowReduxStateMachineFactory<UnitedDetailsUiState, UnitedDetailsAction>() {

    init {
        initializeWith { UnitedDetailsUiState.Initialize }
        spec {
            inState<UnitedDetailsUiState.Initialize> {
                onEnter {
                    runCatchingApi {
                        coroutineScope {
                            val detailDeferred =
                                async { comics.getComicDetail(comicId) }
                            val recommendationsDeferred = async {
                                comics.getRecommendations(comicId)
                            }
                            detailDeferred.await() to recommendationsDeferred.await()
                        }
                    }.fold(
                        onSuccess = { (detail, recommendations) ->
                            // 历史写入放在这里而不是 Content.onEnterEffect：
                            // 后者在每次 mutate（点赞/收藏/展开回复）后是否重新触发，
                            // 取决于 flowredux2 的 re-entry 语义。加载成功恰好发生一次，
                            // 语义明确且与原先的意图等价。
                            readingHistory.recordVisit(comicId, detail)
                            Log.d(
                                TAG,
                                "Upsert history for '${detail.title}' with full comic details."
                            )
                            override {
                                UnitedDetailsUiState.Content(
                                    id = comicId,
                                    detail = detail,
                                    recommendations = recommendations
                                )
                            }
                        },
                        onFailure = { override { UnitedDetailsUiState.Error(it) } }
                    )
                }
            }

            inState<UnitedDetailsUiState.Content> {
                on<UnitedDetailsAction.ToggleLike> {
                    val currentDetail = snapshot.detail

                    runCatchingApi { comics.toggleLike(snapshot.id) }.fold(
                        onSuccess = { toggled ->
                            // null：服务端返回了无法识别的动作，保持原状态
                            val isLiked = toggled ?: currentDetail.isLiked
                            mutate {
                                copy(detail = currentDetail.copy(isLiked = isLiked))
                            }
                        },
                        onFailure = { e ->
                            Log.e(TAG, "ToggleLike: ", e)
                            noChange()
                        }
                    )
                }
                on<UnitedDetailsAction.ToggleFavorite> {
                    val currentDetail = snapshot.detail

                    runCatchingApi { comics.toggleFavourite(snapshot.id) }.fold(
                        onSuccess = { toggled ->
                            val isFavourited = toggled ?: currentDetail.isFavourited
                            readingHistory.setFavourited(snapshot.id, isFavourited)
                            Log.d(
                                TAG,
                                "Sync isFavourited for '${snapshot.id}' to local database: $isFavourited"
                            )
                            mutate {
                                copy(detail = currentDetail.copy(isFavourited = isFavourited))
                            }
                        },
                        onFailure = { e ->
                            Log.e(TAG, "ToggleFavorite: ", e)
                            noChange()
                        }
                    )
                }
            }

            inState<UnitedDetailsUiState.Error> {
                on<UnitedDetailsAction.Retry> {
                    override { UnitedDetailsUiState.Initialize }
                }
            }
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(comicId: String): UnitedDetailsStateMachine
    }

    private companion object {
        private const val TAG = "UnitedDetailsStateMachine"
    }
}
