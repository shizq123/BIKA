package com.shizq.bika.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shizq.bika.core.data.repository.AuthFailure
import com.shizq.bika.core.data.repository.AuthFailureKind

@Immutable
data class AuthErrorUiModel(
    val title: String,
    val description: String,
    val technicalDetail: String? = null,
    val suggestNetworkSettings: Boolean = false,
)

fun AuthFailure.toUiModel(isLogin: Boolean): AuthErrorUiModel {
    val detail = buildTechnicalDetail()
    return when (kind) {
        AuthFailureKind.EMPTY_CREDENTIALS -> AuthErrorUiModel(
            title = "请填写账号与密码",
            description = "请输入用户名/邮箱和密码后再试。",
        )

        AuthFailureKind.INVALID_CREDENTIALS -> AuthErrorUiModel(
            title = "用户名或密码错误",
            description = "请核对账号与密码（新注册账号请填写用户名而非邮箱，密码区分大小写）。",
        )

        AuthFailureKind.USERNAME_EXISTS -> AuthErrorUiModel(
            title = "该用户名已被注册",
            description = "请返回「基本信息」更换其他纯字母数字用户名。",
            technicalDetail = detail,
        )

        AuthFailureKind.NICKNAME_EXISTS -> AuthErrorUiModel(
            title = "该昵称已被占用",
            description = "请返回「基本信息」更换其他昵称后重试。",
            technicalDetail = detail,
        )

        AuthFailureKind.RATE_LIMITED -> AuthErrorUiModel(
            title = "请求过于频繁",
            description = "操作触发了服务器限流，请稍等片刻或切换网络后再试。",
            technicalDetail = detail,
        )

        AuthFailureKind.SERVER_ERROR -> AuthErrorUiModel(
            title = "服务器暂时异常",
            description = "官方接口当前响应异常，请稍后重试或尝试切换直连线路。",
            technicalDetail = detail,
            suggestNetworkSettings = true,
        )

        AuthFailureKind.VALIDATION_REJECTED -> {
            val mappedDescription = mapKnownBusinessRejection(
                isLogin = isLogin,
                errorCode = serverErrorCode,
                rawMessage = rawMessage,
            )
            AuthErrorUiModel(
                title = if (isLogin) "登录未能完成" else "注册未能完成",
                description = mappedDescription,
                technicalDetail = detail,
            )
        }

        AuthFailureKind.NETWORK_DNS -> AuthErrorUiModel(
            title = "无法解析服务器域名",
            description = "当前网络 DNS 解析失败，请检查网络连接、代理设置或切换直连线路。",
            technicalDetail = detail,
            suggestNetworkSettings = true,
        )

        AuthFailureKind.NETWORK_TIMEOUT -> AuthErrorUiModel(
            title = "连接服务器超时",
            description = "当前网络或直连 IP 响应超时，请稍后重试或切换低延迟线路。",
            technicalDetail = detail,
            suggestNetworkSettings = true,
        )

        AuthFailureKind.NETWORK_SSL -> AuthErrorUiModel(
            title = "安全连接（TLS）失败",
            description = "与服务器的加密连接握手失败，请检查代理/系统时间或切换直连线路。",
            technicalDetail = detail,
            suggestNetworkSettings = true,
        )

        AuthFailureKind.NETWORK_UNAVAILABLE -> AuthErrorUiModel(
            title = "无法连接到服务器",
            description = "当前网络环境可能无法访问官方接口，请更换网络、关闭或切换代理，或尝试切换直连线路。",
            technicalDetail = detail,
            suggestNetworkSettings = true,
        )

        AuthFailureKind.INVALID_RESPONSE -> AuthErrorUiModel(
            title = "服务器返回异常内容",
            description = "响应格式无法解析（可能被当前网络或网关拦截），请检查网络或切换直连线路后重试。",
            technicalDetail = detail,
            suggestNetworkSettings = true,
        )

        AuthFailureKind.UNKNOWN -> AuthErrorUiModel(
            title = if (isLogin) "登录失败" else "注册失败",
            description = "发生未知错误，请稍后重试；若持续失败可参考下方详情排查。",
            technicalDetail = detail,
        )
    }
}

private fun mapKnownBusinessRejection(
    isLogin: Boolean,
    errorCode: String?,
    rawMessage: String?,
): String {
    val normalizedMsg = rawMessage?.trim()?.lowercase().orEmpty()
    return when {
        errorCode == "1000" || normalizedMsg == "accept header is required" ->
            "请求参数校验失败，请重试或更新客户端。"

        errorCode == "1002" || normalizedMsg.contains("avatar") ->
            "头像数据校验未通过。"

        errorCode == "1007" || normalizedMsg == "not found" ->
            "未找到对应的账号或服务接口。"

        !isLogin && normalizedMsg.contains("birthday") ->
            "生日不符合要求，请确认已年满 18 周岁。"

        !isLogin && (normalizedMsg.contains("email") || normalizedMsg.contains("name")) ->
            "用户名或昵称格式不合要求或已被使用，请检查「基本信息」后重试。"

        !rawMessage.isNullOrBlank() ->
            if (isLogin) "服务器拒绝了登录请求：$rawMessage" else "服务器拒绝了注册请求：$rawMessage"

        else ->
            if (isLogin) "登录请求被服务器拒绝，请检查账号信息后重试。"
            else "注册信息未通过服务器校验，请检查后重试。"
    }
}

private fun AuthFailure.buildTechnicalDetail(): String? {
    val parts = buildList {
        httpOrApiCode?.let { add("HTTP/Code $it") }
        serverErrorCode?.takeIf { it.isNotBlank() }?.let { add("error $it") }
        exceptionName?.takeIf { it.isNotBlank() }?.let { add(it) }
        rawMessage?.trim()?.takeIf { it.isNotBlank() }?.let { msg ->
            add(if (msg.length > 140) msg.take(140) + "…" else msg)
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
fun AuthErrorBanner(
    error: AuthErrorUiModel,
    modifier: Modifier = Modifier,
    onOpenDnsSettings: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = error.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭错误提示",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = error.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )

            error.technicalDetail?.let { detail ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "详情：$detail",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (error.suggestNetworkSettings && onOpenDnsSettings != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = onOpenDnsSettings,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NetworkCheck,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "切换直连线路",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}
