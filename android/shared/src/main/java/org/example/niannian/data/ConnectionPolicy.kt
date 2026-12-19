package org.example.niannian.data

import java.net.URI

object ConnectionPolicy {
    fun usbOrigin(defaultOrigin: String): String =
        defaultOrigin.takeIf { URI(it).host in setOf("127.0.0.1", "localhost") } ?: "http://127.0.0.1:8000"

    fun origin(value: String, debug: Boolean): String {
        val uri = try { URI(value.trim()) } catch (_: Exception) {
            throw IllegalArgumentException("服务地址格式不正确。")
        }
        require(uri.host != null && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
            uri.rawPath in listOf("", "/") && (uri.port == -1 || uri.port in 1..65535)) { "请输入不含账号和路径的服务地址。" }
        require(uri.scheme == "https" || (debug && uri.scheme == "http" && localHost(uri.host))) {
            "请使用 HTTPS；调试版也支持本机或私有局域网 IP 的 HTTP。"
        }
        return uri.toASCIIString().trimEnd('/')
    }

    private fun localHost(host: String): Boolean {
        if (host in setOf("127.0.0.1", "localhost")) return true
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { !it.matches(Regex("0|[1-9][0-9]{0,2}")) }) return false
        val ip = parts.map { it.toInt() }
        if (ip.any { it > 255 }) return false
        return ip[0] == 10 || ip[0] == 172 && ip[1] in 16..31 || ip[0] == 192 && ip[1] == 168
    }

    fun invitation(value: String): String {
        val token = value.trim()
        if (token.matches(Regex("[A-Za-z2-7]{8}|[A-Za-z2-7]{16}|(?:[A-Za-z2-7]{4}[- ])(?:[A-Za-z2-7]{4}[- ][A-Za-z2-7]{4}[- ])?[A-Za-z2-7]{4}"))) {
            return token.replace("-", "").replace(" ", "").uppercase()
        }
        require(token.matches(Regex("[A-Za-z0-9_-]{16,512}"))) { "请输入家人提供的 8 位邀请码。" }
        return token
    }

    fun displayPairingCode(token: String): String =
        if (token.matches(Regex("[A-Z2-7]{16}"))) token.chunked(4).joinToString("-") else token
}
