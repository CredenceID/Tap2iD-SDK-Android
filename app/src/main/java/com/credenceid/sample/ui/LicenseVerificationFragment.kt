package com.credenceid.sample.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import com.credenceid.sample.R
import com.credenceid.sample.common.LicenceSummary
import com.credenceid.sample.common.Screen
import com.credenceid.sample.common.SdkInitOutcome
import com.credenceid.sample.common.SharedViewModel
import com.credenceid.sample.databinding.FragmentLicenseVerificationBinding
import com.credenceid.sample.domain.model.LicenceKey
import com.credenceid.sample.domain.model.ReaderChoice

/** Collects the Tap2iD licence key, initialises the SDK with it and shows the licence status. */
class LicenseVerificationFragment : Fragment() {

    private var _binding: FragmentLicenseVerificationBinding? = null
    private val binding
        get() = _binding!!

    private val sharedViewModel: SharedViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentLicenseVerificationBinding.inflate(
            layoutInflater, container, false
        )
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupView()
    }

    private fun setupView() {
        binding.titleTv.text = sharedViewModel.getTitle(Screen.LICENSE_KEY_VERIFICATION, requireContext())

        setupReaderChoice()

        binding.licenseKeyTL.setEndIconOnClickListener {
            binding.licenseKeyEt.text?.clear()
        }

        binding.licenseKeyTL.editText?.doOnTextChanged { text, _, _, _ ->
            binding.verifyButton.isEnabled = LicenceKey.isValid(text?.toString().orEmpty())
            // The previous failure says nothing about the key being typed now.
            binding.licenseKeyTL.error = null
        }
        binding.verifyButton.setOnClickListener {
            sharedViewModel.clearVerificationData()
            binding.progressCircular.visibility = View.VISIBLE
            binding.nextButton.isEnabled = false
            binding.verifyButton.isEnabled = false
            enableReaderChoice(false)
            sharedViewModel.initializeSdk(
                rawLicenceKey = binding.licenseKeyEt.text?.toString().orEmpty(),
                applicationContext = requireContext().applicationContext
            ) { outcome ->
                // The SDK answers after a network call; the view can be gone by then.
                if (_binding == null) return@initializeSdk
                binding.progressCircular.visibility = View.INVISIBLE
                showReaderLock()
                when (outcome) {
                    is SdkInitOutcome.Success -> showLicence(outcome.licence)
                    is SdkInitOutcome.Failure -> showFailure(outcome)
                }
            }
        }

        binding.nextButton.setOnClickListener {
            findNavController().navigate(R.id.action_licenseVerificationFragment_to_homeFragment)
        }
    }

    /** Offers the phone's NFC or a USB reader, until the SDK has taken one of them. */
    private fun setupReaderChoice() {
        binding.readerGroup.check(
            when (sharedViewModel.readerChoice) {
                ReaderChoice.PHONE_NFC -> R.id.phoneNfcRb
                ReaderChoice.USB_READER -> R.id.usbReaderRb
            }
        )
        binding.readerGroup.setOnCheckedChangeListener { _, checkedId ->
            sharedViewModel.chooseReader(
                if (checkedId == R.id.usbReaderRb) ReaderChoice.USB_READER else ReaderChoice.PHONE_NFC
            )
        }
        showReaderLock()
    }

    private fun showReaderLock() {
        val locked = sharedViewModel.isReaderLocked
        enableReaderChoice(!locked)
        binding.readerLockedTv.visibility = if (locked) View.VISIBLE else View.GONE
    }

    private fun enableReaderChoice(enabled: Boolean) {
        binding.phoneNfcRb.isEnabled = enabled
        binding.usbReaderRb.isEnabled = enabled
    }

    /** Shows the licence status; only a usable licence lets the user continue. */
    private fun showLicence(licence: LicenceSummary) {
        binding.statusTv.setText(licence.statusLabelRes)
        binding.statusTv.setTextColor(ContextCompat.getColor(requireContext(), licence.statusColourRes))
        binding.resultTv.text = getString(R.string.licence_detail, licence.expiryDate, licence.profileName)
        binding.licenseKeyTL.error = null
        binding.nextButton.isEnabled = licence.isUsable
        binding.verifyButton.isEnabled = !licence.isUsable
    }

    /** Shows why initialisation failed, with the SDK's own message when there is one. */
    private fun showFailure(failure: SdkInitOutcome.Failure) {
        binding.statusTv.text = ""
        binding.resultTv.text = ""
        binding.licenseKeyTL.error =
            listOfNotNull(getString(failure.messageRes), failure.detail).joinToString(": ")
        binding.verifyButton.isEnabled = true
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
