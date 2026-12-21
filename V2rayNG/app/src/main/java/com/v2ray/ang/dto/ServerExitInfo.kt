package com.v2ray.ang.dto

import java.io.Serializable

/**
 * Real egress identity observed by sending an IP-echo request through the node itself.
 * `null` wherever this type is used means the exit could not be confirmed.
 */
data class ServerExitInfo(
    val ip: String,
    val countryCode: String?,
    val city: String?,
) : Serializable
