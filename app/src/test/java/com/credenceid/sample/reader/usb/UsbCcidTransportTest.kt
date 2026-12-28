package com.credenceid.sample.reader.usb

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbRequest
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.slot
import io.mockk.unmockkConstructor
import io.mockk.verify
import io.mockk.verifyOrder
import org.amshove.kluent.invoking
import org.amshove.kluent.shouldBeEqualTo
import org.amshove.kluent.shouldBeNull
import org.amshove.kluent.shouldThrow
import org.amshove.kluent.withMessage
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/**
 * Pins how [UsbCcidTransport] drives the USB stack: a command leaves whole, a slow reply is not lost,
 * and every way the reader can disappear surfaces as an [IOException].
 *
 * @implNote the transport builds its own [UsbRequest], so its constructor is mocked rather than
 *   changing production code to inject one.
 */
class UsbCcidTransportTest {
    private val connection = mockk<UsbDeviceConnection>(relaxed = true)
    private val usbInterface = mockk<UsbInterface>()
    private val input = mockk<UsbEndpoint>()
    private val output = mockk<UsbEndpoint>()
    private var attached = true

    /** The buffer of the queued request, which the fake reader writes its reply into. */
    private val queued = slot<ByteBuffer>()

    @BeforeEach
    fun setUp() {
        mockkConstructor(UsbRequest::class)
        every { anyConstructed<UsbRequest>().initialize(any(), any()) } returns true
        every { anyConstructed<UsbRequest>().queue(capture(queued)) } returns true
        every { anyConstructed<UsbRequest>().cancel() } returns true
        every { anyConstructed<UsbRequest>().close() } returns Unit
        every { output.maxPacketSize } returns PACKET_SIZE
    }

    @AfterEach
    fun tearDown() {
        unmockkConstructor(UsbRequest::class)
    }

    private fun transport() =
        UsbCcidTransport(connection, usbInterface, input, output, maxMessageSize = 64, isAttached = { attached })

    /** Every bulk transfer accepts at most [limit] bytes of what it is offered. */
    private fun acceptAtMost(limit: Int) {
        every { connection.bulkTransfer(output, any(), any(), any(), any()) } answers { minOf(arg<Int>(3), limit) }
    }

    private fun replyWith(bytes: ByteArray) {
        every { connection.requestWait(any<Long>()) } answers {
            queued.captured.put(bytes)
            mockk<UsbRequest>()
        }
    }

    // region send

    @Test
    fun `send resumes a partial transfer until the whole message has left`() {
        // Arrange
        val message = ByteArray(5) { it.toByte() }
        acceptAtMost(2)

        // Act
        transport().send(message)

        // Assert
        verifyOrder {
            connection.bulkTransfer(output, message, 0, 5, any())
            connection.bulkTransfer(output, message, 2, 3, any())
            connection.bulkTransfer(output, message, 4, 1, any())
        }
        verify(exactly = 0) { connection.bulkTransfer(output, message, 0, 0, any()) }
    }

    @Test
    fun `send ends a message that fills its last packet with an empty transfer`() {
        // Arrange
        val message = ByteArray(PACKET_SIZE * 2)
        acceptAtMost(message.size)

        // Act
        transport().send(message)

        // Assert
        verifyOrder {
            connection.bulkTransfer(output, message, 0, message.size, any())
            connection.bulkTransfer(output, message, 0, 0, any())
        }
    }

    @Test
    fun `send reports a failed write when the reader is still plugged in`() {
        // Arrange
        every { connection.bulkTransfer(output, any(), any(), any(), any()) } returns -1
        val transport = transport()

        // Act and Assert
        invoking { transport.send(ByteArray(3)) } shouldThrow IOException::class withMessage "Writing to the USB reader failed"
    }

    @Test
    fun `send reports the reader as unplugged when a write makes no progress and it is gone`() {
        // Arrange
        every { connection.bulkTransfer(output, any(), any(), any(), any()) } returns 0
        val transport = transport()
        attached = false

        // Act and Assert
        invoking { transport.send(ByteArray(3)) } shouldThrow IOException::class withMessage UNPLUGGED
    }

    @Test
    fun `send on a closed transport is refused`() {
        // Arrange
        val transport = transport()
        transport.close()

        // Act and Assert
        invoking { transport.send(ByteArray(3)) } shouldThrow IOException::class withMessage CLOSED
    }

    // endregion

    // region receive

    @Test
    fun `receive returns exactly the bytes the reader sent`() {
        // Arrange
        replyWith(byteArrayOf(1, 2, 3))

        // Act
        val message = transport().receive(100)

        // Assert
        message?.toList() shouldBeEqualTo listOf<Byte>(1, 2, 3)
    }

