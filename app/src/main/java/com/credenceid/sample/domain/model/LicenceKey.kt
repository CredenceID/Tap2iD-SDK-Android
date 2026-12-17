package com.credenceid.sample.domain.model

/**
 * A Tap2iD licence key that has passed the length check.
 *
 * Wrapping the key in a type, rather than passing a raw `String`, means an unchecked value cannot
 * reach the SDK by accident: the only way to get a `LicenceKey` is to parse one.
 *
 * @property value the key exactly as it should be handed to the SDK.
 */
@JvmInline
value class LicenceKey private constructor(val value: String) {

    companion object {

        /** Licence keys are fixed length; the input field's counter shows the same number. */
        const val LENGTH = 34

        /**
         * Parses [raw] into a [LicenceKey].
         *
         * @param raw exactly what the user typed; surrounding whitespace is ignored, because a
         *   pasted key often carries some.
         * @return the parsed key, or `null` if it cannot be a licence key and must not be submitted.
         */
        fun parse(raw: String): LicenceKey? {
            val trimmed = raw.trim()
            return if (trimmed.length == LENGTH) LicenceKey(trimmed) else null
        }

        /**
         * Tells the UI whether to enable its Verify button.
         *
         * @param raw exactly what the user typed.
         * @return `true` when [parse] would accept [raw].
         */
        fun isValid(raw: String): Boolean = parse(raw) != null
    }
}
