package com.surimap.feature.incidents.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.surimap.ui.components.PoliBottomSheet
import com.surimap.ui.components.PoliButton
import com.surimap.ui.components.PoliButtonVariant
import com.surimap.ui.components.PoliCard
import com.surimap.ui.navigation.jwtPayload
import com.surimap.ui.theme.PoliBgInput
import com.surimap.ui.theme.PoliBorder
import com.surimap.ui.theme.PoliDimens
import com.surimap.ui.theme.PoliFgMuted
import com.surimap.ui.theme.PoliFgPrimary
import com.surimap.ui.theme.PoliOverlayDim

// 사건 선택 화면의 계정 버튼과 시트에 보이는 값이다. 값은 로그인할 때 받은 ID token의 claim 값이다.
data class SignedInAccountUiModel(
    // null이면 계정 버튼에 사람 모양 아이콘이 보인다.
    val buttonInitial: String?,
    val name: String,
    // null이면 시트에서 소속 줄이 숨겨진다.
    val organizationName: String?
) {
    companion object {
        // displayName은 소속, 계급, 이름을 합친 값이라서 계정 버튼의 첫 글자로 쓰지 않는다. 팀 claim은 쓰지 않는다.
        fun fromIdToken(idToken: String?): SignedInAccountUiModel {
            val claims = idToken.jwtPayload()
            fun claim(name: String): String? = claims?.optString(name)?.trim()?.takeIf(String::isNotEmpty)
            val personName = claim("personName")
            return SignedInAccountUiModel(
                buttonInitial = personName?.let { it.substring(0, it.offsetByCodePoints(0, 1)) },
                name = personName ?: claim("displayName") ?: "로그인한 사용자",
                organizationName = claim("organizationName")
            )
        }
    }
}

// 계정 시트와 로그아웃 확인 대화상자가 열려 있는지를 담는 상태다. 로그아웃은 사용자가 확인을 누를 때만 실행된다.
@Stable
class AccountMenuState(private val onLogout: () -> Unit) {
    var sheetOpen by mutableStateOf(false)
        private set
    var confirmOpen by mutableStateOf(false)
        private set

    fun openSheet() {
        sheetOpen = true
    }

    fun closeSheet() {
        sheetOpen = false
    }

    fun requestLogout() {
        sheetOpen = false
        confirmOpen = true
    }

    fun cancelLogout() {
        confirmOpen = false
    }

    fun confirmLogout() {
        confirmOpen = false
        onLogout()
    }
}

// 확인 대화상자에는 근무 안내와 미전송 기록 안내를 넣지 않는다. 진행 중인 근무와 미전송 기록은 로그아웃해도 그대로 남기 때문이다.
object LogoutConfirmDialogText {
    const val TITLE = "로그아웃할까요?"
    const val DISMISS = "취소"
    const val CONFIRM = "로그아웃"

    fun visibleText(): List<String> = listOf(TITLE, DISMISS, CONFIRM)
}

@Composable
fun AccountButton(account: SignedInAccountUiModel, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = PoliBgInput,
        contentColor = PoliFgPrimary,
        border = BorderStroke(1.dp, PoliBorder),
        modifier =
        Modifier
            .size(PoliDimens.TouchMin)
            .semantics {
                contentDescription = "계정"
                role = Role.Button
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (account.buttonInitial != null) {
                Text(
                    text = account.buttonInitial,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PoliFgPrimary
                )
            } else {
                Icon(imageVector = PersonIcon, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
fun AccountMenuOverlay(account: SignedInAccountUiModel, menu: AccountMenuState) {
    if (menu.sheetOpen) {
        Dialog(
            onDismissRequest = menu::closeSheet,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier =
                Modifier
                    .fillMaxSize()
                    .background(PoliOverlayDim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = menu::closeSheet
                    ),
                contentAlignment = Alignment.BottomCenter
            ) {
                PoliBottomSheet(modifier = Modifier.navigationBarsPadding().padding(PoliDimens.Space3)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(PoliDimens.Space2)
                    ) {
                        Text(text = account.name, style = MaterialTheme.typography.titleMedium, color = PoliFgPrimary)
                        if (account.organizationName != null) {
                            Text(
                                text = account.organizationName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = PoliFgMuted
                            )
                        }
                    }
                    PoliButton(
                        text = "로그아웃",
                        onClick = menu::requestLogout,
                        modifier = Modifier.fillMaxWidth(),
                        variant = PoliButtonVariant.Danger
                    )
                }
            }
        }
    }
    if (menu.confirmOpen) {
        Dialog(onDismissRequest = menu::cancelLogout) {
            PoliCard(strong = true) {
                Column(verticalArrangement = Arrangement.spacedBy(PoliDimens.Space4)) {
                    Text(text = LogoutConfirmDialogText.TITLE, style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PoliDimens.Space3)
                    ) {
                        PoliButton(
                            text = LogoutConfirmDialogText.DISMISS,
                            onClick = menu::cancelLogout,
                            modifier = Modifier.weight(1f),
                            variant = PoliButtonVariant.Secondary
                        )
                        PoliButton(
                            text = LogoutConfirmDialogText.CONFIRM,
                            onClick = menu::confirmLogout,
                            modifier = Modifier.weight(1f),
                            variant = PoliButtonVariant.Danger
                        )
                    }
                }
            }
        }
    }
}

private val PersonIcon: ImageVector =
    ImageVector.Builder(
        name = "SuriPerson",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.NonZero) {
            moveTo(12f, 3f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 12f, 12f)
            arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, 12f, 3f)
            close()
            moveTo(4f, 21f)
            curveTo(4f, 16.6f, 7.6f, 14f, 12f, 14f)
            curveTo(16.4f, 14f, 20f, 16.6f, 20f, 21f)
            close()
        }
    }.build()
