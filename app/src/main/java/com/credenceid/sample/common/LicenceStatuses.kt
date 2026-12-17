package com.credenceid.sample.common

import androidx.annotation.ColorRes
import androidx.annotation.StringRes
import com.credenceid.sample.R
import com.credenceid.tap2idSdk.api.models.LicenseStatus

/**
 * Turns the [LicenseStatus] the SDK reports into what the licence screen shows.
 *
 * A two-state "VALID / EXPIRED" text cannot express the four statuses: a deleted licence and an
 * expired one are different problems with different remedies.
 *
 * @implNote both functions switch over the enum with no `else` branch on purpose. If a later SDK
 * adds a status, this file stops compiling instead of showing the new status as something else.
 */
object LicenceStatuses {

    /**
     * @param status the status from `licenseVerificationResult.licenseStatus`.
     * @return a distinct label for this status.
     */
    @StringRes
    fun labelFor(status: LicenseStatus): Int = when (status) {
        LicenseStatus.ACTIVE -> R.string.licence_status_active
        LicenseStatus.EXPIRED -> R.string.licence_status_expired
        LicenseStatus.DELETED -> R.string.licence_status_deleted
        LicenseStatus.ARCHIVED -> R.string.licence_status_archived
    }

    /**
     * @param status the status from `licenseVerificationResult.licenseStatus`.
     * @return the colour to draw the label in, so a bad licence stands out at a glance. Expired
     *   and deleted share the error colour; their labels still differ.
     */
    @ColorRes
    fun colourFor(status: LicenseStatus): Int = when (status) {
        LicenseStatus.ACTIVE -> R.color.licence_status_ok
        LicenseStatus.ARCHIVED -> R.color.licence_status_warning
        LicenseStatus.EXPIRED -> R.color.licence_status_error
        LicenseStatus.DELETED -> R.color.licence_status_error
    }
}
