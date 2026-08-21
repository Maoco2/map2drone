package com.map2drone.m2d.log

/** Aircraft platform metadata recorded in a ``.m2dlog`` (Fase 13B). */
data class PlatformMetadata(
    val generation: String,
    val model: String? = null,
    val firmwareVersion: String? = null,
)