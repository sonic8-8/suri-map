package com.surimap.feature.incidents

import com.surimap.feature.incidents.ui.SignedInAccountUiModel
import com.surimap.testing.fakeIdToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 사건 선택 화면의 계정 버튼과 시트에 ID token의 claim 값이 어떻게 보이는지 확인한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SignedInAccountTest {
    @Test
    fun normalClaimsShowFirstLetterOfPersonNameAndOrganization() {
        val account = SignedInAccountUiModel.fromIdToken(
            idToken(
                PERSON_NAME to "홍길동",
                DISPLAY_NAME to "광산지구대 경사 홍길동",
                ORGANIZATION_NAME to "광산지구대"
            )
        )

        assertEquals("홍", account.buttonInitial)
        assertEquals("홍길동", account.name)
        assertEquals("광산지구대", account.organizationName)
    }

    @Test
    fun blankPersonNameFallsBackToDisplayNameAndShowsPersonIcon() {
        val account = SignedInAccountUiModel.fromIdToken(
            idToken(
                PERSON_NAME to "  ",
                DISPLAY_NAME to "광산지구대 경사 홍길동",
                ORGANIZATION_NAME to " "
            )
        )

        assertNull(account.buttonInitial)
        assertEquals("광산지구대 경사 홍길동", account.name)
        assertNull(account.organizationName)
    }

    @Test
    fun blankPersonNameAndDisplayNameShowSignedInUser() {
        val account = SignedInAccountUiModel.fromIdToken(
            idToken(
                PERSON_NAME to "",
                DISPLAY_NAME to " ",
                ORGANIZATION_NAME to ""
            )
        )

        assertNull(account.buttonInitial)
        assertEquals("로그인한 사용자", account.name)
        assertNull(account.organizationName)
    }

    @Test
    fun missingClaimsShowPersonIconAndSignedInUserWithoutOrganization() {
        val account = SignedInAccountUiModel.fromIdToken(idToken())

        assertNull(account.buttonInitial)
        assertEquals("로그인한 사용자", account.name)
        assertNull(account.organizationName)
    }

    @Test
    fun missingPersonNameDoesNotUseDisplayNameForButton() {
        val account = SignedInAccountUiModel.fromIdToken(
            idToken(
                DISPLAY_NAME to "광산지구대 경사 홍길동",
                ORGANIZATION_NAME to "광산지구대"
            )
        )

        assertNull(account.buttonInitial)
        assertEquals("광산지구대 경사 홍길동", account.name)
        assertEquals("광산지구대", account.organizationName)
    }

    @Test
    fun missingIdTokenShowsSignedInUser() {
        val account = SignedInAccountUiModel.fromIdToken(null)

        assertNull(account.buttonInitial)
        assertEquals("로그인한 사용자", account.name)
        assertNull(account.organizationName)
    }

    private fun idToken(vararg claims: Pair<String, String>): String =
        fakeIdToken(accountId = "account-a", issuedAtEpochMs = 1_779_000_000_000L, overrides = claims.toMap())

    private companion object {
        const val PERSON_NAME = "personName"
        const val DISPLAY_NAME = "displayName"
        const val ORGANIZATION_NAME = "organizationName"
    }
}
