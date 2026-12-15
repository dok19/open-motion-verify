package org.studiogenie.openmotionverify.demo

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import kr.motion.verify.AndroidMotion
import kr.motion.verify.Delivery
import kr.motion.verify.EvidenceOutbox
import kr.motion.verify.Sport
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Emulator smoke test. Location and step permissions must be granted to the demo before running. */
class RecorderSmoke : Instrumentation() {
    override fun onCreate(args: Bundle?) {
        super.onCreate(args)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            val activity = startActivitySync(Intent(targetContext, DemoActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val session = AndroidMotion(activity)
            val account = UUID.randomUUID()
            val ready = CountDownLatch(1)
            val saved = CountDownLatch(1)
            var failure: Throwable? = null
            session.onReady = { ready.countDown() }
            session.onEvidence = {
                failure = it.exceptionOrNull()
                saved.countDown()
            }
            runOnMainSync { session.startSession(Sport.HIKING, account) }
            check(ready.await(8, TimeUnit.SECONDS)) { "location foreground service did not start" }
            Thread.sleep(3650)
            runOnMainSync {
                session.pauseSession()
                session.resumeSession()
                session.stopSession()
            }
            check(saved.await(8, TimeUnit.SECONDS)) { "signature callback did not return" }
            check(failure == null) { "Keystore evidence creation failed" }
            val first = EvidenceOutbox(targetContext).pending(account).single()
            val simulatedFailure = EvidenceOutbox(targetContext).sync(account) { throw IOException("offline fixture") }
            check(simulatedFailure.single().delivery == Delivery.RETRY)
            check(EvidenceOutbox(targetContext).pending(account).single() == first)
            val duplicate = EvidenceOutbox(targetContext).sync(account) { Delivery.DUPLICATE }
            check(duplicate.single().delivery == Delivery.DUPLICATE)
            check(EvidenceOutbox(targetContext).pending(account).isEmpty())
            // Only in the emulator smoke test: expose the sample to the host's trusted verification command.
            targetContext.filesDir.resolve("emulator-proof.json").writeText(first.envelope)
            runOnMainSync { activity.finish() }
            result.putString("stream", "Foreground start, pause/resume/stop, Keystore, durable queue retry and duplicate acknowledgement passed.")
            finish(Activity.RESULT_OK, result)
        } catch (failure: Throwable) {
            result.putString("stream", "Recorder smoke failed: ${failure.message}")
            finish(Activity.RESULT_CANCELED, result)
        }
    }
}
