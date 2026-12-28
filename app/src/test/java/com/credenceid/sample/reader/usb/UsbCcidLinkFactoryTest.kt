package com.credenceid.sample.reader.usb

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import com.credenceid.sample.reader.ReaderIdentity
import com.credenceid.sample.reader.ReaderUnavailableException
import com.credenceid.tap2idSdk.api.reader.ReaderAvailability
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import io.mockk.verify
import org.amshove.kluent.shouldBeEqualTo
import org.amshove.kluent.shouldBeNull
import org.amshove.kluent.shouldContain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException

/**
 * Pins how [UsbCcidLinkFactory] finds the reader and opens it, and that every way of failing to do so
 * reports the right availability and leaves no USB connection behind.
 *
 * @implNote `Build.VERSION.SDK_INT` is 0 in a unit test, so only the pre-Android 12 form of the
 *   permission request runs here.
 */
class UsbCcidLinkFactoryTest {
    private val usbManager = mockk<UsbManager>(relaxUnitFun = true)
    private val context = mockk<Context>(relaxed = true)
    private val activity = mockk<Activity>()
    private val connection = mockk<UsbDeviceConnection>(relaxed = true)
    private val devices = HashMap<String, UsbDevice>()
    private lateinit var factory: UsbCcidLinkFactory

    @BeforeEach
    fun setUp() {
        mockkStatic(PendingIntent::class)
        every { PendingIntent.getBroadcast(any(), any(), any(), any()) } returns mockk()
        mockkConstructor(UsbRequest::class)
        every { anyConstructed<UsbRequest>().initialize(any(), any()) } returns true
        every { anyConstructed<UsbRequest>().cancel() } returns true
        every { anyConstructed<UsbRequest>().close() } returns Unit
        every { context.getSystemService(Context.USB_SERVICE) } returns usbManager
        every { context.packageName } returns "com.credenceid.sample"
        every { usbManager.deviceList } returns devices
        factory = UsbCcidLinkFactory(context)
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic(PendingIntent::class)
        unmockkConstructor(UsbRequest::class)
    }

    // region attachedReader

    @Test
    fun `no reader is reported when no device has a smart card interface`() {
        // Arrange
        plugIn(device(usbInterface(interfaceClass = UsbConstants.USB_CLASS_HID)))

        // Act
        val identity = factory.attachedReader()

        // Assert
        identity.shouldBeNull()
    }

    @Test
    fun `the reader is identified by what the device says about itself`() {
        // Arrange
        plugIn(device(usbInterface()))

        // Act
        val identity = factory.attachedReader()

        // Assert
        identity shouldBeEqualTo ReaderIdentity("Acme", "Tap 1", "1.20")
    }

    @Test
    fun `a device without names or a release number is identified by its USB ids`() {
        // Arrange
        plugIn(device(usbInterface(), manufacturer = null, product = null, release = " "))

        // Act
        val identity = factory.attachedReader()

        // Assert
        identity shouldBeEqualTo ReaderIdentity("USB vendor 072F", "reader 223B", null)
    }

    // endregion

    // region Choosing the interface

    @Test
    fun `the contactless interface is preferred over the contact one`() {
        // Arrange
        val contact = usbInterface(id = 0, name = "ICC Reader")
        val contactless = usbInterface(id = 1, name = "PICC CL Reader")
        usable(device(contact, contactless), descriptorFor = 1)

        // Act
        factory.open(activity)

        // Assert
        verify { connection.claimInterface(contactless, false) }
        verify(exactly = 0) { connection.claimInterface(contact, any()) }
    }

    @Test
    fun `the first smart card interface is used when none is named contactless`() {
        // Arrange
        val first = usbInterface(id = 0, name = null)
        val second = usbInterface(id = 1, name = "SAM")
        usable(device(first, second), descriptorFor = 0)

        // Act
        factory.open(activity)

        // Assert
        verify { connection.claimInterface(first, false) }
    }

    // endregion

    // region Failing to open

    @Test
    fun `opening with no reader plugged in fails as disconnected`() {
        // Arrange: nothing plugged in.

        // Act
        val failure = openFailure()

        // Assert
        failure.availability shouldBeEqualTo ReaderAvailability.DISCONNECTED
        failure.message!! shouldContain "No USB smart card reader"
    }

