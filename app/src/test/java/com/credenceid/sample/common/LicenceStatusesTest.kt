package com.credenceid.sample.common

import com.credenceid.sample.R
import com.credenceid.tap2idSdk.api.models.LicenseStatus
import org.amshove.kluent.shouldBeEqualTo
import org.amshove.kluent.shouldNotBeEqualTo
import org.junit.jupiter.api.Test

/** Covers [LicenceStatuses], the status to label and colour mapping. */
class LicenceStatusesTest {

    @Test
    fun `every status has its own label`() {
        // Arrange
        val statuses = LicenseStatus.entries

        // Act
        val labels = statuses.map { LicenceStatuses.labelFor(it) }

        // Assert
        labels.distinct().size shouldBeEqualTo statuses.size
    }

    @Test
    fun `labels each status with its own name`() {
        // Act & Assert
        LicenceStatuses.labelFor(LicenseStatus.ACTIVE) shouldBeEqualTo R.string.licence_status_active
        LicenceStatuses.labelFor(LicenseStatus.EXPIRED) shouldBeEqualTo R.string.licence_status_expired
        LicenceStatuses.labelFor(LicenseStatus.DELETED) shouldBeEqualTo R.string.licence_status_deleted
        LicenceStatuses.labelFor(LicenseStatus.ARCHIVED) shouldBeEqualTo R.string.licence_status_archived
    }

    @Test
    fun `draws expired and deleted in the error colour`() {
        // Act & Assert
        LicenceStatuses.colourFor(LicenseStatus.EXPIRED) shouldBeEqualTo R.color.licence_status_error
        LicenceStatuses.colourFor(LicenseStatus.DELETED) shouldBeEqualTo R.color.licence_status_error
    }

    @Test
    fun `draws archived as a warning and active as ok`() {
        // Act
        val archived = LicenceStatuses.colourFor(LicenseStatus.ARCHIVED)
        val active = LicenceStatuses.colourFor(LicenseStatus.ACTIVE)

        // Assert
        archived shouldBeEqualTo R.color.licence_status_warning
        active shouldBeEqualTo R.color.licence_status_ok
        archived shouldNotBeEqualTo active
    }
}
