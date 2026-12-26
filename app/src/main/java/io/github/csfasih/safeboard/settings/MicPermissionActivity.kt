package io.github.csfasih.safeboard.settings

import android.Manifest
import android.app.Activity
import android.os.Bundle

/** Invisible activity that asks for the microphone, because a keyboard cannot show the dialog itself. */
class MicPermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        finish()
    }
}
