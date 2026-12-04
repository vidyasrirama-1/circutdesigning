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
    private var probeSensorMessageText: TextView? = null
    private var probeInstructionTitle: TextView? = null
    private var probeYesButton: Button? = null
    private var probeNoButton: Button? = null
    private var probeMonitorThread: Thread? = null
    private var probePlacementVerified = false
    @Volatile private var waitingForProbeSignal = false
    @Volatile private var motorRunning = false
    @Volatile private var stopMotorRequested = false
    @Volatile private var analysisSimulationActive = false
    @Volatile private var analysisSequenceRunning = false
    private var aspiratingBackButton: Button? = null
    private var restorePatientDetailsOnBack = false
    private var receiverRegistered = false
    private var usbDeviceReceiverRegistered = false
    @Volatile private var probeCheckRequested = false

    private val permissionAction = "com.example.electrolyteanalyzer.USB_PERMISSION"

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != permissionAction) return
            val device = usbDeviceFrom(intent) ?: run {
                showStatus("USB device unavailable")
                return
            }
            if (usbManager.hasPermission(device)) {
                when (pendingCommand) {
                    "2" -> startMotorAndMonitorAsync(device)
                    "ANALYSIS" -> startMotorAndMonitorAsync(device, targetFluidSignal = "10", analysisRun = true)
                    "PROBE_SENSOR" -> {
                        if (probeCheckRequested) startProbeSensorMonitorAsync(device)
                    }
                }
            } else if (pendingCommand == "PROBE_SENSOR") {
                showProbeStatusResult(null, "USB permission denied")
            } else {
                showStatus("USB permission denied")
                runOnUiThread { aspiratingBackButton?.isEnabled = true }
            }
            pendingCommand = null
        }
    }

    private val usbDeviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != UsbManager.ACTION_USB_DEVICE_ATTACHED || !probeCheckRequested) return
            val device = usbDeviceFrom(intent)
                ?: usbManager.deviceList.values.firstOrNull()
                ?: return
            requestOrStartProbeSensorCheck(device)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        loadPatientDetails()
        buildAnalyzeSampleScreen()
        registerPermissionReceiver()
        registerUsbDeviceReceiver()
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
        if (restorePatientDetailsOnBack) {
            idField.setText(patientId.orEmpty())
            ageField.setText(patientAge.orEmpty())
        }
        val nameField = addInput(
            "Patient Name",
            "Enter patient name",
            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        if (restorePatientDetailsOnBack) nameField.setText(patientName.orEmpty())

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
        if (restorePatientDetailsOnBack) {
            when (patientSex) {
                "Male" -> maleOption.isChecked = true
                "Female" -> femaleOption.isChecked = true
            }
        }
        restorePatientDetailsOnBack = false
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
            setText(getSharedPreferences("qc_details", Context.MODE_PRIVATE)
                .getString("qc_file_id", ""))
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
        probePlacementVerified = false
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "Lift the sample probe"
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }
        probeInstructionTitle = title
        content.addView(title)

        probeSensorMessageText = TextView(this).apply {
            text = ""
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(24))
        }
        content.addView(probeSensorMessageText)

        statusText = TextView(this).apply {
            text = "Press Yes after lifting the sample probe."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }
        content.addView(statusText)

        probeYesButton = Button(this).apply {
            text = "Yes"
            textSize = 20f
            isEnabled = true
            contentDescription = "Check probe sensor status"
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(33, 100, 180)
            )
            setTextColor(android.graphics.Color.WHITE)
            setOnClickListener {
                if (probePlacementVerified) {
                    stopProbeSensorMonitor()
                    buildAspiratingScreen()
                    sendSelection()
                } else {
                    val device = usbManager.deviceList.values.firstOrNull()
                    if (device == null) {
                        // Hardware-free test: simulate the probe's true/open signal.
                        showProbeStatusResult(1, simulated = true)
                    } else {
                        checkProbeSensorStatus()
                    }
                }
            }
        }
        content.addView(
            probeYesButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            )
        )

        probeNoButton = Button(this).apply {
            text = "No"
            textSize = 18f
            contentDescription = "Simulate a false probe sensor signal for testing"
            setOnClickListener {
                stopProbeSensorMonitor()
                showProbeStatusResult(0, simulated = true)
            }
        }
        content.addView(
            probeNoButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
            ).apply { topMargin = dp(8) }
        )

        val backButton = Button(this).apply {
            text = "Back"
            textSize = 18f
            contentDescription = "Return to the previous screen"
            setOnClickListener {
                stopProbeSensorMonitor()
                if (selectedSampleType == "Quality Control") {
                    buildQcFileIdScreen()
                } else {
                    restorePatientDetailsOnBack = true
                    buildPatientDetailsScreen()
                }
            }
        }
        content.addView(
            backButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
            ).apply { topMargin = dp(8) }
        )

        setContentView(content)
    }

    private fun checkProbeSensorStatus() {
        probePlacementVerified = false
        probeCheckRequested = true
        probeSensorMessageText?.text = ""
        probeYesButton?.isEnabled = false
        showStatus("Checking probe sensor status...")

        val device = usbManager.deviceList.values.firstOrNull()
        if (device == null) {
            showStatus("Waiting for the USB analyzer to be connected...")
            return
        }
        requestOrStartProbeSensorCheck(device)
    }

    private fun requestOrStartProbeSensorCheck(device: UsbDevice) {
        if (!probeCheckRequested) return
        if (usbManager.hasPermission(device)) {
            showStatus("USB connected. Reading probe sensor status...")
            startProbeSensorMonitorAsync(device)
            return
        }

        pendingCommand = "PROBE_SENSOR"
        val permissionIntent = PendingIntent.getBroadcast(
            this,
            0,
            Intent(permissionAction).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        usbManager.requestPermission(device, permissionIntent)
        showStatus("Allow USB access to check the probe sensor")
    }

    private fun startProbeSensorMonitorAsync(device: UsbDevice) {
        if (probeMonitorThread?.isAlive == true) return
        waitingForProbeSignal = true
        probeMonitorThread = Thread {
            var probeStatus: Int? = null
            var errorMessage: String? = null
            val input = device.findFluidSensorInEndpoint()

            if (input == null) {
                errorMessage = "USB device has no probe sensor input endpoint"
            } else {
                val connection = usbManager.openDevice(device)
                if (connection == null) {
                    errorMessage = "Could not open USB device"
                } else {
                    var claimed = false
                    try {
                        if (!connection.claimInterface(input.first, true)) {
                            errorMessage = "Could not claim probe sensor interface"
                        } else {
                            claimed = true
                            val sensorBuffer = ByteArray(64)
                            while (
                                waitingForProbeSignal &&
                                probeCheckRequested &&
                                probeStatus == null &&
                                !Thread.currentThread().isInterrupted
                            ) {
                                val bytesRead = connection.bulkTransfer(
                                    input.second,
                                    sensorBuffer,
                                    sensorBuffer.size,
                                    500
                                )
                                if (bytesRead > 0) {
                                    probeStatus = readProbeSensorStatus(sensorBuffer, bytesRead)
                                    if (probeStatus != null) probeCheckRequested = false
                                }
                            }
                        }
                    } catch (_: Exception) {
                        errorMessage = "Probe sensor communication failed"
                    } finally {
                        if (claimed) connection.releaseInterface(input.first)
                        connection.close()
                    }
                }
            }

            waitingForProbeSignal = false
            if (probeStatus != null || errorMessage != null) {
                runOnUiThread {
                    showProbeStatusResult(probeStatus, errorMessage)
                }
            }
        }.also { it.start() }
    }

    private fun showProbeStatusResult(
        status: Int?,
        errorMessage: String? = null,
        simulated: Boolean = false
    ) {
        probeCheckRequested = false
        probePlacementVerified = status == 1
        probeInstructionTitle?.visibility =
            if (status == 1) android.view.View.GONE else android.view.View.VISIBLE
        probeSensorMessageText?.text = when (status) {
            1 -> "Place the probe sensor into the sample tube"
            0 -> "Probe sensor status: 0. The probe remains closed."
            else -> errorMessage ?: "No probe sensor status received. Press Yes to check again."
        }
        statusText.text = when {
            simulated && status == 1 -> "Test mode: simulated probe signal true."
            simulated && status == 0 -> "Test mode: simulated probe signal false."
            status == 1 -> "Probe sensor status: 1 (open)"
            status == 0 -> "Lift the probe and press Yes to check again."
            else -> errorMessage ?: "Press Yes to check again."
        }
        probeYesButton?.text = if (status == 1) "Yes" else "Check Again"
        probeYesButton?.contentDescription =
            if (status == 1) "Confirm the sample probe is in the sample tube"
            else "Check probe sensor status again"
        probeYesButton?.isEnabled = true
    }

    private fun stopProbeSensorMonitor() {
        probeCheckRequested = false
        waitingForProbeSignal = false
        probeMonitorThread?.interrupt()
        probeMonitorThread = null
    }

    private fun readProbeSensorStatus(data: ByteArray, length: Int): Int? {
        if (length == 1) {
            when (data[0]) {
                0.toByte() -> return 0
                1.toByte() -> return 1
            }
        }
        return when (String(data, 0, length, Charsets.US_ASCII).trim().lowercase()) {
            "0", "false" -> 0
            "1", "true" -> 1
            else -> null
        }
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

        if (usbManager.deviceList.isEmpty()) {
            val simulatorButton = Button(this).apply {
                text = "Simulate Sample Detected"
                contentDescription = "Simulate the sample reaching the fluid sensor"
                setOnClickListener { handleFluidSensorSignal() }
            }
            content.addView(
                simulatorButton,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(52)
                ).apply { topMargin = dp(24) }
            )
        }

        aspiratingBackButton = Button(this).apply {
            text = "Back"
            textSize = 18f
            isEnabled = false
            contentDescription = "Stop aspiration and return to probe status"
            setOnClickListener {
                if (motorRunning && usbManager.deviceList.isEmpty()) {
                    motorRunning = false
                    showStatus("Test mode: simulated motor stopped.")
                    buildProbeInstructionScreen()
                } else if (motorRunning) {
                    isEnabled = false
                    stopMotorRequested = true
                    showStatus("Stopping motor before returning...")
                } else {
                    buildProbeInstructionScreen()
                }
            }
        }
        content.addView(
            aspiratingBackButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
            ).apply { topMargin = dp(24) }
        )
        setContentView(content)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun sendSelection() {
        val command = "2"
        val device = usbManager.deviceList.values.firstOrNull()
        if (device == null) {
            // Hardware-free test mode: model the motor as running until the simulated sensor says 11.
            motorRunning = true
            stopMotorRequested = false
            showStatus("Test mode: simulated motor running; waiting for fluid sensor signal...")
            aspiratingBackButton?.isEnabled = true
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

    private fun startMotorAndMonitorAsync(
        device: UsbDevice,
        targetFluidSignal: String = "11",
        analysisRun: Boolean = false
    ) {
        stopMotorRequested = false
        motorRunning = false
        Thread { startMotorAndMonitor(device, targetFluidSignal, analysisRun) }.start()
    }

    private fun startMotorAndMonitor(
        device: UsbDevice,
        targetFluidSignal: String,
        analysisRun: Boolean
    ) {
        val output = device.findBulkOutEndpoint()
        val input = device.findFluidSensorInEndpoint()
        if (output == null) {
            showStatus("USB device has no bulk OUT endpoint")
            runOnUiThread { aspiratingBackButton?.isEnabled = true }
            return
        }
        if (input == null) {
            showStatus("USB device has no fluid sensor input endpoint")
            runOnUiThread { aspiratingBackButton?.isEnabled = true }
            return
        }

        val connection = usbManager.openDevice(device)
        if (connection == null) {
            showStatus("Could not open USB device")
            runOnUiThread { aspiratingBackButton?.isEnabled = true }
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
                    runOnUiThread { aspiratingBackButton?.isEnabled = true }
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
                runOnUiThread { aspiratingBackButton?.isEnabled = true }
                return
            }

            motorRunning = true
            runOnUiThread { aspiratingBackButton?.isEnabled = true }
            showStatus("Motor running. Waiting for fluid sensor...")
            val sensorBuffer = ByteArray(64)
            var fluidDetected = false
            while (!Thread.currentThread().isInterrupted) {
                if (stopMotorRequested || fluidDetected) {
                    showStatus(
                        if (stopMotorRequested) "Stopping motor before returning..."
                        else "Sensor condition met. Stopping the motor..."
                    )
                    val stopCommand = "0".toByteArray(Charsets.US_ASCII)
                    val stopResult = connection.bulkTransfer(
                        output.second,
                        stopCommand,
                        stopCommand.size,
                        2_000
                    )
                    if (stopResult == stopCommand.size) {
                        motorRunning = false
                        if (stopMotorRequested) {
                            stopMotorRequested = false
                            showStatus("Motor stopped. Returning to the previous screen...")
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    if (analysisRun) buildRemoveSampleScreen()
                                    else buildProbeInstructionScreen()
                                }
                            }
                        } else if (analysisRun) {
                            runCalASequence(connection, output.second, input.second)
                            return
                        } else {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) buildRemoveSampleScreen()
                            }
                        }
                        return
                    }
                    showStatus("Motor stop signal failed; retrying...")
                    continue
                }

                val bytesRead = connection.bulkTransfer(
                    input.second,
                    sensorBuffer,
                    sensorBuffer.size,
                    500
                )
                if (bytesRead > 0 && readFluidSensorSignal(sensorBuffer, bytesRead) == targetFluidSignal) {
                    fluidDetected = true
                }
            }
        } catch (_: Exception) {
            if (motorRunning) {
                val stopCommand = "0".toByteArray(Charsets.US_ASCII)
                val stopResult = connection.bulkTransfer(
                    output.second,
                    stopCommand,
                    stopCommand.size,
                    2_000
                )
                if (stopResult == stopCommand.size) motorRunning = false
            }
            showStatus("USB sensor communication failed")
            runOnUiThread { aspiratingBackButton?.isEnabled = !motorRunning }
        } finally {
            if (analysisRun) {
                if (motorRunning) {
                    motorRunning = !sendMotorCommand(connection, output.second, "0")
                }
                analysisSequenceRunning = false
            }
            claimedInterfaces.asReversed().forEach { connection.releaseInterface(it) }
            connection.close()
        }
    }

    private fun sendMotorCommand(
        connection: android.hardware.usb.UsbDeviceConnection,
        endpoint: android.hardware.usb.UsbEndpoint,
        command: String
    ): Boolean {
        val bytes = command.toByteArray(Charsets.US_ASCII)
        return connection.bulkTransfer(endpoint, bytes, bytes.size, 2_000) == bytes.size
    }

    private fun waitForFluidSensorSignal(
        connection: android.hardware.usb.UsbDeviceConnection,
        endpoint: android.hardware.usb.UsbEndpoint,
        expectedSignal: String
    ): Boolean {
        val buffer = ByteArray(64)
        while (!Thread.currentThread().isInterrupted && !stopMotorRequested) {
            val length = connection.bulkTransfer(endpoint, buffer, buffer.size, 500)
            if (length > 0 && readFluidSensorSignal(buffer, length) == expectedSignal) {
                return true
            }
        }
        return false
    }

    private fun waitCalASequenceDelay(durationMs: Long): Boolean {
        val endTime = System.currentTimeMillis() + durationMs
        while (System.currentTimeMillis() < endTime) {
            if (Thread.currentThread().isInterrupted || stopMotorRequested) return false
            Thread.sleep(minOf(10L, endTime - System.currentTimeMillis()))
        }
        return !stopMotorRequested && !Thread.currentThread().isInterrupted
    }

    private fun runCalASequence(
        connection: android.hardware.usb.UsbDeviceConnection,
        output: android.hardware.usb.UsbEndpoint,
        input: android.hardware.usb.UsbEndpoint
    ) {
        fun cancelAndReturn() {
            sendMotorCommand(connection, output, "0")
            motorRunning = false
            stopMotorRequested = false
            runOnUiThread {
                if (!isFinishing && !isDestroyed) buildRemoveSampleScreen()
            }
        }

        fun send(command: String): Boolean {
            if (stopMotorRequested) {
                cancelAndReturn()
                return false
            }
            if (!sendMotorCommand(connection, output, command)) {
                val stopped = sendMotorCommand(connection, output, "0")
                motorRunning = !stopped
                showStatus("Motor control command failed")
                return false
            }
            motorRunning = command != "0"
            return true
        }

        fun waitFor(signal: String): Boolean {
            val received = waitForFluidSensorSignal(connection, input, signal)
            if (!received && stopMotorRequested) cancelAndReturn()
            return received
        }

        if (!waitCalASequenceDelay(400) || !send("C")) {
            if (stopMotorRequested) cancelAndReturn()
            return
        }
        if (!waitCalASequenceDelay(50) || !send("1")) {
            if (stopMotorRequested) cancelAndReturn()
            return
        }
        if (!waitFor("11") || !send("A")) return
        if (!waitFor("10") || !send("C")) return
        if (!waitFor("11") || !send("0") || !send("A") || !send("2")) return

        runOnUiThread {
            if (!isFinishing && !isDestroyed && ::statusText.isInitialized) {
                statusText.text = "Wait for Cal A reading"
            }
        }

        if (!waitFor("10") || !send("0")) return
        if (!waitCalASequenceDelay(400) || !send("1")) {
            if (stopMotorRequested) cancelAndReturn()
            return
        }
        if (!waitCalASequenceDelay(200) || !send("0")) {
            if (stopMotorRequested) cancelAndReturn()
        }
    }

    private fun readFluidSensorSignal(data: ByteArray, length: Int): String? =
        String(data, 0, length, Charsets.US_ASCII)
            .trim()
            .filterNot(Char::isWhitespace)
            .takeIf { it == "10" || it == "11" || it == "00" }

    private fun handleFluidSensorSignal() {
        // Test mode simulates sensor detection; no USB command is sent.
        motorRunning = false
        showStatus("Test mode: sample detected; motor stopped.")
        buildRemoveSampleScreen()
    }

    private fun buildRemoveSampleScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        val instruction = TextView(this).apply {
            text = "Remove the sample tube and close the sample probe"
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        }
        content.addView(instruction)
        val confirmation = TextView(this).apply {
            text = "After closing the sample probe, press Yes."
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }
        content.addView(confirmation)
        val yesButton = Button(this).apply {
            text = "Yes"
            setOnClickListener { startAnalysisSequence() }
        }
        content.addView(
            yesButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
            )
        )
        val backButton = Button(this).apply {
            text = "Back"
            contentDescription = "Return to the probe instruction screen"
            setOnClickListener {
                analysisSimulationActive = false
                motorRunning = false
                buildProbeInstructionScreen()
            }
        }
        content.addView(
            backButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
            ).apply { topMargin = dp(8) }
        )
        setContentView(content)
    }

    private fun startAnalysisSequence() {
        analysisSequenceRunning = true
        buildAnalysisProgressScreen()
        val device = usbManager.deviceList.values.firstOrNull()
        if (device == null) {
            motorRunning = true
            analysisSimulationActive = true
            statusText.text = "Sample analyzing is progressing please wait"
            simulateCalASequence()
            return
        }

        analysisSimulationActive = false
        if (usbManager.hasPermission(device)) {
            startMotorAndMonitorAsync(
                device,
                targetFluidSignal = "10",
                analysisRun = true
            )
        } else {
            pendingCommand = "ANALYSIS"
            val permissionIntent = PendingIntent.getBroadcast(
                this,
                0,
                Intent(permissionAction).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            usbManager.requestPermission(device, permissionIntent)
            showStatus("Allow USB access to continue sample analysis")
        }
    }

    private fun simulateCalASequence() {
        Thread {
            fun pause(durationMs: Long): Boolean {
                return try {
                    Thread.sleep(durationMs)
                    analysisSimulationActive
                } catch (_: InterruptedException) {
                    false
                }
            }

            // Simulate the initial fluid 10, stop 0, then the Cal A command/sensor sequence.
            if (!pause(500)) return@Thread
            motorRunning = false
            if (!pause(400)) return@Thread
            motorRunning = true // Simulated C, then 50 ms valve stabilization.
            if (!pause(50)) return@Thread
            if (!analysisSimulationActive) return@Thread
            // Simulated command 1, then sensor statuses 11, 10, and 11.
            if (!pause(500) || !pause(500) || !pause(500)) return@Thread
            // Simulate commands 0, A, and 2.
            motorRunning = true
            runOnUiThread {
                if (analysisSimulationActive && !isFinishing && !isDestroyed) {
                    statusText.text = "Wait for Cal A reading"
                }
            }
            // Simulate fluid 10, stop 0, 400 ms read, command 1 for 200 ms, then 0.
            if (!pause(500)) return@Thread
            motorRunning = false
            if (!pause(400) || !analysisSimulationActive) return@Thread
            motorRunning = true
            if (!pause(200) || !analysisSimulationActive) return@Thread
            motorRunning = false
            analysisSimulationActive = false
            analysisSequenceRunning = false
        }.start()
    }

    private fun buildAnalysisProgressScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        statusText = TextView(this).apply {
            text = "Sample analyzing is progressing please wait"
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(24))
        }
        content.addView(statusText)
        val backButton = Button(this).apply {
            text = "Back"
            contentDescription = "Return to the sample tube and probe instructions"
            setOnClickListener {
                if (usbManager.deviceList.isEmpty()) {
                    analysisSimulationActive = false
                    analysisSequenceRunning = false
                    motorRunning = false
                    buildRemoveSampleScreen()
                } else if (pendingCommand == "ANALYSIS") {
                    pendingCommand = null
                    analysisSequenceRunning = false
                    buildRemoveSampleScreen()
                } else if (analysisSequenceRunning) {
                    isEnabled = false
                    stopMotorRequested = true
                    showStatus("Stopping the motor before returning...")
                } else {
                    buildRemoveSampleScreen()
                }
            }
        }
        content.addView(
            backButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52)
            )
        )
        setContentView(content)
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

    @Suppress("UnspecifiedRegisterReceiverFlag")
    private fun registerUsbDeviceReceiver() {
        val filter = IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbDeviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(usbDeviceReceiver, filter)
        }
        usbDeviceReceiverRegistered = true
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
        stopMotorRequested = true
        stopProbeSensorMonitor()
        if (receiverRegistered) unregisterReceiver(permissionReceiver)
        if (usbDeviceReceiverRegistered) unregisterReceiver(usbDeviceReceiver)
        super.onDestroy()
    }
}
