package com.zjl.autoconnect // 请确保这里的包名和你的项目一致

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MonitoringService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var connectivityManager: ConnectivityManager
    private var isLoginInProgress = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            super.onAvailable(network)
            Log.d("MonitoringService", "Network available: $network")
            handleNetworkChange(network)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            super.onCapabilitiesChanged(network, caps)
            Log.d("MonitoringService", "Network capabilities changed for $network")
            handleNetworkChange(network)
        }

        override fun onLost(network: Network) {
            super.onLost(network)
            Log.d("MonitoringService", "Network lost: $network")
            updatePersistentNotification("校园网助手正在后台监控...")
        }
    }

    /**
     * [终极版] 不再识别SSID，只要是需要认证的Wi-Fi就尝试登录
     */
    private fun handleNetworkChange(network: Network) {
        if (isLoginInProgress) {
            Log.d("MonitoringService", "Login is already in progress. Ignoring.")
            return
        }

        val caps = connectivityManager.getNetworkCapabilities(network) ?: return

        // 只要是Wi-Fi连接
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            Log.d("MonitoringService", "Wi-Fi connected.")

            val needsLogin = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

            // 只要需要登录，就执行登录流程
            if (needsLogin) {
                isLoginInProgress = true
                updatePersistentNotification("检测到Wi-Fi需要认证，正在尝试登录...")
                serviceScope.launch {
                    executeLoginOnNetwork(network)
                    isLoginInProgress = false
                }
            } else {
                Log.d("MonitoringService", "Wi-Fi network is already validated.")
                updatePersistentNotification("已连接到Wi-Fi (无需认证)")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannels()
        startForeground(NOTIFICATION_ID, createPersistentNotification("校园网助手正在后台监控..."))

        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        // [修改] 请求更广泛的网络变化，而不是只针对Wi-Fi
        val request = NetworkRequest.Builder().build()
        connectivityManager.registerNetworkCallback(request, networkCallback)

        Log.d("MonitoringService", "Service started and network callback registered.")
        return START_STICKY
    }

    // ... 其他所有函数保持不变 ...
    // 为了完整性，我将它们也放在下面

    override fun onDestroy() {
        super.onDestroy()
        connectivityManager.unregisterNetworkCallback(networkCallback)
        serviceScope.cancel()
        Log.d("MonitoringService", "Service destroyed and callback unregistered.")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "CampusNetServiceChannel"
        const val NOTIFICATION_ID = 1
        const val RESULT_CHANNEL_ID = "CampusNetResultChannel"
        const val RESULT_NOTIFICATION_ID = 2
    }

    private fun executeLoginOnNetwork(network: Network) {
        var connection: HttpURLConnection? = null
        try {
            val prefs = getSharedPreferences("CampusNetPrefs", Context.MODE_PRIVATE)
            val username = prefs.getString("username", "")!!
            val password = prefs.getString("password", "")!!
            val operatorPos = prefs.getInt("operator_pos", 0)
            val operators = mapOf(
                "校园网" to "", "电信" to "%40telecom", "移动" to "%40cmcc",
                "联通" to "%40unicom", "广电" to "%40sarft"
            )
            val operatorSuffix = operators.values.toList()[operatorPos]
            val fullUsername = URLEncoder.encode(username + operatorSuffix, "UTF-8")
            val encodedPassword = URLEncoder.encode(password, "UTF-8")

            val urlString = "http://192.168.110.1:801/eportal/portal/login?callback=dr1003&login_method=1&user_account=$fullUsername&user_password=$encodedPassword&wlan_user_ipv6=&wlan_user_mac=000000000000&wlan_ac_ip=&wlan_ac_name=&jsVersion=4.1.3&terminal_type=1&lang=zh-cn&v=2232&lang=zh"

            val url = URL(urlString)
            connection = network.openConnection(url) as HttpURLConnection
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.requestMethod = "GET"

            val responseCode = connection.responseCode
            val inputStream = if (responseCode == HttpURLConnection.HTTP_OK) connection.inputStream else connection.errorStream
            val response = inputStream.bufferedReader().use { it.readText() }

            if (response.contains("\"result\":1") || response.contains("认证成功") || response.contains("已经在线")) {
                triggerSystemConnectivityCheck(network)
                showResultNotification("校园网自动登录成功！")
            } else {
                // 如果登录失败，我们不打扰用户，只在日志中记录
                Log.w("MonitoringService", "Auto-login failed, server response: $response")
            }

        } catch (e: Exception) {
            // 连接超时等异常，我们也不打扰用户，这可能是连到了其他需要登录的网络
            e.printStackTrace()
            Log.e("MonitoringService", "Auto-login exception: ${e.message}")
        } finally {
            connection?.disconnect()
        }
    }

    private fun triggerSystemConnectivityCheck(network: Network) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                connectivityManager.reportNetworkConnectivity(network, true)
            }
            val checkUrl = URL("http://114.114.114.114")
            (network.openConnection(checkUrl) as HttpURLConnection).apply {
                connectTimeout = 1500
                instanceFollowRedirects = false
                useCaches = false
                responseCode
                disconnect()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(NOTIFICATION_CHANNEL_ID, "后台监控服务", NotificationManager.IMPORTANCE_LOW)
            val resultChannel = NotificationChannel(RESULT_CHANNEL_ID, "登录结果通知", NotificationManager.IMPORTANCE_HIGH)
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(resultChannel)
        }
    }

    private fun createPersistentNotification(text: String): Notification {
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("校园网助手")
            .setContentText(text)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updatePersistentNotification(text: String) {
        val notification = createPersistentNotification(text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun showResultNotification(text: String) {
        val notification = NotificationCompat.Builder(this, RESULT_CHANNEL_ID)
            .setContentTitle("校园网助手")
            .setContentText(text)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setAutoCancel(true)
            .build()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(RESULT_NOTIFICATION_ID, notification)
    }
}