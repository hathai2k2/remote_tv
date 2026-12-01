package com.study.zazatvremote.ui.common

import android.content.Context
import android.widget.Toast

object ToastDisplayer {

    private var activeToast: Toast? = null

    @Synchronized
    fun show(context: Context, message: String?, duration: Int = Toast.LENGTH_SHORT) {
        val text = message?.takeIf { it.isNotBlank() } ?: return
        activeToast?.cancel()
        val toast = Toast.makeText(context.applicationContext, text, duration)
        activeToast = toast
        toast.show()
    }
}