    @Test
    fun `a refused permission fails as disconnected and unregisters the receiver`() {
        // Arrange
        val device = device(usbInterface())
        plugIn(device)
        val receiver = slot<BroadcastReceiver>()
        every { context.registerReceiver(capture(receiver), any()) } returns null
        every { usbManager.hasPermission(device) } returns false
        every { usbManager.requestPermission(device, any()) } answers { receiver.captured.onReceive(context, mockk()) }

        // Act
        val failure = openFailure()

        // Assert
        failure.availability shouldBeEqualTo ReaderAvailability.DISCONNECTED
        failure.message!! shouldContain "was not granted"
        verify { context.unregisterReceiver(receiver.captured) }
        verify(exactly = 0) { usbManager.openDevice(any()) }
    }

    @Test
    fun `a device that cannot be opened fails as disconnected`() {
        // Arrange
        val device = device(usbInterface(), product = null)
        plugIn(device)
        every { usbManager.hasPermission(device) } returns true
        every { usbManager.openDevice(device) } returns null

        // Act
        val failure = openFailure()

        // Assert
        failure.availability shouldBeEqualTo ReaderAvailability.DISCONNECTED
        failure.message shouldBeEqualTo "USB reader could not be opened"
    }

    @Test
    fun `a reader held by another app fails as busy and closes the connection`() {
        // Arrange
        usable(device(usbInterface()))
        every { connection.claimInterface(any(), any()) } returns false

        // Act
        val failure = openFailure()

        // Assert
        failure.availability shouldBeEqualTo ReaderAvailability.BUSY
        verify { connection.close() }
    }

    @Test
    fun `a reader without a smart card descriptor is released and closed`() {
        // Arrange
        usable(device(usbInterface()))
        every { connection.rawDescriptors } returns null

        // Act
        val failure = openFailure()

        // Assert
        failure.message!! shouldContain "not a usable CCID reader"
        verifyReleasedAndClosed()
    }

    @Test
    fun `a reader without a bulk input endpoint is released and closed`() {
        // Arrange
        usable(device(usbInterface(endpoints = listOf(endpoint(UsbConstants.USB_DIR_OUT)))))

        // Act
        val failure = openFailure()

        // Assert
        failure.message!! shouldContain "not a usable CCID reader"
        verifyReleasedAndClosed()
    }

    @Test
    fun `a reader whose output endpoint is not bulk is released and closed`() {
        // Arrange
        val interrupt = endpoint(UsbConstants.USB_DIR_OUT, type = UsbConstants.USB_ENDPOINT_XFER_INT)
        usable(device(usbInterface(endpoints = listOf(endpoint(UsbConstants.USB_DIR_IN), interrupt))))

        // Act
        val failure = openFailure()

        // Assert
        failure.message!! shouldContain "not a usable CCID reader"
        verifyReleasedAndClosed()
    }

    @Test
    fun `a reader that exchanges TPDUs is refused, released and closed`() {
        // Arrange
        usable(device(usbInterface()), features = TPDU)

        // Act
        val failure = openFailure()

        // Assert
        failure.availability shouldBeEqualTo ReaderAvailability.DISCONNECTED
        failure.message!! shouldContain "exchanges TPDUs"
        verifyReleasedAndClosed()
    }

    // endregion

    // region An open reader

    @Test
    fun `granting the permission in the dialog opens the reader`() {
        // Arrange
        val device = device(usbInterface())
        usable(device)
        var granted = false
        val receiver = slot<BroadcastReceiver>()
        every { context.registerReceiver(capture(receiver), any()) } returns null
        every { usbManager.hasPermission(device) } answers { granted }
        every { usbManager.requestPermission(device, any()) } answers {
            granted = true
            receiver.captured.onReceive(context, mockk())
        }

        // Act
        val link = factory.open(activity)

        // Assert
        link.identity shouldBeEqualTo ReaderIdentity("Acme", "Tap 1", "1.20")
        verify { context.unregisterReceiver(receiver.captured) }
    }

