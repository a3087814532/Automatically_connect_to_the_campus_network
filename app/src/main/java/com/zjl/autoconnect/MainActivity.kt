package com.zjl.autoconnect // 请确保这里的包名和你的项目一致
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.zjl.autoconnect.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val operators = mapOf(
        "校园网" to "", "电信" to "%40telecom", "移动" to "%40cmcc",
        "联通" to "%40unicom", "广电" to "%40sarft"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupSpinner()
        loadCredentials()
        updateUI()

        binding.btnSaveAndStart.setOnClickListener {
            saveCredentials()
            setMonitoringState(true)
            startMonitoringService()
            updateUI()
        }

        binding.btnStop.setOnClickListener {
            setMonitoringState(false)
            stopMonitoringService()
            updateUI()
        }
    }


    private fun startMonitoringService() {
        val intent = Intent(this, MonitoringService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun stopMonitoringService() {
        val intent = Intent(this, MonitoringService::class.java)
        stopService(intent)
    }

    private fun updateUI() {
        val prefs = getSharedPreferences("CampusNetPrefs", Context.MODE_PRIVATE)
        val isMonitoringEnabled = prefs.getBoolean("isMonitoringEnabled", false)
        if (isMonitoringEnabled) {
            binding.setupLayout.visibility = View.GONE
            binding.runningLayout.visibility = View.VISIBLE
        } else {
            binding.setupLayout.visibility = View.VISIBLE
            binding.runningLayout.visibility = View.GONE
        }
    }

    private fun setMonitoringState(isEnabled: Boolean) {
        val prefs = getSharedPreferences("CampusNetPrefs", Context.MODE_PRIVATE).edit()
        prefs.putBoolean("isMonitoringEnabled", isEnabled)
        prefs.apply()
        val status = if (isEnabled) "后台监控已开启" else "后台监控已关闭"
        Toast.makeText(this, status, Toast.LENGTH_SHORT).show()
    }

    private fun setupSpinner() {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, operators.keys.toList())
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerOperator.adapter = adapter
    }

    private fun saveCredentials() {
        val prefs = getSharedPreferences("CampusNetPrefs", Context.MODE_PRIVATE).edit()
        prefs.putString("username", binding.etUsername.text.toString())
        prefs.putString("password", binding.etPassword.text.toString())
        prefs.putInt("operator_pos", binding.spinnerOperator.selectedItemPosition)
        prefs.apply()
    }

    private fun loadCredentials() {
        val prefs = getSharedPreferences("CampusNetPrefs", Context.MODE_PRIVATE)
        binding.etUsername.setText(prefs.getString("username", ""))
        binding.etPassword.setText(prefs.getString("password", ""))
        binding.spinnerOperator.setSelection(prefs.getInt("operator_pos", 0))
    }
}