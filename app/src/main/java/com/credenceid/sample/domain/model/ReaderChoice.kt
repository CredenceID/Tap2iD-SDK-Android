package com.credenceid.sample.domain.model

/**
 * Which contactless reader the SDK taps the mobile ID through.
 *
 * The SDK takes its reader once, at initialisation, so this is chosen before it and kept until the
 * app restarts.
 */
enum class ReaderChoice {
    /** The device's own NFC: the default, and all an ordinary phone needs. */
    PHONE_NFC,

    /** A USB CCID contactless reader plugged into the device. */
    USB_READER,
}
