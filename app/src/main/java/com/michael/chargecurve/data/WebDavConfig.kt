package com.michael.chargecurve.data

/** WebDAV 备份配置（密码为服务商应用密码） */
data class WebDavConfig(
    val name: String = "",
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val storagePath: String = "BatteryHelper"
)
