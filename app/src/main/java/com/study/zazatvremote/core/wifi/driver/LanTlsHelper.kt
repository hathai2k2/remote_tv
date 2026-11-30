package com.study.zazatvremote.core.wifi.driver

import android.annotation.SuppressLint
import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * TV Samsung Tizen (:8002) và LG webOS (:3001) phát chứng chỉ TLS tự ký nội bộ trên IP LAN.
 * Helper này giới hạn kết nối TLS tự ký đúng tới địa chỉ IP LAN đã chọn của TV.
 */
object LanTlsHelper {

    fun buildLanClient(baseClient: OkHttpClient, expectedHost: String): OkHttpClient {
        @SuppressLint("CustomX509TrustManager")
        val trustManager = object : X509TrustManager {
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty()) {
                    throw java.security.cert.CertificateException("TV không gửi chứng chỉ TLS")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }

        return baseClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier { hostname, _ -> hostname.equals(expectedHost, ignoreCase = true) }
            .build()
    }
}
