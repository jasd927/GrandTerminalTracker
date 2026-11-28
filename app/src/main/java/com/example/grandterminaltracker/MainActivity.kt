package com.example.grandterminaltracker

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.btnPassenger).setOnClickListener {
            startActivity(Intent(this, PassengerActivity::class.java))
        }
        findViewById<Button>(R.id.btnDriver).setOnClickListener {
            startActivity(Intent(this, DriverActivity::class.java))
        }
    }
}