    @Test
    fun `closing the link frees the interface and the connection`() {
        // Arrange
        usable(device(usbInterface()))
        val link = factory.open(activity)

        // Act
        link.close()

        // Assert
        verifyReleasedAndClosed()
    }

    @Test
    fun `a command to a reader that was unplugged says so`() {
        // Arrange
        usable(device(usbInterface()))
        val link = factory.open(activity)
        every { connection.bulkTransfer(any(), any(), any(), any(), any()) } returns -1
        devices.clear()

        // Act
        val failure = assertThrows<IOException> { link.slot.status() }

        // Assert
        failure.message shouldBeEqualTo "The USB reader was unplugged"
    }

    // endregion

    private fun openFailure() = assertThrows<ReaderUnavailableException> { factory.open(activity) }

    private fun verifyReleasedAndClosed() {
        verify { connection.releaseInterface(any()) }
        verify { connection.close() }
    }

    private fun plugIn(device: UsbDevice) {
        devices[DEVICE_NAME] = device
    }

    /** Plugs in [device] with everything [UsbCcidLinkFactory.open] needs to succeed. */
    private fun usable(
        device: UsbDevice,
        descriptorFor: Int = 0,
        features: Int = SHORT_APDU,
    ) {
        plugIn(device)
        every { usbManager.hasPermission(device) } returns true
        every { usbManager.openDevice(device) } returns connection
        every { connection.claimInterface(any(), any()) } returns true
        every { connection.rawDescriptors } returns descriptors(descriptorFor, features)
    }

    private fun device(
        vararg interfaces: UsbInterface,
        manufacturer: String? = "Acme",
        product: String? = "Tap 1",
        release: String = "1.20",
    ) = mockk<UsbDevice> {
        every { interfaceCount } returns interfaces.size
        every { getInterface(any()) } answers { interfaces[firstArg()] }
        every { manufacturerName } returns manufacturer
        every { productName } returns product
        every { version } returns release
        every { vendorId } returns 0x072F
        every { productId } returns 0x223B
        every { deviceName } returns DEVICE_NAME
    }

    private fun usbInterface(
        id: Int = 0,
        name: String? = "Reader",
        interfaceClass: Int = UsbConstants.USB_CLASS_CSCID,
        endpoints: List<UsbEndpoint> = listOf(endpoint(UsbConstants.USB_DIR_IN), endpoint(UsbConstants.USB_DIR_OUT)),
    ): UsbInterface {
        val usbInterface = mockk<UsbInterface>()
        every { usbInterface.id } returns id
        every { usbInterface.name } returns name
        every { usbInterface.interfaceClass } returns interfaceClass
        every { usbInterface.endpointCount } returns endpoints.size
        every { usbInterface.getEndpoint(any()) } answers { endpoints[firstArg()] }
        return usbInterface
    }

    private fun endpoint(
        direction: Int,
        type: Int = UsbConstants.USB_ENDPOINT_XFER_BULK,
    ): UsbEndpoint {
        val endpoint = mockk<UsbEndpoint>()
        every { endpoint.direction } returns direction
        every { endpoint.type } returns type
        every { endpoint.maxPacketSize } returns 64
        return endpoint
    }

    /** An interface descriptor followed by its smart card class descriptor. */
    private fun descriptors(
        interfaceNumber: Int,
        features: Int,
    ): ByteArray {
        val usbInterface = ByteArray(9)
        usbInterface[0] = 9
        usbInterface[1] = 0x04
        usbInterface[2] = interfaceNumber.toByte()
        val smartCard = ByteArray(0x36)
        smartCard[0] = 0x36
        smartCard[1] = 0x21
        for (index in 0 until 4) {
            smartCard[40 + index] = (features ushr (8 * index)).toByte()
            smartCard[44 + index] = (MAX_MESSAGE_SIZE ushr (8 * index)).toByte()
        }
        return usbInterface + smartCard
    }

    private companion object {
        const val DEVICE_NAME = "/dev/bus/usb/001/002"
        const val TPDU = 0x00010000
        const val SHORT_APDU = 0x00020000
        const val MAX_MESSAGE_SIZE = 271
    }
}
