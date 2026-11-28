package com.example.electrolyteanalyzer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.app.Activity

class MainActivity : Activity() {
    private enum class SampleType(val displayName: String) {
        SERUM("Serum"),
        WHOLE_BLOOD("Whole Blood"),
        URINE("Urine"),
        CSF_FLUID("CSF Fluid"),
        QUALITY_CONTROL("Quality Control"),
        MICRO_MODE("Micro Mode"),
        DILUTION("Dilution")
    }

    private lateinit var usbManager: UsbManager
    private lateinit var statusText: TextView
    private var pendingCommand: String? = null
    private var selectedSampleType: String? = null
    private var patientId: String? = null
    private var patientAge: String? = null
    private var patientName: String? = null
    private var patientSex: String? = null
    private var currentSampleId: String? = null
    private var receiverRegistered = false

    private val permissionAction = "com.example.electrolyteanalyzer.USB_PERMISSION"

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != permissionAction) return
            val device = usbDeviceFrom(intent) ?: run {
                showStatus("USB device unavailable")
                return
            }
            if (usbManager.hasPermission(device)) {
                if (pendingCommand == "2") startMotorAndMonitorAsync(device)
            } else {
                showStatus("USB permission denied")
            }
            pendingCommand = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        loadPatientDetails()
        buildAnalyzeSampleScreen()
        registerPermissionReceiver()
    }

    private fun loadPatientDetails() {
        val preferences = getSharedPreferences("patient_details", Context.MODE_PRIVATE)
        patientId = preferences.getString("patient_id", null)
        patientAge = preferences.getString("patient_age", null)
        patientName = preferences.getString("patient_name", null)
        patientSex = preferences.getString("patient_sex", null)
    }

    private fun savePatientDetails() {
        getSharedPreferences("patient_details", Context.MODE_PRIVATE).edit()
            .putString("patient_id", patientId)
            .putString("patient_age", patientAge)
            .putString("patient_name", patientName)
            .putString("patient_sex", patientSex)
            .putString("sample_id", currentSampleId)
            .putString("sample_type", selectedSampleType)
            .apply()
    }

    private fun startSampleRun() {
        val preferences = getSharedPreferences("sample_runs", Context.MODE_PRIVATE)
        val nextNumber = preferences.getInt("last_sample_number", 0) + 1
        currentSampleId = "S-${nextNumber.toString().padStart(6, '0')}"
        preferences.edit()
            .putInt("last_sample_number", nextNumber)
            .putString("active_sample_id", currentSampleId)
            .putString("active_sample_type", selectedSampleType)
            .putString("active_status", "In Progress")
            .apply()
    }

    private fun buildAnalyzeSampleScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "Analyze Sample"
            textSize = 28f
            gravity = Gravity.CENTER
        }
        content.addView(title)

        val description = TextView(this).apply {
            text = "Prepare a sample, then tap below to continue."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(20))
        }
        content.addView(description)

        val analyzeButton = Button(this).apply {
            text = "Analyze Sample"
            textSize = 20f
            contentDescription = "Continue to analyzer controls"
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(33, 100, 180)
            )
            setTextColor(android.graphics.Color.WHITE)
            setOnClickListener { buildSampleTypeScreen() }
        }
        content.addView(
            analyzeButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            )
        )

        setContentView(content)
    }

    private fun buildPatientDetailsScreen() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(form)
        }

        val title = TextView(this).apply {
            text = "Patient Details"
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }
        form.addView(title)

        val sampleIdLabel = TextView(this).apply {
            text = "Sample ID number: ${currentSampleId.orEmpty()}"
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
            contentDescription = "Sample ID ${currentSampleId.orEmpty()}"
        }
        form.addView(sampleIdLabel)

        fun addInput(label: String, hint: String, inputType: Int): EditText {
            val fieldLabel = TextView(this).apply {
                text = label
                textSize = 16f
                setPadding(0, dp(8), 0, dp(4))
            }
            form.addView(fieldLabel)
            return EditText(this).apply {
                this.hint = hint
                this.inputType = inputType
                contentDescription = label
                form.addView(
                    this,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(52)
                    )
                )
            }
        }

        val idField = addInput(
            "Patient ID number",
            "Enter patient ID number",
            android.text.InputType.TYPE_CLASS_TEXT
        )
        val ageField = addInput(
            "Age",
            "Enter age",
            android.text.InputType.TYPE_CLASS_NUMBER
        )
        val nameField = addInput(
            "Patient Name",
            "Enter patient name",
            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )

        val sexLabel = TextView(this).apply {
            text = "Sex"
            textSize = 16f
            setPadding(0, dp(12), 0, dp(4))
        }
        form.addView(sexLabel)

        val sexGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
        }
        val maleOption = RadioButton(this).apply { text = "Male" }
        val femaleOption = RadioButton(this).apply { text = "Female" }
        sexGroup.addView(maleOption)
        sexGroup.addView(femaleOption)
        form.addView(sexGroup)

        val continueButton = Button(this).apply {
            text = "Continue"
            textSize = 18f
            setOnClickListener {
                val id = idField.text.toString().trim()
                val age = ageField.text.toString().trim()
                val name = nameField.text.toString().trim()
                val sex = when (sexGroup.checkedRadioButtonId) {
                    maleOption.id -> "Male"
                    femaleOption.id -> "Female"
                    else -> null
                }

                if (id.isEmpty()) {
                    idField.error = "Enter patient ID number"
                } else if (age.isEmpty()) {
                    ageField.error = "Enter age"
                } else if (name.isEmpty()) {
                    nameField.error = "Enter patient name"
                } else if (sex == null) {
                    showStatus("Select Male or Female")
                } else {
                    patientId = id
                    patientAge = age
                    patientName = name
                    patientSex = sex
                    savePatientDetails()
                    buildProbeInstructionScreen()
                }
            }
        }
        form.addView(
            continueButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            ).apply { topMargin = dp(20) }
        )

        val returnButton = Button(this).apply {
            text = "Return"
            textSize = 18f
            contentDescription = "Return to sample type selection"
            setOnClickListener { buildSampleTypeScreen() }
        }
        form.addView(
            returnButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            ).apply { topMargin = dp(8) }
        )

        setContentView(scrollView)
    }

    private fun buildSampleTypeScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "Select Sample Type"
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(24))
        }
        content.addView(title)

        selectedSampleType = SampleType.SERUM.displayName
        val tabContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val serumTab = Button(this).apply {
            text = SampleType.SERUM.displayName
            textSize = 18f
            contentDescription = "Selected sample type: Serum"
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(33, 100, 180)
            )
            setTextColor(android.graphics.Color.WHITE)
        }
        val dropdownButton = Button(this).apply {
            text = "▼"
            textSize = 16f
            contentDescription = "Show other sample types"
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(33, 100, 180)
            )
            setTextColor(android.graphics.Color.WHITE)
        }

        val otherSampleTypes = SampleType.entries
            .filter { it != SampleType.SERUM }
            .map { it.displayName }
        dropdownButton.setOnClickListener { anchor ->
            PopupMenu(this, anchor).apply {
                otherSampleTypes.forEach { menu.add(it) }
                setOnMenuItemClickListener { item ->
                    selectedSampleType = item.title.toString()
                    serumTab.text = selectedSampleType
                    serumTab.contentDescription = "Selected sample type: $selectedSampleType"
                    true
                }
                show()
            }
        }

        tabContainer.addView(
            serumTab,
            LinearLayout.LayoutParams(0, dp(56), 1f)
        )
        tabContainer.addView(
            dropdownButton,
            LinearLayout.LayoutParams(dp(56), dp(56))
        )
        content.addView(
            tabContainer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            )
        )

        val continueButton = Button(this).apply {
            text = "Continue"
            textSize = 18f
            setOnClickListener {
                startSampleRun()
                if (selectedSampleType == "Quality Control") {
                    buildQcFileIdScreen()
                } else {
                    buildPatientDetailsScreen()
                }
            }
        }
        content.addView(
            continueButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            ).apply { topMargin = dp(16) }
        )

        val returnButton = Button(this).apply {
            text = "Return"
            textSize = 18f
            contentDescription = "Return to Analyze Sample"
            setOnClickListener { buildAnalyzeSampleScreen() }
        }
        content.addView(
            returnButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
            ).apply { topMargin = dp(8) }
        )

        setContentView(content)
    }

    private fun buildQcFileIdScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        val title = TextView(this).apply {
            text = "Select QC File ID"
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }
        content.addView(title)

        val sampleIdLabel = TextView(this).apply {
            text = "Sample ID number: ${currentSampleId.orEmpty()}"
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }
        content.addView(sampleIdLabel)

        val qcFileIdField = EditText(this).apply {
            hint = "Enter QC File ID"
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            contentDescription = "QC File ID"
        }
        content.addView(
            qcFileIdField,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            )
        )

        val continueButton = Button(this).apply {
            text = "Continue"
            textSize = 18f
            setOnClickListener {
                val qcFileId = qcFileIdField.text.toString().trim()
                if (qcFileId.isEmpty()) {
                    qcFileIdField.error = "Enter QC File ID"
                } else {
                    getSharedPreferences("qc_details", Context.MODE_PRIVATE).edit()
                        .putString("qc_file_id", qcFileId)
                        .putString("sample_id", currentSampleId)
                        .putString("sample_type", selectedSampleType)
                        .apply()
                    buildProbeInstructionScreen()
                }
            }
        }
        content.addView(
            continueButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            ).apply { topMargin = dp(16) }
        )

        setContentView(content)
    }

    private fun buildProbeInstructionScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val instruction = TextView(this).apply {
            text = "Lift the Sample probe and place the probe into the Sample tube\n\nAfter placing the probe, press Yes to continue."
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(32))
        }
        content.addView(instruction)

        val yesButton = Button(this).apply {
            text = "Yes"
            textSize = 20f
            contentDescription = "Confirm probe is in the sample tube"
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(33, 100, 180)
            )
            setTextColor(android.graphics.Color.WHITE)
            setOnClickListener {
                buildAspiratingScreen()
                sendSelection()
            }
        }
        content.addView(
            yesButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            )
        )

        setContentView(content)
    }

    private fun buildAspiratingScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val message = TextView(this).apply {
            text = "Sample is aspirating please wait"
            textSize = 22f
            gravity = Gravity.CENTER
            contentDescription = text.toString()
        }
        content.addView(message)

        statusText = TextView(this).apply {
            text = "Starting motor..."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, 0)
        }
        content.addView(statusText)
        setContentView(content)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun sendSelection() {
        val command = "2"
        val device = usbManager.deviceList.values.firstOrNull()
        if (device == null) {
            showStatus("No USB device found")
            return
        }

        if (usbManager.hasPermission(device)) {
            startMotorAndMonitorAsync(device)
        } else {
            pendingCommand = command
            val permissionIntent = PendingIntent.getBroadcast(
                this,
                0,
                Intent(permissionAction).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            usbManager.requestPermission(device, permissionIntent)
            showStatus("Allow USB access to send $command")
        }
    }

    private fun startMotorAndMonitorAsync(device: UsbDevice) {
        Thread { startMotorAndMonitor(device) }.start()
    }

    private fun startMotorAndMonitor(device: UsbDevice) {
        val output = device.findBulkOutEndpoint()
        val input = device.findFluidSensorInEndpoint()
        if (output == null) {
            showStatus("USB device has no bulk OUT endpoint")
            return
        }
        if (input == null) {
            showStatus("USB device has no fluid sensor input endpoint")
            return
        }

        val connection = usbManager.openDevice(device)
        if (connection == null) {
            showStatus("Could not open USB device")
            return
        }

        val claimedInterfaces = mutableListOf<android.hardware.usb.UsbInterface>()
        try {
            val interfacesToClaim = if (output.first == input.first) {
                listOf(output.first)
            } else {
                listOf(output.first, input.first)
            }
            for (usbInterface in interfacesToClaim) {
                if (!connection.claimInterface(usbInterface, true)) {
                    showStatus("Could not claim USB interface")
                    return
                }
                claimedInterfaces.add(usbInterface)
            }

            val startCommand = "2".toByteArray(Charsets.US_ASCII)
            val startResult = connection.bulkTransfer(
                output.second,
                startCommand,
                startCommand.size,
                2_000
            )
            if (startResult != startCommand.size) {
                showStatus("Could not start the motor")
                return
            }

            showStatus("Motor running. Waiting for fluid sensor...")
            val sensorBuffer = ByteArray(64)
            while (!Thread.currentThread().isInterrupted) {
                val bytesRead = connection.bulkTransfer(
                    input.second,
                    sensorBuffer,
                    sensorBuffer.size,
                    500
                )
                if (bytesRead > 0 && sensorSignalIsTrue(sensorBuffer, bytesRead)) {
                    showStatus("Fluid detected. Stopping motor...")
                    val stopCommand = "0".toByteArray(Charsets.US_ASCII)
                    val stopResult = connection.bulkTransfer(
                        output.second,
                        stopCommand,
                        stopCommand.size,
                        2_000
                    )
                    showStatus(
                        if (stopResult == stopCommand.size) {
                            "Fluid detected. Motor stopped."
                        } else {
                            "Fluid detected, but motor stop signal failed."
                        }
                    )
                    return
                }
            }
        } catch (_: Exception) {
            showStatus("USB sensor communication failed")
        } finally {
            claimedInterfaces.asReversed().forEach { connection.releaseInterface(it) }
            connection.close()
        }
    }

    private fun sensorSignalIsTrue(data: ByteArray, length: Int): Boolean {
        if (length == 1 && data[0] == 1.toByte()) return true
        val signal = String(data, 0, length, Charsets.US_ASCII).trim()
        return signal.equals("true", ignoreCase = true) || signal == "1"
    }


    private fun UsbDevice.findBulkOutEndpoint() =
        (0 until interfaceCount)
            .asSequence()
            .map { getInterface(it) }
            .mapNotNull { usbInterface ->
                val endpoint = (0 until usbInterface.endpointCount)
                    .asSequence()
                    .map { usbInterface.getEndpoint(it) }
                    .firstOrNull {
                        it.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                            it.direction == UsbConstants.USB_DIR_OUT
                    }
                endpoint?.let { usbInterface to it }
            }
            .firstOrNull()

    private fun UsbDevice.findFluidSensorInEndpoint(): Pair<
        android.hardware.usb.UsbInterface,
        android.hardware.usb.UsbEndpoint
    >? =
        (0 until interfaceCount)
            .asSequence()
            .map { getInterface(it) }
            .mapNotNull { usbInterface ->
                val endpoint = (0 until usbInterface.endpointCount)
                    .asSequence()
                    .map { usbInterface.getEndpoint(it) }
                    .firstOrNull {
                        it.direction == UsbConstants.USB_DIR_IN &&
                            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK
                    }
                endpoint?.let { usbInterface to it }
            }
            .firstOrNull()

    @Suppress("UnspecifiedRegisterReceiverFlag")
    private fun registerPermissionReceiver() {
        val filter = IntentFilter(permissionAction)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(permissionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(permissionReceiver, filter)
        }
        receiverRegistered = true
    }

    private fun usbDeviceFrom(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }

    private fun showStatus(message: String) {
        runOnUiThread {
            if (::statusText.isInitialized) statusText.text = message
        }
    }

    override fun onDestroy() {
        if (receiverRegistered) unregisterReceiver(permissionReceiver)
        super.onDestroy()
    }
}
