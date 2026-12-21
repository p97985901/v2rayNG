package com.v2ray.ang.dto.entities

import com.v2ray.ang.dto.ServerExitInfo

data class ServerAffiliationInfo(
    var testDelayMillis: Long = 0L,
    var exit: ServerExitInfo? = null,
)
