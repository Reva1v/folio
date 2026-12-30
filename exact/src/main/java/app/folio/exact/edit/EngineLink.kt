package app.folio.exact.edit

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import app.folio.exact.ConversionService
import app.folio.exact.Protocol
import app.folio.exact.endedForMemory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor

/** The app's connection to the `:edit` process, shared by the open documents. */
internal class EngineLink private constructor(private val app: Context) {

    /** One life of the engine process. */
    inner class Connection : ServiceConnection {
        val connected = CompletableDeferred<IEditEngine?>()
        val died = CompletableDeferred<OfficeFailure>()
        @Volatile var pid = 0
        lateinit var engine: IEditEngine

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = IEditEngine.Stub.asInterface(binder)
            try {
                binder.linkToDeath(::onDeath, 0)
                pid = service.pid()
                engine = service
                connected.complete(service)
            } catch (error: RemoteException) {
                Log.w(TAG, "the engine died at once", error)
                onDeath()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) = onDeath()
        override fun onBindingDied(name: ComponentName) = onDeath()
        override fun onNullBinding(name: ComponentName) = onDeath()

        private fun onDeath() {
            connected.complete(null)
            // Otherwise Android would start the process again.
            unbind()
            scope.launch {
                died.complete(if (pid != 0 && endedForMemory(app, pid)) OfficeFailure.MEMORY else OfficeFailure.ENGINE_DIED)
            }
        }

        fun unbind() {
            try {
                app.unbindService(this)
            } catch (_: IllegalArgumentException) {
                // Already done.
            }
        }

        /** Whether documents can still be opened here. */
        val alive: Boolean get() = this::engine.isInitialized && engine.asBinder().isBinderAlive
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = Mutex()
    private var connection: Connection? = null
    private var users = 0
    private var farewell: Job? = null

    /** Give it back with [release]. */
    suspend fun acquire(): Connection = gate.withLock {
        farewell?.cancel()
        val current = connection
        if (current != null && current.alive) {
            users++
            return current
        }
        finishExactView()
        val fresh = Connection()
        val bound = app.bindService(
            Intent(app, EditService::class.java), Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT, DIRECT, fresh,
        )
        val engine = if (bound) withTimeoutOrNull(CONNECT_MILLIS) { fresh.connected.await() } else null
        if (engine == null) {
            fresh.unbind()
            throw OfficeException(OfficeFailure.UNAVAILABLE, "the engine service did not start")
        }
        connection = fresh
        users = 1
        fresh
    }

    fun release(used: Connection) {
        scope.launch {
            gate.withLock {
                // Those of a dead process are not counted any more.
                if (used !== connection || --users > 0) return@withLock
                farewell = scope.launch {
                    delay(IDLE_MILLIS)
                    withContext(NonCancellable) {
                        gate.withLock {
                            if (users > 0 || used !== connection) return@withLock
                            connection = null
                            used.unbind()
                        }
                    }
                }
            }
        }
    }

    /** Whether [used] serves only one document, so that its process may be ended. */
    fun isAlone(used: Connection): Boolean = used !== connection || users <= 1

    /** Two engines would take twice the memory. The one that shows pages exactly is of no use while it is idle. */
    private fun finishExactView() {
        val farewell = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                try {
                    Messenger(binder).send(Message.obtain(null, Protocol.FINISH_IF_IDLE))
                } catch (error: RemoteException) {
                    Log.w(TAG, "the exact view is already gone", error)
                }
            }

            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        // Without BIND_AUTO_CREATE it connects only to a service that runs.
        app.bindService(Intent(app, ConversionService::class.java), 0, DIRECT, farewell)
        scope.launch {
            delay(FAREWELL_MILLIS)
            app.unbindService(farewell)
        }
    }

    companion object {
        private const val TAG = "FolioEdit"
        private const val CONNECT_MILLIS = 15_000L
        private const val IDLE_MILLIS = 30_000L
        private const val FAREWELL_MILLIS = 1_000L
        private val DIRECT = Executor { it.run() }

        @Volatile private var instance: EngineLink? = null

        fun of(context: Context): EngineLink = instance ?: synchronized(this) {
            instance ?: EngineLink(context.applicationContext).also { instance = it }
        }
    }
}
