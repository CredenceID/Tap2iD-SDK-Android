package com.credenceid.sample.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.credenceid.sample.R
import com.credenceid.sample.common.RequiredPermissions
import com.credenceid.sample.databinding.ActivityMainBinding
import com.credenceid.sample.utils.TAG

@RequiresApi(Build.VERSION_CODES.S)
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    /** Set while the system prompt is on screen, so [onResume] does not fight it. */
    private var permissionRequestInFlight = false

    /** Held so it can be dismissed once the permissions are actually granted. */
    private var denialDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        enableEdgeToEdge()
        setContentView(binding.root)

        setupWindowInsets()
        requestPermissionsIfNeeded()
    }

    /**
     * Re-checking on return to the foreground is what makes the "Open settings" route
     * work: the user grants a permission in system settings and comes back, and the app
     * notices rather than continuing to believe it was denied.
     */
    override fun onResume() {
        super.onResume()
        if (!permissionRequestInFlight && missingPermissions().isEmpty()) {
            denialDialog?.dismiss()
            denialDialog = null
        }
    }

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionRequestInFlight = false

        val denied = result.filterValues { granted -> !granted }.keys
        if (denied.isEmpty()) {
            Log.d(TAG, "All required permissions granted")
            return@registerForActivityResult
        }

        denied.forEach { Log.e(TAG, "Permission denied: $it") }

        // After a denial, shouldShowRequestPermissionRationale is false only when the app
        // can no longer prompt at all - the user picked "Don't allow" twice, or
        // "Don't ask again". Those can only be fixed in system settings.
        //
        // One round can hold both kinds, so the two sets are worked out separately and the
        // dialog can offer both routes.
        val retryable = denied.filter { shouldShowRequestPermissionRationale(it) }
        val needsSettings = denied.filterNot { shouldShowRequestPermissionRationale(it) }
        showDenialDialog(denied, retryable.isNotEmpty(), needsSettings.isNotEmpty())
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
    }

    private fun requestPermissionsIfNeeded() {
        val missing = missingPermissions()
        if (missing.isEmpty()) {
            Log.d(TAG, "All required permissions already granted")
            return
        }
        permissionRequestInFlight = true
        requestPermissionsLauncher.launch(missing.toTypedArray())
    }

    /**
     * Asking only for what is still missing keeps the system prompt to the permissions
     * that genuinely need a decision.
     */
    private fun missingPermissions(): List<String> =
        RequiredPermissions.forSdk().filter { permission ->
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        }

    /**
     * Names what will not work without the denied permissions, and offers whichever route can
     * still resolve it: asking again, or the system settings.
     */
    private fun showDenialDialog(
        denied: Set<String>,
        anyRetryable: Boolean,
        anyNeedsSettings: Boolean,
    ) {
        if (denialDialog?.isShowing == true) return

        val details = denied.joinToString("\n") { "• ${RequiredPermissions.describe(it)}" }
        // Settings wording wins in a mixed round, because that is the part the user
        // cannot resolve from a prompt and therefore needs telling about.
        val message = if (anyNeedsSettings) {
            getString(R.string.permissions_denied_permanently, details)
        } else {
            getString(R.string.permissions_denied, details)
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.permissions_required)
            .setMessage(message)
            .setCancelable(false)

        // Both routes can be offered at once, since a mixed round needs both.
        if (anyRetryable) {
            builder.setPositiveButton(R.string.retry) { _, _ -> requestPermissionsIfNeeded() }
        }
        if (anyNeedsSettings) {
            builder.setNeutralButton(R.string.open_settings) { _, _ -> openAppSettings() }
        }

        // This sample exists to exercise individual flows, so continuing without a
        // permission stays possible; only the affected flow will fail.
        builder.setNegativeButton(R.string.continue_anyway) { dialog, _ -> dialog.dismiss() }

        denialDialog = builder.show()
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            }
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        denialDialog?.dismiss()
        denialDialog = null
    }
}
