package com.credenceid.sample.common

import android.content.Context
import com.credenceid.sample.R
import com.credenceid.tap2idSdk.api.InitSdkResultListener
import com.credenceid.tap2idSdk.api.Tap2iDSdk
import com.credenceid.tap2idSdk.api.models.LicenseKeyVerificationResult
import com.credenceid.tap2idSdk.api.models.LicenseStatus
import com.credenceid.tap2idSdk.api.models.SdkConfig
import com.credenceid.tap2idSdk.api.models.SdkInitializationResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.amshove.kluent.shouldBeEqualTo
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers [SharedViewModel.initializeSdk].
 *
 * @implNote [Tap2iDSdk] is a Kotlin `object`, so it is replaced with [mockkObject].
 * `viewModelScope` runs on an [UnconfinedTestDispatcher], so each call completes inline.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SharedViewModelInitTest {

    private lateinit var viewModel: SharedViewModel
    private lateinit var context: Context
    private val config = slot<SdkConfig>()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(Tap2iDSdk)
        context = mockk(relaxed = true)
        viewModel = SharedViewModel()
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun sdkAnswers(response: InitSdkResultListener.() -> Unit) {
        val listener = slot<InitSdkResultListener>()
        coEvery { Tap2iDSdk.initSdk(capture(config), capture(listener)) } answers {
            listener.captured.response()
        }
    }

    private fun licence(status: LicenseStatus, isValid: Boolean, profileName: String? = "Profile") =
        SdkInitializationResult(
            LicenseKeyVerificationResult(
                isValid = isValid,
                expiryDate = 1_800_000_000_000L,
                profileName = profileName,
                licenseStatus = status,
            )
        )

    @Test
    fun `reports the status and profile of a usable licence`() {
        // Arrange
        sdkAnswers { onInitializationSuccess(licence(LicenseStatus.ACTIVE, isValid = true)) }
        var outcome: SdkInitOutcome? = null

        // Act
        viewModel.initializeSdk(" $VALID_KEY ", context) { outcome = it }

        // Assert
        val summary = (outcome as SdkInitOutcome.Success).licence
        summary.statusLabelRes shouldBeEqualTo R.string.licence_status_active
        summary.statusColourRes shouldBeEqualTo R.color.licence_status_ok
        summary.profileName shouldBeEqualTo "Profile"
        summary.isUsable shouldBeEqualTo true
        config.captured.apiKey shouldBeEqualTo VALID_KEY
    }

    @Test
    fun `reports an unusable licence by its status and not as a failure`() {
        // Arrange
        sdkAnswers {
            onInitializationSuccess(licence(LicenseStatus.ARCHIVED, isValid = false, profileName = null))
        }
        var outcome: SdkInitOutcome? = null

        // Act
        viewModel.initializeSdk(VALID_KEY, context) { outcome = it }

        // Assert
        val summary = (outcome as SdkInitOutcome.Success).licence
        summary.statusLabelRes shouldBeEqualTo R.string.licence_status_archived
        summary.profileName shouldBeEqualTo ""
        summary.isUsable shouldBeEqualTo false
    }

    @Test
    fun `passes on the SDK's own message when initialisation fails`() {
        // Arrange
        sdkAnswers { onInitializationFailure(Error("no network")) }
        var outcome: SdkInitOutcome? = null

        // Act
        viewModel.initializeSdk(VALID_KEY, context) { outcome = it }

        // Assert
        outcome shouldBeEqualTo SdkInitOutcome.Failure(R.string.sdk_init_failed, "no network")
    }

    @Test
    fun `rejects a key of the wrong length without calling the SDK`() {
        // Arrange
        var outcome: SdkInitOutcome? = null

        // Act
        viewModel.initializeSdk("too short", context) { outcome = it }

        // Assert
        outcome shouldBeEqualTo SdkInitOutcome.Failure(R.string.license_key_invalid)
        coVerify(exactly = 0) { Tap2iDSdk.initSdk(any(), any()) }
    }

    private companion object {
        const val VALID_KEY = "1234567890123456789012345678901234"
    }
}
