package com.map2drone.m2d.format

/** Fixed constants of the ``.m2d`` contract. */
object M2dConstants {
    const val FORMAT = "M2D"
    const val FORMAT_VERSION = "1.0"
    const val PRODUCER_WEB = "MAP2DRONE_WEB"
    const val PRODUCER_FLIGHT = "MAP2DRONE_FLIGHT"

    /** Naming convention: ``{lineage_id}_{version:04d}.m2d``. */
    fun filename(lineageId: String, version: Int): String =
        "${lineageId}_${version.toString().padStart(4, '0')}.m2d"
}