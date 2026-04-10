package com.example.upisentinel

import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.google.android.material.textfield.TextInputEditText
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private var interceptedUri: Uri? = null
    private var lastPauseTime: Long = 0

    // ---------------- RISK CONFIG ----------------

    private val RISK_THRESHOLD = 50
    private val VELOCITY_THRESHOLD_MS = 3000
    private val FAST_TRIGGER_THRESHOLD_MS = 200
    private val UNTRUSTED_SOURCE_COOLDOWN_MS = 10000
    private val PAYEE_TRUST_THRESHOLD = 4

    private val KEY_KNOWN_PAYEES = "known_payees"
    private val KEY_LAST_TXN_TIMESTAMP = "last_txn_timestamp"
    private val KEY_LAST_UNTRUSTED_TXN_TIMESTAMP = "last_untrusted_txn_timestamp"

    // ---------------- KNOWN UPI PACKAGES (FORCING) ----------------

    private data class UpiApp(val name: String, val packageName: String)

    private val FORCED_UPI_APPS = listOf(
        UpiApp("Google Pay", "com.google.android.apps.nbu.paisa.user"),
        UpiApp("PhonePe", "com.phonepe.app")
    )

    // ---------------- LIFECYCLE ----------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("upi_sentinel", MODE_PRIVATE)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        lastPauseTime = SystemClock.elapsedRealtime()
    }

    // ---------------- CORE HANDLER ----------------

    private fun handleIntent(intent: Intent?) {

        val uri = intent?.data
        if (uri == null || uri.scheme != "upi") {
            showSettingsUi()
            return
        }

        // 🚨 BLOCK background / fast triggers
        if (isSuspiciouslyFastTrigger(intent)) {
            toast("Blocked: background trigger detected")
            finish()
            return
        }

        interceptedUri = uri

        // 🚨 BLOCK repeated same link
        if (isReplay(uri)) {
            toast("Blocked: repeated payment link")
            finish()
            return
        }

        val risk = calculateRiskScore(uri)

        // 🚨 REQUIRE BIOMETRIC FOR HIGH RISK
        if (risk >= RISK_THRESHOLD) {
            launchConfirmationScreen(uri)
            return
        }

        // ✅ SAFE FLOW
        markAsUsed(uri)
        updateTransactionHistory(uri)
        forwardToUpi(uri)
    }
    private fun isReplay(uri: Uri): Boolean =
        prefs.contains(uri.toString().hashCode().toString())

    private fun markAsUsed(uri: Uri) {
        prefs.edit().putBoolean(uri.toString().hashCode().toString(), true).apply()
    }



    // ---------------- SAFETY ----------------

    private fun isSuspiciouslyFastTrigger(intent: Intent): Boolean {
        if (intent.action == Intent.ACTION_MAIN) return false
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) return true
        return lastPauseTime > 0 &&
                SystemClock.elapsedRealtime() - lastPauseTime < FAST_TRIGGER_THRESHOLD_MS
    }

    private fun calculateRiskScore(uri: Uri): Int {
        var risk = 0

        // 1. Transaction velocity
        val lastTxnTime = prefs.getLong(KEY_LAST_TXN_TIMESTAMP, 0)
        val currentTime = SystemClock.elapsedRealtime()
        val timeDiff = currentTime - lastTxnTime
        if (timeDiff < VELOCITY_THRESHOLD_MS) {
            risk += 30
        }

        // 2. Untrusted source cooldown
        val lastUntrustedTime = prefs.getLong(KEY_LAST_UNTRUSTED_TXN_TIMESTAMP, 0)
        if (currentTime - lastUntrustedTime < UNTRUSTED_SOURCE_COOLDOWN_MS) {
            risk += 40
        }

        // 3. Known payee
        val payee = uri.getQueryParameter("pa")
        val knownPayees = prefs.getStringSet(KEY_KNOWN_PAYEES, emptySet()) ?: emptySet()
        if (payee != null && knownPayees.contains(payee)) {
            risk -= 20
        } else {
            risk += 20
        }

        // 4. Amount
        val amountStr = uri.getQueryParameter("am")
        if (amountStr != null) {
            val amount = amountStr.toDoubleOrNull()
            if (amount != null) {
                if (amount > prefs.getInt("hazard_amount", 10000)) risk += 50
                else if (amount > prefs.getInt("warning_amount", 2000)) risk += 20
            }
        }

        return risk.coerceIn(0, 100)
    }

    private fun updateTransactionHistory(uri: Uri) {
        val payee = uri.getQueryParameter("pa")
        if (payee != null) {
            val knownPayees = prefs.getStringSet(KEY_KNOWN_PAYEES, mutableSetOf()) ?: mutableSetOf()
            // In a real app, you'd want to manage the size of this set
            if(knownPayees.size < 100) {
                knownPayees.add(payee)
            }
            prefs.edit()
                .putStringSet(KEY_KNOWN_PAYEES, knownPayees)
                .putLong(KEY_LAST_TXN_TIMESTAMP, SystemClock.elapsedRealtime())
                .apply()
        }
    }

    private fun launchConfirmationScreen(uri: Uri) {
        val intent = Intent(this, WidgetAuthActivity::class.java)
        intent.data = uri
        startActivity(intent)
        finish()
    }

    // ---------------- SETTINGS UI ----------------

    private fun showSettingsUi() {
        setContentView(R.layout.activity_main)

        val upiSpinner = findViewById<AutoCompleteTextView>(R.id.upiAppSpinner)
        val warningInput = findViewById<TextInputEditText>(R.id.warningAmountInput)
        val hazardInput = findViewById<TextInputEditText>(R.id.hazardAmountInput)
        val saveBtn = findViewById<Button>(R.id.saveBtn)

        val allUpiApps = getAllUpiAppsForced()

        val names = listOf("None") + allUpiApps.map { it.name }
        val pkgs = listOf("none") + allUpiApps.map { it.packageName }

        upiSpinner.setAdapter(
            ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names)
        )

        warningInput.setText(prefs.getInt("warning_amount", 2000).toString())
        hazardInput.setText(prefs.getInt("hazard_amount", 10000).toString())

        val savedPkg = prefs.getString("default_upi_app_package", "none")
        val idx = pkgs.indexOf(savedPkg)
        if (idx >= 0) upiSpinner.setText(names[idx], false)

        saveBtn.setOnClickListener {
            val selectedIndex = names.indexOf(upiSpinner.text.toString())
            val selectedPkg =
                if (selectedIndex >= 0) pkgs[selectedIndex] else "none"

            prefs.edit()
                .putInt("warning_amount", warningInput.text.toString().toIntOrNull() ?: 2000)
                .putInt("hazard_amount", hazardInput.text.toString().toIntOrNull() ?: 10000)
                .putString("default_upi_app_package", selectedPkg)
                .apply()

            toast("Settings saved")
            finish()
        }
    }

    // ---------------- UPI ROUTING ----------------

    private fun forwardToUpi(uri: Uri) {
        val selectedPkg = prefs.getString("default_upi_app_package", "none")
        val intent = Intent(Intent.ACTION_VIEW, uri)

        // ❗ PhonePe must be implicit
        if (
            selectedPkg != null &&
            selectedPkg != "none" &&
            selectedPkg != "com.phonepe.app"
        ) {
            intent.setPackage(selectedPkg)
        }

        try {
            startActivity(intent)
        } catch (e: Exception) {
            intent.setPackage(null)
            intent.component = null
            startActivity(Intent.createChooser(intent, "Pay using"))
        }

        finish()
    }

    // ---------------- FORCE + QUERY UPI APPS ----------------

    private fun getAllUpiAppsForced(): List<UpiApp> {

        val pm = packageManager
        val result = mutableMapOf<String, UpiApp>()

        // 1️⃣ NORMAL ANDROID QUERY (restores old list)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay"))
        val queried = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }

        queried.forEach {
            val pkg = it.activityInfo.packageName
            val label = it.loadLabel(pm)?.toString() ?: pkg
            result[pkg] = UpiApp(label, pkg)
        }

        // 2️⃣ FORCE ADD GPay & PhonePe IF INSTALLED
        FORCED_UPI_APPS.forEach {
            if (isAppInstalled(it.packageName)) {
                result[it.packageName] = it
            }
        }

        return result.values.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    private fun isAppInstalled(pkg: String): Boolean {
        return try {
            packageManager.getApplicationInfo(pkg, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    // ---------------- UTILS ----------------

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
