package com.example.upisentinel

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class ConfirmationActivity : AppCompatActivity() {

    private lateinit var btnProceed: Button

    companion object {
        const val EXTRA_AMOUNT = "extra_amount"
        const val EXTRA_PAYEE = "extra_payee"
        const val PROCEED_ACTION_DELAY_MS = 5000L // 5 seconds
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_confirmation)

        val tvAmount = findViewById<TextView>(R.id.tvAmount)
        val tvPayee = findViewById<TextView>(R.id.tvPayee)
        btnProceed = findViewById(R.id.btnProceed)
        val btnCancel = findViewById<Button>(R.id.btnCancel)

        val amount = intent.getStringExtra(EXTRA_AMOUNT)
        val payee = intent.getStringExtra(EXTRA_PAYEE)

        tvAmount.text = "₹ ${amount ?: "N/A"}"
        tvPayee.text = payee ?: "N/A"

        btnCancel.setOnClickListener {
            setResult(Activity.RESULT_CANCELED)
            finish()
        }

        btnProceed.setOnClickListener {
            setResult(Activity.RESULT_OK)
            finish()
        }

        startProceedButtonTimer()
    }

    private fun startProceedButtonTimer() {
        btnProceed.isEnabled = false
        object : CountDownTimer(PROCEED_ACTION_DELAY_MS, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val secondsRemaining = millisUntilFinished / 1000
                btnProceed.text = "Proceed in ${secondsRemaining + 1}s"
            }

            override fun onFinish() {
                btnProceed.isEnabled = true
                btnProceed.text = "Proceed"
            }
        }.start()
    }
}
