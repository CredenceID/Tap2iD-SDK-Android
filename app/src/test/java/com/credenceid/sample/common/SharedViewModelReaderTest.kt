package com.credenceid.sample.common

import android.content.Context
import com.credenceid.sample.R
import com.credenceid.sample.domain.model.ReaderChoice
import com.credenceid.tap2idSdk.api.InitSdkResultListener
import com.credenceid.tap2idSdk.api.Tap2iDSdk
import com.credenceid.tap2idSdk.api.models.LicenseKeyVerificationResult
import com.credenceid.tap2idSdk.api.models.SdkConfig
import com.credenceid.tap2idSdk.api.models.SdkInitializationResult
import com.credenceid.tap2idSdk.api.reader.ContactlessReader
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.amshove.kluent.shouldBe
import org.amshove.kluent.shouldBeEqualTo
import org.amshove.kluent.shouldBeFalse
import org.amshove.kluent.shouldBeNull
import org.amshove.kluent.shouldBeTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Covers which contactless reader [SharedViewModel] gives the SDK, and when the choice locks. */
@OptIn(ExperimentalCoroutinesApi::class)
class SharedViewModelReaderTest {

    private lateinit var viewModel: SharedViewModel
    private val usbReader = mockk<ContactlessReader>()
    private val config = slot<SdkConfig>()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(Tap2iDSdk)
        sdkAnswers { onInitializationSuccess(ACTIVE_LICENCE) }
        viewModel = SharedViewModel(createUsbReader = { usbReader })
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

    private fun initialise() = viewModel.initializeSdk(VALID_KEY, mockk<Context>(relaxed = true)) {}

    @Test
    fun `gives the SDK no reader by default, so it uses the phone's NFC`() {
        // Act
        initialise()

        // Assert
        config.captured.contactlessReader.shouldBeNull()
        viewModel.nfcInstructionRes shouldBeEqualTo R.string.nfc_instruction_phone
    }

    @Test
    fun `gives the SDK the USB reader when it is chosen`() {
        // Arrange
        viewModel.chooseReader(ReaderChoice.USB_READER)

        // Act
        initialise()

        // Assert
        config.captured.contactlessReader shouldBe usbReader
        viewModel.nfcInstructionRes shouldBeEqualTo R.string.nfc_instruction_usb_reader
    }

    @Test
    fun `locks the choice once the SDK has taken its reader`() {
        // Arrange
        initialise()

        // Act
        viewModel.chooseReader(ReaderChoice.USB_READER)

        // Assert
        viewModel.isReaderLocked.shouldBeTrue()
        viewModel.readerChoice shouldBeEqualTo ReaderChoice.PHONE_NFC
    }

    @Test
    fun `leaves the choice open after a failed initialisation`() {
        // Arrange
        sdkAnswers { onInitializationFailure(Error("no network")) }
        initialise()

        // Act
        viewModel.chooseReader(ReaderChoice.USB_READER)

        // Assert
        viewModel.isReaderLocked.shouldBeFalse()
        viewModel.readerChoice shouldBeEqualTo ReaderChoice.USB_READER
    }

    private companion object {
        const val VALID_KEY = "1234567890123456789012345678901234"
        val ACTIVE_LICENCE = SdkInitializationResult(
            LicenseKeyVerificationResult(isValid = true, expiryDate = 1_800_000_000_000L)
        )
    }
}
