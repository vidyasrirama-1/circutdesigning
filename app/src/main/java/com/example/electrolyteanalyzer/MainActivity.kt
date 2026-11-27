package com.example.electrolyteanalyzer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.app.Activity

class MainActivity : Activity() {
    private lateinit var usbManager: UsbManager
    private lateinit var statusText: TextView
    private var pendingCommand: String? = null
    private var selectedSampleType: String? = null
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
                pendingCommand?.let { sendValue(device, it) }
            } else {
                showStatus("USB permission denied")
            }
            pendingCommand = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        buildWelcomeScreen()
        registerPermissionReceiver()
    }

    private fun buildWelcomeScreen() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            contentDescription = "Electrolyte Analyzer logo"
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        content.addView(
            logo,
            LinearLayout.LayoutParams(dp(200), dp(200)).apply {
                bottomMargin = dp(24)
            }
        )

        val title = TextView(this).apply {
            text = "Electrolyte Analyzer"
            textSize = 28f
            gravity = Gravity.CENTER
        }
        content.addView(title)

        val startButton = Button(this).apply {
            text = "Start"
            textSize = 20f
            contentDescription = "Start analyzer"
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(33, 100, 180)
            )
            setTextColor(android.graphics.Color.WHITE)
            setOnClickListener { buildAnalyzeSampleScreen() }
        }
        content.addView(
            startButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            ).apply {
                topMargin = dp(32)
            }
        )

        setContentView(content)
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

    private fun buildSampleTypeScreen() {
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
            text = "Select Sample Type"
            textSize = 26f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }
        content.addView(title)

        listOf(
            "Serum-Plasma",
            "Urine",
            "Whole Blood",
            "Quality Control",
            "Micro Mode",
            "Dilution"
        ).forEach { sampleType ->
            val sampleButton = Button(this).apply {
                text = sampleType
                textSize = 18f
                contentDescription = "Select $sampleType"
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    android.graphics.Color.rgb(33, 100, 180)
                )
                setTextColor(android.graphics.Color.WHITE)
                setOnClickListener {
                    selectedSampleType = sampleType
                    buildProbeInstructionScreen()
                }
            }
            content.addView(
                sampleButton,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(52)
                ).apply { bottomMargin = dp(8) }
            )
        }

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
            text = "Lift the sample probe and place the sample under the sample probe"
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(32))
        }
        content.addView(instruction)

        val continueButton = Button(this).apply {
            text = "Continue"
            textSize = 20f
            contentDescription = "Continue to analyzer controls"
            backgroundTintList = android.content.res.ColorStateList.valueOf(
                android.graphics.Color.rgb(33, 100, 180)
            )
            setTextColor(android.graphics.Color.WHITE)
            setOnClickListener { buildControlsScreen() }
        }
        content.addView(
            continueButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            )
        )

        setContentView(content)
    }

    private fun buildControlsScreen() {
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
            text = selectedSampleType?.let { "Electrolyte Analyzer — $it" }
                ?: "Electrolyte Analyzer"
            textSize = 24f
            gravity = Gravity.CENTER
        }
        content.addView(title)

        statusText = TextView(this).apply {
            text = "Connect the analyzer using USB"
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 24)
        }
        content.addView(statusText)

        listOf(
            "0" to "Stop",
            "1" to "Fast",
            "2" to "Slow",
            "A" to "AIR",
            "B" to "CALB",
            "C" to "CALA"
        ).forEach { (command, label) ->
            val button = Button(this).apply {
                text = command
                textSize = 22f
                isEnabled = true
                isClickable = true
                contentDescription = "$label, send $command to analyzer"
                setOnClickListener { sendSelection(command) }
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    android.graphics.Color.rgb(33, 100, 180)
                )
                setTextColor(android.graphics.Color.WHITE)
            }
            content.addView(
                button,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(2) }
            )

            val labelText = TextView(this).apply {
                text = label
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(android.graphics.Color.DKGRAY)
            }
            content.addView(
                labelText,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            )
        }

        val exitButton = Button(this).apply {
            text = "Exit"
            textSize = 18f
            contentDescription = "Exit the app"
            setOnClickListener { finish() }
        }
        content.addView(
            exitButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        setContentView(content)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun sendSelection(command: String) {
        val device = usbManager.deviceList.values.firstOrNull()
        if (device == null) {
            showStatus("No USB device found")
            return
        }

        if (usbManager.hasPermission(device)) {
            sendValue(device, command)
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

    private fun sendValue(device: UsbDevice, command: String) {
        val target = device.findBulkOutEndpoint()
        if (target == null) {
            showStatus("USB device has no bulk OUT endpoint")
            return
        }

        val (usbInterface, endpoint) = target
        val connection: UsbDeviceConnection? = usbManager.openDevice(device)
        if (connection == null) {
            showStatus("Could not open USB device")
            return
        }

        try {
            if (!connection.claimInterface(usbInterface, true)) {
                showStatus("Could not claim USB interface")
                return
            }
            try {
                val payload = command.toByteArray(Charsets.US_ASCII)
                val bytesSent = connection.bulkTransfer(endpoint, payload, payload.size, 2_000)
                if (bytesSent == payload.size) {
                    showStatus("Sent $command to analyzer")
                } else {
                    showStatus("USB send failed")
                }
            } finally {
                connection.releaseInterface(usbInterface)
            }
        } finally {
            connection.close()
        }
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
        statusText.text = message
    }

    override fun onDestroy() {
        if (receiverRegistered) unregisterReceiver(permissionReceiver)
        super.onDestroy()
    }
}
