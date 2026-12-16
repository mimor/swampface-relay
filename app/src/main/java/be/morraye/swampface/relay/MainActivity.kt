package be.morraye.swampface.relay

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.concurrent.Executors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import be.morraye.swampface.relay.schedule.RelayChain
import be.morraye.swampface.relay.schedule.WorkManagerJobQueue

/**
 * Settings, the last fetched stats, and the last write to the watch and the last failure. The
 * runs themselves happen in WorkManager jobs, with this screen open or not.
 */
class MainActivity : Activity() {
  private lateinit var settings: RelaySettings
  private lateinit var chain: RelayChain
  private val worker = Executors.newSingleThreadExecutor()
  private val refresh = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> showAll() }

  private lateinit var memberInput: EditText
  private lateinit var intervalInput: EditText
  private lateinit var watchSpinner: Spinner
  private lateinit var watchPermission: TextView
  private lateinit var allowButton: Button
  private lateinit var settingsProblem: TextView
  private lateinit var memberView: TextView
  private lateinit var rankView: TextView
  private lateinit var passView: TextView
  private lateinit var fetchedView: TextView
  private lateinit var problemView: TextView
  private lateinit var writeView: TextView
  private lateinit var writeFailureView: TextView

  /** Addresses behind the watch spinner's rows, in the same order. */
  private var watchAddresses: List<String?> = emptyList()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContentView(R.layout.activity_main)
    settings = RelaySettings(this)
    chain = RelayChain(WorkManagerJobQueue(this))

    memberInput = findViewById(R.id.member_input)
    intervalInput = findViewById(R.id.interval_input)
    watchSpinner = findViewById(R.id.watch_spinner)
    watchPermission = findViewById(R.id.watch_permission)
    allowButton = findViewById(R.id.allow_button)
    settingsProblem = findViewById(R.id.settings_problem)
    memberView = findViewById(R.id.stats_member)
    rankView = findViewById(R.id.stats_rank)
    passView = findViewById(R.id.stats_pass)
    fetchedView = findViewById(R.id.stats_fetched)
    problemView = findViewById(R.id.stats_problem)
    writeView = findViewById(R.id.write_status)
    writeFailureView = findViewById(R.id.write_failure)

    memberInput.setText(settings.member)
    intervalInput.setText(settings.intervalMinutes.toString())
    findViewById<Button>(R.id.save_button).setOnClickListener { saveSettings() }
    findViewById<Button>(R.id.fetch_button).setOnClickListener { runNow() }
    allowButton.setOnClickListener {
      if (Build.VERSION.SDK_INT >= 31) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
    }
    showWatches()
    showAll()
  }

  override fun onResume() {
    super.onResume()
    settings.registerListener(refresh)
    showAll()
    // A force-stop clears WorkManager's jobs until the app is opened again; pick the chain back up.
    if (settings.member.isNotEmpty()) worker.execute { chain.ensureRunning() }
  }

  override fun onPause() {
    settings.unregisterListener(refresh)
    super.onPause()
  }

  override fun onDestroy() {
    worker.shutdown()
    super.onDestroy()
  }

  override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    showWatches()
  }

  private fun mayUseBluetooth() = Build.VERSION.SDK_INT < 31 ||
    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

  /** Lists the phone's paired devices; the relay never scans or pairs. */
  @SuppressLint("MissingPermission")
  private fun showWatches() {
    val allowed = mayUseBluetooth()
    watchPermission.visibility = if (allowed) View.GONE else View.VISIBLE
    allowButton.visibility = if (allowed) View.GONE else View.VISIBLE
    val paired = if (allowed) {
      getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
        .map { it.address to "${it.name ?: it.address} · ${it.address}" }
        .sortedBy { it.second.lowercase() }
    } else {
      emptyList()
    }
    val rows = paired.toMutableList<Pair<String?, String>>()
    val chosen = settings.watchAddress
    if (chosen != null && rows.none { it.first == chosen }) rows.add(0, chosen to chosen)
    if (rows.isEmpty()) rows += null to getString(R.string.watch_none)
    watchAddresses = rows.map { it.first }
    watchSpinner.adapter = ArrayAdapter(this, R.layout.watch_item, rows.map { it.second }).also {
      it.setDropDownViewResource(R.layout.watch_item)
    }
    watchSpinner.setSelection(watchAddresses.indexOf(chosen).coerceAtLeast(0))
  }

  private fun saveSettings() {
    val member = memberInput.text.toString().trim()
    val interval = RefreshInterval.parse(intervalInput.text.toString())
    settingsProblem.text = when {
      member.isEmpty() -> getString(R.string.problem_no_member)
      interval == null -> getString(
        R.string.problem_interval,
        RefreshInterval.MIN_MINUTES,
        RefreshInterval.MAX_MINUTES,
      )
      else -> null
    }
    settingsProblem.visibility = if (settingsProblem.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    if (settingsProblem.visibility == View.VISIBLE || interval == null) return
    if (member != settings.member) settings.lastStatsFile = null
    settings.member = member
    settings.intervalMinutes = interval
    settings.watchAddress = watchAddresses.getOrNull(watchSpinner.selectedItemPosition)
    runNow()
  }

  /** Restarts the chain with a run right away; the next ones follow every refresh interval. */
  private fun runNow() {
    if (settings.member.isEmpty()) return
    worker.execute { chain.startNow() }
  }

  private fun showAll() {
    showLastFetch()
    showLastWrite()
  }

  private fun showLastWrite() {
    writeView.text = settings.lastWrite?.let { describe(R.string.write_line, it) }
      ?: getString(R.string.no_write_yet)
    writeFailureView.text = settings.lastWriteFailure?.let { describe(R.string.write_failure_line, it) }
      ?: getString(R.string.no_write_failure)
  }

  private fun showLastFetch() {
    val problem = settings.lastAttempt?.problem
    problemView.text = problem
    problemView.visibility = if (problem == null) View.GONE else View.VISIBLE

    val statsFile = settings.lastStatsFile
    if (statsFile == null) {
      memberView.text = settings.member.ifEmpty { getString(R.string.no_member_yet) }
      rankView.text = getString(R.string.no_stats_yet)
      passView.text = ""
      fetchedView.text = ""
      return
    }
    val stats = Json.parseToJsonElement(statsFile) as JsonObject
    val numbers = NumberFormat.getIntegerInstance()
    memberView.text = stats["member"]!!.jsonPrimitive.content
    rankView.text = (stats["rank"] as? JsonObject)?.let { rank ->
      getString(
        R.string.rank_line,
        numbers.format(rank["score"]!!.jsonPrimitive.long),
        rank["tier"]!!.jsonPrimitive.content,
      )
    } ?: getString(R.string.no_rank)
    passView.text = (stats["pass"] as? JsonObject)?.let { pass ->
      val span = pass["span"]!!.jsonPrimitive.long
      if (span == 0L) {
        getString(R.string.pass_line_done, pass["tier"]!!.jsonPrimitive.long, pass["of"]!!.jsonPrimitive.long)
      } else {
        getString(
          R.string.pass_line,
          pass["tier"]!!.jsonPrimitive.long,
          pass["of"]!!.jsonPrimitive.long,
          numbers.format(pass["into"]!!.jsonPrimitive.long),
          numbers.format(span),
        )
      }
    } ?: getString(R.string.no_pass)
    val fetchedAt = stats["ts"]!!.jsonPrimitive.long * 1000
    fetchedView.text = getString(R.string.fetched_line, absolute(fetchedAt), relative(fetchedAt))
  }

  private fun describe(line: Int, stamped: Stamped): String {
    val at = stamped.epochSeconds * 1000
    return getString(line, absolute(at), relative(at), stamped.text)
  }

  private fun absolute(millis: Long) =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

  private fun relative(millis: Long) = DateUtils.getRelativeTimeSpanString(millis)
}
