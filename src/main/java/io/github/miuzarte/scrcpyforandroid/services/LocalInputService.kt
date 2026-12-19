package io.github.miuzarte.scrcpyforandroid.services

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager

object LocalInputService {
    fun showSoftKeyboard(view: View) {
        view.requestFocus()
        val inputManager =
            view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                ?: return
        inputManager.showSoftInput(view, 0)
    }
}
