package com.credenceid.sample.common

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.credenceid.sample.BuildConfig
import com.credenceid.sample.R
import com.credenceid.sample.domain.model.LicenceKey
import com.credenceid.sample.domain.model.ReaderChoice
import com.credenceid.sample.reader.UsbCcidReader
import com.credenceid.sample.utils.TAG
import com.credenceid.sample.utils.Utils
import com.credenceid.sample.utils.VerificationReportGenerator
import com.credenceid.tap2idSdk.api.InitSdkResultListener
import com.credenceid.tap2idSdk.api.MdocVerificationListener
import com.credenceid.tap2idSdk.api.Tap2iDSdk
import com.credenceid.tap2idSdk.api.models.EngagementConfig
import com.credenceid.tap2idSdk.api.models.NfcConfig
import com.credenceid.tap2idSdk.api.models.QrConfig
import com.credenceid.tap2idSdk.api.models.SdkConfigBuilder
import com.credenceid.tap2idSdk.api.models.SdkInitializationResult
import com.credenceid.tap2idSdk.api.models.VerificationStage
import com.credenceid.tap2idSdk.api.reader.ContactlessReader
// Updated Import: TrustResult -> TrustStatus
import com.credenceid.tap2idSdk.core.model.PDF417Verdict
import com.credenceid.tap2idSdk.core.model.Pdf417VerificationRequest
import com.credenceid.tap2idSdk.core.model.TrustStatus
import com.credenceid.tap2idSdk.core.model.VerificationResult
import com.credenceid.tap2idSdk.core.model.VerificationStatus
import com.google.gson.GsonBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Shared state for the sample's screens.
 *
 * @param createUsbReader makes the USB reader handed to the SDK when [ReaderChoice.USB_READER] is
 *   chosen; replaced in unit tests, which have no USB.
 * @implNote the default value also gives this class the no-argument constructor that
 * `activityViewModels()` needs.
 */
