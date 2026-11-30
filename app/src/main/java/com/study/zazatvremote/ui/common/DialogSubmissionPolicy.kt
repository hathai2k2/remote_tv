package com.study.zazatvremote.ui.common

object DialogSubmissionPolicy {
    fun shouldDismissOnPreview(): Boolean = false
    fun <T> shouldDismissOnSave(validationResult: Result<T>): Boolean = validationResult.isSuccess
}
