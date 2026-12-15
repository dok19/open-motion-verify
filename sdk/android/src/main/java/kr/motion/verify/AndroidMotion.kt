package kr.motion.verify

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import org.json.JSONObject
import java.util.UUID

/** Call from a visible Activity on the main thread after obtaining fine location consent. */
class AndroidMotion(context: Context, private val fusion: Fusion = Fusion()) : MotionVerify by fusion {
    private val app = context.applicationContext
    private var requested = false
    var onError: ((String) -> Unit)? = null
    var onReady: (() -> Unit)? = null
    var onEvidence: ((Result<PendingEvidence>) -> Unit)? = null
    val capabilities get() = capabilities(app)
    var trail: TrailIndex? = null
    internal var account: String? = null
        private set
    internal var summits: SummitCatalog? = null
        private set

    override fun startSession(sport: Sport): String = startSession(sport, null)

    /** Pass a pseudonymous account ID to queue a signed summary. Summit detection is opt-in per start. */
    fun startSession(sport: Sport, accountId: UUID?, summitCatalog: SummitCatalog? = null): String {
        check(Looper.myLooper() == Looper.getMainLooper())
        check(app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            "Fine location permission is required"
        }
        check(TrackService.current == null && TrackService.waiting == null && !requested) { "Session active" }
        require(summitCatalog == null || (accountId != null && sport == Sport.HIKING))
        account = accountId?.toString()
        summits = summitCatalog
        val id = fusion.startSession(sport)
        requested = true
        TrackService.waiting = this
        val configuration = JSONObject().put("sport", sport.name).put("client", id)
        try {
            TrackService.command(app, "start", configuration.toString())
        } catch (failure: RuntimeException) {
            failed()
            throw failure
        }
        return id
    }

    internal fun claim(id: String): Fusion? {
        if (!requested || id != fusion.getSessionMetrics().id) return null
        TrackService.waiting = null
        return fusion
    }

    internal fun finished() { requested = false }

    internal fun failed() {
        TrackService.waiting = null
        requested = false
        fusion.stopSession()
        onError?.invoke("foreground_start_failed")
    }

    private fun bound(): TrackService {
        check(Looper.myLooper() == Looper.getMainLooper())
        return checkNotNull(TrackService.current?.takeIf { it.engine === fusion }) { "Await service start" }
    }

    override fun pauseSession() = bound().handle("pause")
    override fun resumeSession() = bound().handle("resume")
    override fun stopSession(): Summary {
        bound().handle("stop")
        return fusion.exportSessionSummary()
    }
}
