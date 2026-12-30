package com.personal.apptruyen.ui.auth

import androidx.lifecycle.SavedStateHandle
import com.personal.apptruyen.data.model.SessionVerifyResult
import com.personal.apptruyen.data.model.SourceAuthConfig
import com.personal.apptruyen.data.repository.ISourceAuthRepository
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceLoginViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var authRepository: ISourceAuthRepository
    private lateinit var authStateFlow: MutableStateFlow<Boolean>

    private val wikidichConfig =
        SourceAuthConfig(
            sourceId = "wikidich",
            sourceName = "Wikidich",
            loginUrl = "https://wikicv.org/auth/dth",
            successRedirectPrefix = "https://wikicv.org",
            targetDomain = "wikicv.org",
            sessionCookieName = "express.sid",
            allowlistHosts = listOf("wikicv.org"),
            loginInstructions = "Đăng nhập Wikidich",
        )

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(dispatcher)
        authRepository = mockk(relaxed = true)
        authStateFlow = MutableStateFlow(false)
        every { authRepository.getConfig("wikidich") } returns wikidichConfig
        every { authRepository.isLoggedIn("wikidich") } returns false
        every { authRepository.getAuthState("wikidich") } returns authStateFlow
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): SourceLoginViewModel =
        SourceLoginViewModel(
            authRepository = authRepository,
            savedStateHandle = SavedStateHandle(mapOf("sourceId" to "wikidich")),
        )

    @Test
    fun `pasteErrorMessage stays isolated from errorMessage and clearMessages`() =
        runTest {
            coEvery { authRepository.importCookies("wikidich", "bad") } returns
                SessionVerifyResult.InvalidCookie("Cookie không hợp lệ")

            val vm = createViewModel()
            vm.onShowPasteDialog()
            vm.onPasteCookie("bad")
            advanceUntilIdle()

            assertEquals("Cookie không hợp lệ", vm.uiState.value.pasteErrorMessage)
            assertNull(vm.uiState.value.errorMessage)
            assertFalse(vm.uiState.value.isVerifyingPaste)

            // Calling clearMessages (triggered by Screen Snackbar effect) must NOT wipe dialog inline error
            vm.clearMessages()
            assertEquals("Cookie không hợp lệ", vm.uiState.value.pasteErrorMessage)

            // Dismissing clears pasteErrorMessage
            vm.onDismissPasteDialog()
            assertNull(vm.uiState.value.pasteErrorMessage)
            assertFalse(vm.uiState.value.showPasteDialog)
        }

    @Test
    fun `onPasteCookie success closes dialog and updates logged-in state`() =
        runTest {
            coEvery { authRepository.importCookies("wikidich", "express.sid=valid") } returns
                SessionVerifyResult.Success

            val vm = createViewModel()
            vm.onShowPasteDialog()
            vm.onPasteCookie("express.sid=valid")
            advanceUntilIdle()

            assertFalse(vm.uiState.value.showPasteDialog)
            assertTrue(vm.uiState.value.isLoggedIn)
            assertNull(vm.uiState.value.pasteErrorMessage)
            assertEquals("Dán cookie và xác thực thành công!", vm.uiState.value.successMessage)
        }

    @Test
    fun `onLoginDetected verifies session and sets snackbar error on failure`() =
        runTest {
            coEvery { authRepository.verifySessionOnline("wikidich") } returns
                SessionVerifyResult.NetworkError("Không có mạng")

            val vm = createViewModel()
            vm.onLoginDetected()
            advanceUntilIdle()

            assertFalse(vm.uiState.value.isLoading)
            assertEquals("Không có mạng", vm.uiState.value.errorMessage)
            assertNull(vm.uiState.value.pasteErrorMessage)
        }

    @Test
    fun `logout clears logged-in state and emits Vietnamese message`() =
        runTest {
            coEvery { authRepository.logout("wikidich") } just Runs
            every { authRepository.isLoggedIn("wikidich") } returns true
            authStateFlow.value = true

            val vm = createViewModel()
            vm.logout()
            advanceUntilIdle()

            coVerify(exactly = 1) { authRepository.logout("wikidich") }
            assertFalse(vm.uiState.value.isLoggedIn)
            assertEquals("Đã đăng xuất khỏi nguồn truyện", vm.uiState.value.successMessage)
        }
}