class SharedViewModel(
    private val createUsbReader: (Context) -> ContactlessReader = { UsbCcidReader(it) },
) : ViewModel() {

    private val gson = GsonBuilder().setPrettyPrinting().create()

    var storedVerificationHtml: String? = null
        private set

    /** The reader the SDK is, or is about to be, initialised with. */
    var readerChoice: ReaderChoice = ReaderChoice.PHONE_NFC
        private set

    /** `true` once the SDK has initialised and so taken its reader; changing it needs a restart. */
    var isReaderLocked: Boolean = false
        private set

    /** What the NFC screen tells the user to do, for the reader in use. */
    @get:StringRes
    val nfcInstructionRes: Int
        get() = when (readerChoice) {
            ReaderChoice.PHONE_NFC -> R.string.nfc_instruction_phone
            ReaderChoice.USB_READER -> R.string.nfc_instruction_usb_reader
        }

    /**
     * Chooses the reader for the next [initializeSdk]. Ignored once [isReaderLocked], so the
     * screens never name a reader the SDK is not using.
     *
     * @param choice the reader picked on the licence screen.
     */
    fun chooseReader(choice: ReaderChoice) {
        if (!isReaderLocked) readerChoice = choice
    }

    /**
     * Initialises the SDK with the licence key the user typed.
     *
     * @param rawLicenceKey exactly what the user typed. It is checked here as well as by the
     *   screen, so an incomplete key never reaches the SDK.
     * @param applicationContext application context, required by the SDK's config builder.
     * @param onOutcome called once with the result, also for a rejected key and an SDK failure, so
     *   the caller can always hide its progress indicator.
     *
     * @implNote the outcome carries resource ids rather than text: resolving them needs a
     * `Context`, and leaving that to the view keeps this class testable on the JVM.
     */
    fun initializeSdk(
        rawLicenceKey: String,
        applicationContext: Context,
        onOutcome: (SdkInitOutcome) -> Unit,
    ) {
        val licenceKey = LicenceKey.parse(rawLicenceKey)
        if (licenceKey == null) {
            onOutcome(SdkInitOutcome.Failure(R.string.license_key_invalid))
            return
        }

        viewModelScope.launch {
            val sdkConfig = SdkConfigBuilder()
                .setApplicationContext(applicationContext)
                .setApiKey(licenceKey.value)
                // All it takes to use your own reader. With null, the SDK uses Android's NFC.
                .setContactlessReader(
                    when (readerChoice) {
                        ReaderChoice.PHONE_NFC -> null
                        ReaderChoice.USB_READER -> createUsbReader(applicationContext)
                    }
                )
                // SDK logs are off by default since 2.2.1; turn them on for debug builds only.
                .setLoggingEnabled(BuildConfig.DEBUG)
                .build()

            Tap2iDSdk.initSdk(sdkConfig, object : InitSdkResultListener {
                override fun onInitializationFailure(error: Error) {
                    Log.e(TAG, "[Error] SDK init failed", error)
                    onOutcome(SdkInitOutcome.Failure(R.string.sdk_init_failed, error.message))
                }

                override fun onInitializationSuccess(result: SdkInitializationResult) {
                    isReaderLocked = true
                    val licence = result.licenseVerificationResult
                    Log.d(TAG, "SDK initialized, licence status=${licence.licenseStatus}")
                    onOutcome(
                        SdkInitOutcome.Success(
                            LicenceSummary(
                                statusLabelRes = LicenceStatuses.labelFor(licence.licenseStatus),
                                statusColourRes = LicenceStatuses.colourFor(licence.licenseStatus),
                                expiryDate = Utils.millisToDateString(licence.expiryDate),
                                profileName = licence.profileName.orEmpty(),
                                isUsable = licence.isValid,
                            )
                        )
                    )
                }
            })
        }
    }

    fun verifyWithQr(qrCodeString: String) = callbackFlow {
        viewModelScope.launch {
            Tap2iDSdk.verifyMdoc(
                engagementConfig = EngagementConfig(qrConfig = QrConfig(qrCodeString)),
                mdocVerificationListener = createVerificationListener(this@callbackFlow)
            )
        }
        try {
            send(VerificationResultCallback.VerificationProcessStarted)
            awaitClose { Log.d(TAG, "callbackFlow for QR closed") }
        } finally {
            Log.d(TAG, "callbackFlow block finished")
        }
    }

    fun verifyWitNfc(activity: Activity) = callbackFlow {
        viewModelScope.launch {
            Tap2iDSdk.verifyMdoc(
                engagementConfig = EngagementConfig(nfcConfig = NfcConfig(activity)),
                mdocVerificationListener = createVerificationListener(this@callbackFlow)
            )
        }
        try {
            send(VerificationResultCallback.VerificationProcessStarted)
            awaitClose { Log.d(TAG, "callbackFlow for NFC closed") }
        } finally {
            Log.d(TAG, "callbackFlow block finished")
        }
    }

    /**
     * Verifies a raw PDF417 (AAMVA driver's-license) barcode through the SDK and emits the same
     * [VerificationResultCallback] events the QR/NFC flows use, so the UI layer stays uniform.
     *
     * Unlike mDoc verification there are no intermediate stages - it's a single suspend call - so
     * this emits [VerificationResultCallback.VerificationProcessStarted] then a terminal
     * [VerificationResultCallback.VerificationCompleted]. The SDK reports its documented failure
     * modes (1000 SDK-not-initialized, 1001 classification-failed, 1002 no-profile) as a result
     * with [PDF417Verdict.ERROR] and a populated `errors` list, which the HTML report renders.
     * Any unexpected throwable (e.g. the native classifier missing on a non-arm64 device) is
     * caught and surfaced as [VerificationResultCallback.StageError] instead of crashing.
     */
    fun verifyPdf417(pdf417Value: String) = callbackFlow {
        send(VerificationResultCallback.VerificationProcessStarted)
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val result = Tap2iDSdk.verifyPdf417(Pdf417VerificationRequest(pdf417Value))
                Log.d(TAG, "PDF417 verdict=${result.verdict} confidence=${result.confidenceLevel} errors=${result.errors.size} warnings=${result.warnings.size}")
                storedVerificationHtml = VerificationReportGenerator.generateHtml(result)
                val hasIssues = result.verdict != PDF417Verdict.REAL || result.errors.isNotEmpty() || result.warnings.isNotEmpty()
                trySend(
                    VerificationResultCallback.VerificationCompleted(
                        message = result.verdict.name,
                        hasValidationErrors = hasIssues
                    )
                )
            } catch (t: Throwable) {
                Log.e(TAG, "[Error] PDF417 verification failed", t)
                trySend(VerificationResultCallback.StageError("Verification Failed: ${t.message ?: "Unknown error"}"))
            }
        }
        try {
            awaitClose { Log.d(TAG, "callbackFlow for PDF417 closed") }
        } finally {
            Log.d(TAG, "callbackFlow block finished")
        }
    }

    fun clearVerificationData() {
        storedVerificationHtml = null
        Log.d(TAG, "Verification data cleared from ViewModel")
    }

    fun getTitle(screen: Screen, context: Context): String {
        return when (screen) {
            Screen.HOME -> "Tap2iD-SDK\nSample\nApp Version : ${BuildConfig.VERSION_NAME}\nSDK Version : ${Tap2iDSdk.getSdkVersion()}\nDeviceID : ${Utils.getAndroidId(context)}\nPackage Name : ${context.packageName}"
            Screen.NFC -> "NFC Engagement"
            Screen.QR -> "QR Engagement"
            Screen.PDF417 -> "PDF417 Engagement"
            Screen.RESULT -> "mDL Data"
            Screen.LICENSE_KEY_VERIFICATION -> "Please enter License Key\nto verify with VwC\n---\nApp Version : ${BuildConfig.VERSION_NAME}\nSDK Version : ${Tap2iDSdk.getSdkVersion()}\nDeviceID : ${Utils.getAndroidId(context)}\nPackage Name : ${context.packageName}"
        }
    }

    private fun createVerificationListener(producer: kotlinx.coroutines.channels.ProducerScope<VerificationResultCallback>) =
        object : MdocVerificationListener {
            override fun onVerificationStageCompleted(stage: VerificationStage) {
                producer.trySend(VerificationResultCallback.StageCompleted("Completed: $stage"))
            }

            override fun onVerificationCompleted(verificationResult: VerificationResult) {
                logResultAsJson(verificationResult)

                viewModelScope.launch(Dispatchers.Default) {
                    storedVerificationHtml = VerificationReportGenerator.generateHtml(verificationResult)
                    producer.trySend(
                        VerificationResultCallback.VerificationCompleted(
                            message = "Success",
                            hasValidationErrors = verificationResult.status == VerificationStatus.FAILURE
                        )
                    )
                }
            }

            override fun onVerificationStageError(stage: VerificationStage, error: Throwable) {
                val errorMessage = "Error Stage: ${stage.name}\nMessage: ${error.message ?: "Unknown"}"
                producer.trySend(VerificationResultCallback.StageError(errorMessage))
            }

            override fun onVerificationStageStarted(stage: VerificationStage) {
                producer.trySend(VerificationResultCallback.StageStarted("Started: $stage"))
            }
        }

    private fun logResultAsJson(result: VerificationResult) {
        try {
            val jsonString = gson.toJson(result)
            if (jsonString.length > 4000) {
                Log.d(TAG, "VerificationResult JSON (Part 1):")
                jsonString.chunked(4000).forEach { Log.d(TAG, it) }
            } else {
                Log.d(TAG, "VerificationResult JSON:\n$jsonString")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to serialize JSON: ${e.message}")
        }
    }
}

