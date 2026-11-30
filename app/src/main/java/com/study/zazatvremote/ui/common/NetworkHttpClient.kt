package com.study.zazatvremote.ui.common

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object NetworkHttpClient {
    val shared: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .build()
    }
}
