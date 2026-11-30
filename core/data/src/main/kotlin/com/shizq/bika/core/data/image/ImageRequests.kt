package com.shizq.bika.core.data.image

import coil3.request.ImageRequest
import com.shizq.bika.core.network.plugin.preloadRequest

/**
 * 把图片请求标记为后台预加载。
 *
 * 图片域名降级逻辑会据此放宽首包等待、改用串行降级，避免预加载在弱网下发出成倍的冗余请求。
 * 展现层通过这里打标记，不需要依赖网络模块。
 */
fun ImageRequest.Builder.asBackgroundPreload(): ImageRequest.Builder = preloadRequest()
