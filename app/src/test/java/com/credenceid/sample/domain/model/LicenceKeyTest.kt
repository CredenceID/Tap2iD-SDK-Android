package com.credenceid.sample.domain.model

import org.amshove.kluent.shouldBeEqualTo
import org.amshove.kluent.shouldBeFalse
import org.amshove.kluent.shouldBeNull
import org.amshove.kluent.shouldBeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Covers [LicenceKey.parse], the rule that decides what reaches the SDK. */
class LicenceKeyTest {

    @Test
    fun `accepts a key of exactly 34 characters`() {
        // Arrange
        val raw = "A".repeat(34)

        // Act
        val parsed = LicenceKey.parse(raw)

        // Assert
        parsed?.value shouldBeEqualTo raw
    }

    @Test
    fun `trims surrounding whitespace so a pasted key still works`() {
        // Arrange
        val key = "1234567890123456789012345678901234"

        // Act
        val parsed = LicenceKey.parse("  $key \n")

        // Assert
        parsed?.value shouldBeEqualTo key
    }

    @ParameterizedTest(name = "rejects a key of length {0}")
    @ValueSource(ints = [0, 1, 33, 35, 68])
    fun `rejects any other length`(length: Int) {
        // Arrange
        val raw = "A".repeat(length)

        // Act
        val parsed = LicenceKey.parse(raw)

        // Assert
        parsed.shouldBeNull()
    }

    @Test
    fun `isValid accepts and rejects the same input as parse`() {
        // Arrange
        val good = "A".repeat(LicenceKey.LENGTH)
        val blank = " ".repeat(LicenceKey.LENGTH)

        // Act & Assert
        LicenceKey.isValid(good).shouldBeTrue()
        LicenceKey.isValid(blank).shouldBeFalse()
    }
}
