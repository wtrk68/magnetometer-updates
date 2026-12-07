package com.example.magnetometer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class HeatmapActivity : BaseActivity() {

    companion object {
        private const val CAMERA_REQ_CODE = 1001
        private const val DEFAULT_SENSOR_CENTER = 2048
        private const val MAX_GRID_SIZE = 20
    }

    private lateinit var previewView: PreviewView
    private lateinit var gridOverlay: GridOverlayView
    private lateinit var txtStatus: TextView
    private lateinit var txtProgress: TextView
    private lateinit var txtSensorValue: TextView
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var btnNext: Button
    private lateinit var btnCalibrate: Button
    private lateinit var etRows: EditText
    private lateinit var etCols: EditText

    private var cameraProvider: ProcessCameraProvider? = null

    private var gridRows = 5
    private var gridCols = 5
    private val totalCells: Int
        get() = gridRows * gridCols

    private var currentCell = 0
    private var scanState = ScanState.IDLE

    private var lastSensorValue = DEFAULT_SENSOR_CENTER
    private var baselineValue = DEFAULT_SENSOR_CENTER
    private var isCalibrated = false
    private var bleReady = false
    private var autoModeRequested = false

    private enum class ScanState {
        IDLE,
        SCANNING,
        STOPPED,
        COMPLETED
    }

    private val bleCallback = object : BluetoothLeService.DataCallback {
        override fun onDataReceived(line: String) {
            runOnUiThread {
                parseBleData(line)
            }
        }

        override fun onStateChanged(snapshot: BluetoothLeService.StatusSnapshot) {
            runOnUiThread {
                handleBleSnapshot(snapshot)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_rm3100_heatmap)

        previewView = findViewById(R.id.cameraPreview)
        gridOverlay = findViewById(R.id.gridOverlay)
        txtStatus = findViewById(R.id.txtStatus)
        txtProgress = findViewById(R.id.txtProgress)
        txtSensorValue = findViewById(R.id.txtSensorValue)
        btnStart = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStop)
        btnNext = findViewById(R.id.btnNext)
        btnCalibrate = findViewById(R.id.btnCalibrate)
        etRows = findViewById(R.id.etRows)
        etCols = findViewById(R.id.etCols)

        gridOverlay.resetGrid(gridRows, gridCols)
        txtSensorValue.text = getString(R.string.sensor_ut_value, 0f)
        setStatusDisconnected()
        updateProgress()
        renderControls()

        btnCalibrate.setOnClickListener { startCalibration() }
        btnStart.setOnClickListener { startScanning() }
        btnStop.setOnClickListener { stopScanning(manual = true) }
        btnNext.setOnClickListener { if (scanState == ScanState.SCANNING) recordCell() }

        checkCameraPermissionAndStart()
    }

    override fun onResume() {
        super.onResume()

        BluetoothMenuActivity.bleService?.setCallback(bleCallback)

        val snapshot = BluetoothMenuActivity.bleService?.getLastSnapshot()
        if (snapshot != null) {
            handleBleSnapshot(snapshot)
        } else {
            bleReady = false
            setStatusDisconnected()
        }

        renderControls()
    }

    override fun onPause() {
        super.onPause()

        BluetoothMenuActivity.bleService?.setCallback(null)

        if (autoModeRequested) {
            BluetoothMenuActivity.bleService?.sendData("AUTO_OFF")
            autoModeRequested = false
        }

        if (scanState == ScanState.SCANNING) {
            scanState = ScanState.STOPPED
            renderControls()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraProvider?.unbindAll()
    }

    private fun handleBleSnapshot(snapshot: BluetoothLeService.StatusSnapshot) {
        when (snapshot.state) {
            BluetoothLeService.ConnectionState.CONNECTING,
            BluetoothLeService.ConnectionState.DISCOVERING_SERVICES,
            BluetoothLeService.ConnectionState.ENABLING_NOTIFICATIONS,
            BluetoothLeService.ConnectionState.REQUESTING_MTU -> {
                bleReady = false
                txtStatus.text = snapshot.message
            }

            BluetoothLeService.ConnectionState.RECONNECTING -> {
                bleReady = false
                txtStatus.text = snapshot.message

                if (scanState == ScanState.SCANNING) {
                    scanState = ScanState.STOPPED
                }
            }

            BluetoothLeService.ConnectionState.READY -> {
                bleReady = true
                txtStatus.text = "BLE hazır"

                if (scanState == ScanState.SCANNING && !autoModeRequested) {
                    BluetoothMenuActivity.bleService?.sendData("AUTO_ON")
                    autoModeRequested = true
                }
            }

            BluetoothLeService.ConnectionState.DISCONNECTED -> {
                bleReady = false
                autoModeRequested = false
                txtStatus.text = getString(R.string.ble_disconnected_warning)

                if (scanState == ScanState.SCANNING) {
                    scanState = ScanState.STOPPED
                }
            }

            BluetoothLeService.ConnectionState.ERROR -> {
                bleReady = false
                autoModeRequested = false
                txtStatus.text = snapshot.message

                if (scanState == ScanState.SCANNING) {
                    scanState = ScanState.STOPPED
                }
            }
        }

        renderControls()
    }

    private fun parseBleData(data: String) {
        try {
            val parts = data.trim().split(",")
            if (parts.isEmpty()) return

            val value = parts[0].trim().toIntOrNull() ?: return
            if (value !in 0..4095) return

            lastSensorValue = value

            val microTesla = if (isCalibrated) {
                sensorToMicroTesla(lastSensorValue - baselineValue)
            } else {
                sensorToMicroTesla(value - DEFAULT_SENSOR_CENTER)
            }

            txtSensorValue.text = getString(R.string.sensor_ut_value, microTesla)

        } catch (_: Exception) {
        }
    }

    private fun sensorToMicroTesla(diff: Int): Float {
        return (diff / 2048f) * 100f
    }

    private fun startCalibration() {
        if (!bleReady) {
            Toast.makeText(this, "Önce BLE bağlantısı hazır olmalı", Toast.LENGTH_SHORT).show()
            return
        }

        if (scanState == ScanState.SCANNING) {
            Toast.makeText(
                this,
                getString(R.string.error_stop_scan_first),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        BluetoothMenuActivity.bleService?.sendData("CALIBRATE")

        baselineValue = lastSensorValue
        isCalibrated = true

        val baselineUt = sensorToMicroTesla(baselineValue - DEFAULT_SENSOR_CENTER)
        txtStatus.text = getString(R.string.calibration_done, baselineUt)

        Toast.makeText(
            this,
            getString(R.string.calibration_success),
            Toast.LENGTH_SHORT
        ).show()

        renderControls()
    }

    private fun startScanning() {
        if (!bleReady) {
            Toast.makeText(this, "BLE cihazı hazır değil", Toast.LENGTH_SHORT).show()
            return
        }

        if (!isCalibrated) {
            Toast.makeText(
                this,
                getString(R.string.error_calibrate_first),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val r = etRows.text.toString().trim().toIntOrNull()
        val c = etCols.text.toString().trim().toIntOrNull()

        if (r == null || c == null || r < 1 || c < 1 || r > MAX_GRID_SIZE || c > MAX_GRID_SIZE) {
            Toast.makeText(
                this,
                getString(R.string.error_invalid_grid),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        gridRows = r
        gridCols = c
        currentCell = 0
        scanState = ScanState.SCANNING
        autoModeRequested = true

        gridOverlay.resetGrid(gridRows, gridCols)
        updateProgress()
        txtStatus.text = getString(R.string.status_ar_scanning)
        renderControls()

        BluetoothMenuActivity.bleService?.sendData("AUTO_ON")
    }

    private fun stopScanning(manual: Boolean) {
        if (scanState != ScanState.SCANNING && manual) {
            renderControls()
            return
        }

        if (autoModeRequested) {
            BluetoothMenuActivity.bleService?.sendData("AUTO_OFF")
            autoModeRequested = false
        }

        scanState = if (currentCell >= totalCells && totalCells > 0) {
            ScanState.COMPLETED
        } else {
            ScanState.STOPPED
        }

        txtStatus.text = if (scanState == ScanState.COMPLETED) {
            getString(R.string.scan_complete)
        } else {
            getString(R.string.status_stopped)
        }

        renderControls()
    }

    private fun recordCell() {
        if (scanState != ScanState.SCANNING) return

        if (currentCell >= totalCells) {
            stopScanning(manual = false)
            Toast.makeText(
                this,
                getString(R.string.scan_complete),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val diff = lastSensorValue - baselineValue
        val microTesla = sensorToMicroTesla(diff)

        gridOverlay.fillCell(currentCell, microTesla)
        currentCell++
        updateProgress()

        if (currentCell >= totalCells) {
            stopScanning(manual = false)
            Toast.makeText(
                this,
                getString(R.string.all_cells_complete),
                Toast.LENGTH_LONG
            ).show()
        } else {
            txtStatus.text = getString(R.string.cell_recorded, currentCell, microTesla)
        }

        renderControls()
    }

    private fun renderControls() {
        val canStart = bleReady && isCalibrated && scanState != ScanState.SCANNING
        val canCalibrate = bleReady && scanState != ScanState.SCANNING
        val canStop = scanState == ScanState.SCANNING
        val canNext = scanState == ScanState.SCANNING

        btnStart.isEnabled = canStart
        btnCalibrate.isEnabled = canCalibrate
        btnStop.isEnabled = canStop
        btnNext.isEnabled = canNext

        etRows.isEnabled = scanState != ScanState.SCANNING
        etCols.isEnabled = scanState != ScanState.SCANNING
    }

    private fun updateProgress() {
        txtProgress.text = getString(R.string.progress_cells, currentCell, totalCells)
    }

    private fun checkCameraPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                CAMERA_REQ_CODE
            )
        } else {
            startCamera()
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                cameraProvider?.unbindAll()
                cameraProvider?.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview
                )
            } catch (e: Exception) {
                txtStatus.text = getString(R.string.error_camera_failed)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setStatusDisconnected() {
        txtStatus.text = getString(R.string.ble_disconnected_warning)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == CAMERA_REQ_CODE &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            Toast.makeText(
                this,
                getString(R.string.error_camera_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}