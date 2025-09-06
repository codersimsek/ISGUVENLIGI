package com.example.heartratesender.presentation

import android.app.*
import android.content.Context
import android.content.Intent
import android.hardware.*
import android.os.*
import android.util.Log
import androidx.core.app.NotificationCompat
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import android.content.pm.ServiceInfo
import java.util.*
import kotlin.math.abs
import android.provider.Settings


class ForegroundService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var heartRateSensor: Sensor? = null
    private var accelSensor: Sensor? = null
    private var gyroSensor: Sensor? = null
    private val httpClient = OkHttpClient()
    private val serverUrl = "http://192.168.1.102:5000/heartrate"

    private var lastHeartSendTime = 0L
    private var latestHeartRate: Double? = null

    private var fallStreak = 0
    private var lastFallTime = 0L
    private val fallCooldown = 5000L // 5 saniye bekleme süresi


    private val accelHistory: Deque<Triple<Float, Float, Float>> = ArrayDeque()
    private val gyroHistory: Deque<Triple<Float, Float, Float>> = ArrayDeque()
    private val historySize = 10

    private val fallCheckHandler = Handler(Looper.getMainLooper())
    private val fallCheckRunnable = object : Runnable {
        override fun run() {
            checkForFall()
            fallCheckHandler.postDelayed(this, 100)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()

        val channelId = "HeartRateServiceChannel"
        val channel = NotificationChannel(channelId, "Heart Rate Service", NotificationManager.IMPORTANCE_LOW)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Takip Aktif")
            .setContentText("Arka planda çalışıyor")
            .setSmallIcon(com.example.heartratesender.R.drawable.splash_icon)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
        } else {
            startForeground(1, notification)
        }

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        heartRateSensor = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        heartRateSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST)
        }

        fallCheckHandler.post(fallCheckRunnable)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return

        when (event.sensor.type) {
            Sensor.TYPE_HEART_RATE -> {
                latestHeartRate = event.values[0].toDouble()
                val currentTime = System.currentTimeMillis()
                if (currentTime - lastHeartSendTime >= 5000) {
                    lastHeartSendTime = currentTime
                    val json = JSONObject()
                    json.put("heart_rate", latestHeartRate)
                    json.put("timestamp", currentTime)
                    sendJson(json)
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                accelHistory.addLast(Triple(event.values[0], event.values[1], event.values[2]))
                if (accelHistory.size > historySize) accelHistory.removeFirst()
            }
            Sensor.TYPE_GYROSCOPE -> {
                gyroHistory.addLast(Triple(event.values[0], event.values[1], event.values[2]))
                if (gyroHistory.size > historySize) gyroHistory.removeFirst()
            }
        }
    }

    private fun checkForFall() {
        if (accelHistory.size < historySize || gyroHistory.size < historySize) return

        val now = System.currentTimeMillis()

        val accelMax = accelHistory.maxOf { abs(it.first) + abs(it.second) + abs(it.third - 9.8f) }
        val gyroMax = gyroHistory.maxOf { abs(it.first) + abs(it.second) + abs(it.third) }

        val accelAvg = accelHistory.map { abs(it.first) + abs(it.second) + abs(it.third - 9.8f) }.average()
        val gyroAvg = gyroHistory.map { abs(it.first) + abs(it.second) + abs(it.third) }.average()

        // Gelişmiş düşme kontrolü
        if ((accelMax > 30 && gyroMax > 20) && (accelAvg > 20 && gyroAvg > 12)) {
            fallStreak++
            if (fallStreak >= 3 && now - lastFallTime > fallCooldown) {
                lastFallTime = now
                fallStreak = 0

                val json = JSONObject()
                json.put("event", "fall_detected")
                json.put("timestamp", now)
                sendJson(json)
                Log.d("FallDetection", "‼️ Düşme Algılandı")
            }
        } else {
            fallStreak = 0
        }



    }

    private val userId = Settings.Secure.getString(applicationContext.contentResolver, Settings.Secure.ANDROID_ID)


    private fun sendJson(json: JSONObject) {
        json.put("user_id", userId ?: "bilinmeyen")



        val body = json.toString().toRequestBody("application/json".toMediaTypeOrNull())
        val request = Request.Builder().url(serverUrl).post(body).build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e("HTTP", "Gönderim hatası", e)
            }

            override fun onResponse(call: Call, response: Response) {
                Log.d("HTTP", "Sunucu yanıtı: ${response.code}")
            }
        })
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        super.onDestroy()
        sensorManager.unregisterListener(this)
        fallCheckHandler.removeCallbacks(fallCheckRunnable)
    }
}