    @Test
    fun `a reply that misses one wait is returned by the next without queueing again`() {
        // Arrange
        every { connection.requestWait(any<Long>()) } throws TimeoutException() andThenAnswer {
            queued.captured.put(byteArrayOf(9))
            mockk<UsbRequest>()
        }
        val transport = transport()

        // Act
        val first = transport.receive(100)
        val second = transport.receive(100)

        // Assert
        first.shouldBeNull()
        second?.toList() shouldBeEqualTo listOf<Byte>(9)
        verify(exactly = 1) { anyConstructed<UsbRequest>().queue(any<ByteBuffer>()) }
    }

    @Test
    fun `receive waits at least one millisecond when asked for none`() {
        // Arrange
        replyWith(byteArrayOf(1))

        // Act
        transport().receive(0)

        // Assert
        verify { connection.requestWait(1L) }
    }

    @Test
    fun `an empty transfer is not a message`() {
        // Arrange
        replyWith(ByteArray(0))

        // Act
        val message = transport().receive(100)

        // Assert
        message.shouldBeNull()
    }

    @Test
    fun `receive reports a request that cannot be queued`() {
        // Arrange
        every { anyConstructed<UsbRequest>().queue(any<ByteBuffer>()) } returns false
        val transport = transport()

        // Act and Assert
        invoking { transport.receive(100) } shouldThrow IOException::class withMessage "Reading from the USB reader failed"
    }

    @Test
    fun `receive reports the reader as unplugged when queueing fails and it is gone`() {
        // Arrange
        every { anyConstructed<UsbRequest>().queue(any<ByteBuffer>()) } returns false
        val transport = transport()
        attached = false

        // Act and Assert
        invoking { transport.receive(100) } shouldThrow IOException::class withMessage UNPLUGGED
    }

    @Test
    fun `receive reports the reader as unplugged when the wait finishes without a request`() {
        // Arrange
        every { connection.requestWait(any<Long>()) } returns null
        val transport = transport()

        // Act and Assert
        invoking { transport.receive(100) } shouldThrow IOException::class withMessage UNPLUGGED
    }

    @Test
    fun `receive discards data from a reader that has been detached`() {
        // Arrange
        replyWith(byteArrayOf(1))
        val transport = transport()
        attached = false

        // Act and Assert
        invoking { transport.receive(100) } shouldThrow IOException::class withMessage UNPLUGGED
    }

    @Test
    fun `a transport closed during a wait reports closed rather than returning data`() {
        // Arrange
        val transport = transport()
        every { connection.requestWait(any<Long>()) } answers {
            transport.close()
            mockk<UsbRequest>()
        }

        // Act and Assert
        invoking { transport.receive(100) } shouldThrow IOException::class withMessage CLOSED
    }

    @Test
    fun `receive on a closed transport is refused`() {
        // Arrange
        val transport = transport()
        transport.close()

        // Act and Assert
        invoking { transport.receive(100) } shouldThrow IOException::class withMessage CLOSED
    }

    // endregion

    // region close

    @Test
    fun `close cancels the pending read before releasing the reader`() {
        // Arrange
        val transport = transport()

        // Act
        transport.close()

        // Assert
        verifyOrder {
            anyConstructed<UsbRequest>().cancel()
            connection.releaseInterface(usbInterface)
            anyConstructed<UsbRequest>().close()
            connection.close()
        }
    }

    @Test
    fun `closing twice frees the reader once`() {
        // Arrange
        val transport = transport()

        // Act
        transport.close()
        transport.close()

        // Assert
        verify(exactly = 1) { connection.close() }
    }

    @Test
    fun `close still frees the reader when a waiting thread does not leave in time`() {
        // Arrange
        val waiting = CountDownLatch(1)
        val letGo = CountDownLatch(1)
        every { connection.requestWait(any<Long>()) } answers {
            waiting.countDown()
            letGo.await(10, TimeUnit.SECONDS)
            null
        }
        val transport = transport()
        val reading = thread { runCatching { transport.receive(100) } }
        waiting.await(10, TimeUnit.SECONDS)

        // Act
        transport.close()

        // Assert
        verify(exactly = 1) { connection.close() }
        letGo.countDown()
        reading.join(10_000)
    }

    // endregion

    private companion object {
        const val PACKET_SIZE = 8
        const val UNPLUGGED = "The USB reader was unplugged"
        const val CLOSED = "The USB reader is closed"
    }
}
