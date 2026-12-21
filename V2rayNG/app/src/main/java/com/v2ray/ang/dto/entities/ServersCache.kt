package com.v2ray.ang.dto.entities

import com.v2ray.ang.dto.ServerExitInfo

data class ServersCache(
    val guid: String,
    val profile: ProfileItem,
    val testDelayMillis: Long = 0L,
    val exit: ServerExitInfo? = null,
)
