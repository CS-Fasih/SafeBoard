package io.github.csfasih.safeboard

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

class FieldsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = InputType.TYPE_CLASS_TEXT
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 80, 24, 24) }
        fun field(hint: String, type: Int, options: Int = 0) = list.addView(EditText(this).apply { this.hint = hint; inputType = type; imeOptions = options })
        field("Message", text or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        field("Search", text, EditorInfo.IME_ACTION_SEARCH)
        field("Password", text or InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE)
        field("Email", text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_NEXT)
        field("Address", text or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO)
        field("Number", InputType.TYPE_CLASS_NUMBER)
        field("Phone", InputType.TYPE_CLASS_PHONE)
        field("Private", text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            // Accepts pictures, like the message field of a chat app.
            val picture = android.widget.ImageView(this).apply { adjustViewBounds = true; maxHeight = 260 }
            list.addView(EditText(this).apply {
                hint = "Pictures"
                setOnReceiveContentListener(arrayOf("image/*")) { _, payload ->
                    payload.clip.getItemAt(0).uri?.let { uri -> contentResolver.openInputStream(uri).use { picture.setImageBitmap(android.graphics.BitmapFactory.decodeStream(it)) } }
                    null
                }
            }, 0)
            list.addView(picture)
        }
        list.addView(View(this), LinearLayout.LayoutParams(1, 400))
        setContentView(ScrollView(this).apply { addView(list) })
    }
}