enum class Screen {
    HOME, NFC, QR, PDF417, RESULT, LICENSE_KEY_VERIFICATION
}

sealed class VerificationResultCallback {
    object VerificationProcessStarted : VerificationResultCallback()
    data class StageStarted(val message: String) : VerificationResultCallback()
    data class StageCompleted(val message: String) : VerificationResultCallback()
    data class StageError(val message: String) : VerificationResultCallback()
    data class VerificationCompleted(val message: String, val hasValidationErrors: Boolean) : VerificationResultCallback()
}

/** How an SDK initialisation ended, as the licence screen needs to show it. */
sealed interface SdkInitOutcome {

    /**
     * The SDK reported on the licence. This does not mean the licence can be used:
     * [LicenceSummary.isUsable] says that.
     *
     * @property licence what to show about the licence.
     */
    data class Success(val licence: LicenceSummary) : SdkInitOutcome

    /**
     * Initialisation did not complete.
     *
     * @property messageRes what to tell the user.
     * @property detail the SDK's own message, or `null` when the key was rejected before the SDK
     *   was called.
     */
    data class Failure(
        @get:StringRes val messageRes: Int,
        val detail: String? = null,
    ) : SdkInitOutcome
}

/**
 * What the licence screen shows once the SDK has reported on the licence.
 *
 * @property statusLabelRes the licence status, one label per status.
 * @property statusColourRes the colour to draw the status in.
 * @property expiryDate the formatted expiry date.
 * @property profileName the VwC profile, or empty when the SDK reported none.
 * @property isUsable the SDK's own `isValid`; decides whether the user may continue.
 */
data class LicenceSummary(
    @get:StringRes val statusLabelRes: Int,
    @get:ColorRes val statusColourRes: Int,
    val expiryDate: String,
    val profileName: String,
    val isUsable: Boolean,
)
