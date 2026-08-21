package com.map2drone.flight

import android.app.Application
import android.content.Context
import com.cySdkyc.clx.Helper

/**
 * Fase 13B — MSDK V4 bootstrap Application (djiV4 flavor only).
 *
 * MSDK 4.18 ships the `dji.sdk.*` classes OUTSIDE the app dex: they are loaded
 * at runtime by `com.cySdkyc.clx.Helper.install(...)` — the class actually
 * present in `com.dji:dji-sdk:4.18` (the legacy `com.secneo.sdk.Helper` name is
 * not part of this artifact). The install must run BEFORE any `dji.sdk.*` class
 * is referenced, so it happens here in [attachBaseContext]. The sim flavor
 * never references DJI classes and must not install anything.
 */
class DjiApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Helper.install(this)
    }
}