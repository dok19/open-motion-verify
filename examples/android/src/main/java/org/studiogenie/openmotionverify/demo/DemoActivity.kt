package org.studiogenie.openmotionverify.demo

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kr.motion.verify.AndroidMotion
import kr.motion.verify.EvidenceOutbox
import kr.motion.verify.PendingEvidence
import kr.motion.verify.Sport
import java.util.Locale
import java.util.UUID

class DemoActivity : Activity() {
    private lateinit var motion: AndroidMotion
    private lateinit var headline: TextView
    private lateinit var metrics: TextView
    private lateinit var exportButton: Button
    private lateinit var startHike: Button
    private lateinit var startRun: Button
    private lateinit var pauseButton: Button
    private lateinit var finishButton: Button
    private var subscription: AutoCloseable? = null
    private var evidence: PendingEvidence? = null
    private var requestedSport = Sport.HIKING
    private var paused = false
    private val demoAccount = UUID.fromString("11111111-1111-4111-8111-111111111111")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        motion = AndroidMotion(this)
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(13, 36, 30))
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(this)
        scroll.addView(content)
        setContentView(scroll)
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        fun label(value: String, size: Float): TextView = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(Color.rgb(242, 239, 221))
            setPadding(0, 0, 0, (12 * density).toInt())
            content.addView(this)
        }
        fun action(value: String, handler: () -> Unit): Button = Button(this).apply {
            text = value
            isAllCaps = false
            setOnClickListener { handler() }
            content.addView(this)
        }
        label("OpenMotionVerify", 27f)
        label("Android reference demo · v0.1.0-beta", 15f)
        headline = label("Ready to record. Finished reports stay on this device until you export them.", 15f)
        metrics = label("Awaiting sensor data", 19f)

        startHike = action("Start hike") { requestStart(Sport.HIKING) }
        startRun = action("Start run") { requestStart(Sport.RUNNING) }
        pauseButton = action("Pause") {
            paused = if (paused) {
                motion.resumeSession()
                false
            } else {
                motion.pauseSession()
                true
            }
            pauseButton.text = if (paused) "Resume" else "Pause"
        }
        finishButton = action("Finish and sign locally") {
            motion.stopSession()
            setRecording(false)
            headline.text = "Saving the signed summary…"
        }
        exportButton = action("Export latest signed evidence") {
            val item = evidence ?: return@action
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "activity-${item.sessionId}.json")
            }, 42)
        }.apply { isEnabled = false }
        label("The report includes sensor summaries and times. The recipient can see those details. This demo uses a fixed synthetic account ID and performs no network requests.", 14f)
        setRecording(false)

        motion.onReady = {
            headline.text = "Recording · keep a clear view of the sky"
            setRecording(true)
        }
        motion.onError = { headline.text = "Could not start: $it"; setRecording(false) }
        motion.onEvidence = { saved ->
            saved.onSuccess { evidence = it; exportButton.isEnabled = true }
            setRecording(false)
            headline.text = if (saved.isSuccess) "Signed summary stored on this device" else "Could not store signed summary"
        }
        subscription = motion.subscribeMetrics {
            metrics.text = String.format(Locale.ROOT, "%s · %s\n%.0f m verified · %.1f m ascent\n%.0f s · %s",
                it.sport, it.status, it.validDistance, it.validUp, it.elapsed, it.reason)
        }
        Thread {
            val existing = EvidenceOutbox(applicationContext).pending(demoAccount).maxByOrNull {
                org.json.JSONObject(org.json.JSONObject(it.envelope).getString("payload")).getLong("endedAt")
            }
            if (existing != null) runOnUiThread {
                if (!isDestroyed && evidence == null) { evidence = existing; exportButton.isEnabled = true }
            }
        }.start()
    }

    private fun setRecording(recording: Boolean) {
        startHike.isEnabled = !recording
        startRun.isEnabled = !recording
        pauseButton.isEnabled = recording
        finishButton.isEnabled = recording
        if (!recording) { paused = false; pauseButton.text = "Pause" }
    }

    private fun requestStart(sport: Sport) {
        requestedSport = sport
        val permissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACTIVITY_RECOGNITION) +
            if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 40) else startRecording()
    }

    private fun startRecording() {
        startHike.isEnabled = false
        startRun.isEnabled = false
        runCatching { motion.startSession(requestedSport, demoAccount) }.onFailure {
            headline.text = "Recording needs precise location permission and a visible app"
            setRecording(false)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 40) startRecording()
    }

    @Deprecated("Platform document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 42 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val item = evidence ?: return
        Thread {
            val saved = runCatching {
                checkNotNull(contentResolver.openOutputStream(uri)).use { it.write(item.envelope.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            runOnUiThread { if (!isDestroyed) headline.text = if (saved) "Exported signed summary" else "Export failed" }
        }.start()
    }

    override fun onDestroy() {
        motion.onReady = null
        motion.onEvidence = null
        motion.onError = null
        subscription?.close()
        super.onDestroy()
    }
}
