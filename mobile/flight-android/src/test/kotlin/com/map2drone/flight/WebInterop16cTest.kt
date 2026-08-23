package com.map2drone.flight

import com.map2drone.flight.library.FileSystemMissionLibraryRepository
import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.flight.library.buildMissionDetail
import com.map2drone.flight.library.buildMissionSummary
import com.map2drone.flight.library.classifyIntegrity
import com.map2drone.flight.mission.MissionRepository
import com.map2drone.flight.preflight.CheckStatus
import com.map2drone.flight.preflight.PreflightService
import com.map2drone.flight.ui.fly.FlyStatus
import com.map2drone.flight.ui.fly.flyStatus
import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dInvalidKind
import com.map2drone.m2d.format.M2dPayload
import com.map2drone.m2d.format.M2dProducer
import com.map2drone.m2d.format.M2dReadResult
import com.map2drone.m2d.format.M2dReader
import com.map2drone.m2d.format.M2dWriter
import com.map2drone.m2d.geometry.Coordinate
import com.map2drone.m2d.geometry.Geodesy
import com.map2drone.m2d.mission.CaptureMode
import com.map2drone.m2d.sim.SimulatorAdapter
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 16C — capture-mode contract coverage (TIME / DISTANCE / NONE).
 *
 * New fixtures produced by the REAL repaired Web pipeline:
 *  - F6_area_grid_none     AREA_GRID + ``capture_mode=NONE``  (camera present:
 *                          the engine still reports a TIME interval, but the
 *                          user's NONE choice is the normative plan)
 *  - F7_corridor_distance  LINEAR_CORRIDOR + ``capture_mode=DISTANCE``
 *                          (spacing copied verbatim from the Capture Interval
 *                          engine's ``required_photo_spacing_m`` = 24.976 m)
 *
 * Also closes the 16B debt items on real bytes:
 *  - F10: Flight consumes ``metrics.total_distance_m`` verbatim.
 *  - F9: reader validates waypoint positions and lineage id (typed rejects).
 *  - F11: integrity classification is driven by [M2dInvalidKind], never by
 *    substring matching over error messages.
 */
class WebInterop16cTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader.getResource("fixtures16a/$name")) { "missing fixture $name" }
            .readBytes().decodeToString()

    private fun payloadOf(raw: String): JsonObject =
        Json.parseToJsonElement(raw).jsonObject["payload"]!!.jsonObject

    private fun newLibrary(): FileSystemMissionLibraryRepository =
        FileSystemMissionLibraryRepository(Files.createTempDirectory("m2dlib16c").toFile().apply { deleteOnExit() })

    /** Re-signs a mutated payload so only the intended field differs. */
    private fun resignWithPayload(raw: String, transform: (MutableMap<String, kotlinx.serialization.json.JsonElement>) -> Unit): String {
        val envelope = Json.decodeFromString(M2dEnvelope.serializer(), raw)
        val payload = JsonObject(envelope.payload.jsonObject.toMutableMap().also(transform))
        return M2dWriter.serialize(
            M2dEnvelope(
                format = envelope.format,
                formatVersion = envelope.formatVersion,
                mission = envelope.mission.copy(version = 2, parentVersion = 1, modificationReason = "16c-tamper"),
                payload = payload,
                sha256 = M2dPayload(payload).sha256,
            ),
        )
    }

    // ── NONE — normative plan from real Web bytes ─────────────────────────────

    @Test
    fun `NONE fixture opens with bare plan and no photo triggers`() {
        val raw = fixture("F6_area_grid_none.m2d")
        assertTrue(M2dReader.read(raw) is M2dReadResult.Success)
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals(CaptureMode.NONE, doc.capturePlan.mode)
        assertNull(doc.capturePlan.intervalSeconds)
        assertNull(doc.capturePlan.spacingMeters)
        // Explicit check: NONE never generates photographic triggers.
        assertTrue(doc.waypoints.none { it.isPhotoTrigger })
        assertEquals(140, doc.waypoints.size)
        // Engine metrics travel verbatim; the PLAN governs triggering.
        assertEquals(10290.0, payloadOf(raw)["metrics"]!!.jsonObject["photo_count"]!!.jsonPrimitive.doubleOrNull!!)
    }

    @Test
    fun `NONE mission renders in library summary and detail`() = runTest {
        val library = newLibrary()
        val raw = fixture("F6_area_grid_none.m2d")
        val entry = library.import(raw, "f6.m2d").getOrThrow()
        assertEquals(MissionIntegrity.VALID, entry.integrity)
        assertEquals(140, entry.waypointCount)
        val doc = MissionRepository.open(library.readMissionRaw(entry.id).getOrThrow()).getOrThrow()
        val detail = buildMissionDetail(entry, doc)
        assertEquals("NONE", detail.captureMode)
        assertNull(detail.captureIntervalSeconds)
        assertNull(detail.captureSpacingMeters)
        assertEquals("Phantom 4 RTK", detail.droneName)
    }

    @Test
    fun `NONE mission passes preflight and reaches PREPARED`() = runTest {
        val library = newLibrary()
        val raw = fixture("F6_area_grid_none.m2d")
        val entry = library.import(raw, "f6.m2d").getOrThrow()
        val doc = MissionRepository.open(library.readMissionRaw(entry.id).getOrThrow()).getOrThrow()
        val aircraft = SimulatorAdapter(doc)
        val telemetry = if (aircraft.connect().isSuccess) aircraft.advance() else null
        val preflight = PreflightService().evaluate(
            integrity = entry.integrity,
            document = doc,
            aircraft = aircraft,
            telemetry = telemetry,
            rtk = telemetry?.rtk,
        )
        assertTrue(preflight.canStart, preflight.checks.joinToString { "${it.id}=${it.status}" })
        assertEquals(CheckStatus.PASS, preflight.checks.first { it.id == "mission" }.status)
        assertEquals(FlyStatus.PREPARED, flyStatus(buildMissionSummary(entry, raw)))
    }

    // ── DISTANCE — engine spacing copied exactly ──────────────────────────────

    @Test
    fun `DISTANCE fixture carries the persisted spacing bit-exact`() {
        val raw = fixture("F7_corridor_distance.m2d")
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals(CaptureMode.DISTANCE, doc.capturePlan.mode)
        assertNull(doc.capturePlan.intervalSeconds, "DISTANCE plans carry no time trigger")
        val persisted = payloadOf(raw)["capture_plan"]!!.jsonObject["photo_spacing_m"]!!.jsonPrimitive.doubleOrNull!!
        assertEquals(24.976, persisted)
        assertEquals(persisted, doc.capturePlan.spacingMeters!!, 0.0)
        assertEquals(9, doc.waypoints.size)
    }

    @Test
    fun `DISTANCE mission passes preflight with spacing surfaced in detail`() = runTest {
        val library = newLibrary()
        val raw = fixture("F7_corridor_distance.m2d")
        val entry = library.import(raw, "f7.m2d").getOrThrow()
        val doc = MissionRepository.open(library.readMissionRaw(entry.id).getOrThrow()).getOrThrow()
        val detail = buildMissionDetail(entry, doc)
        assertEquals("DISTANCE", detail.captureMode)
        assertEquals(24.976, detail.captureSpacingMeters!!, 0.0)
        assertNull(detail.captureIntervalSeconds)
        val aircraft = SimulatorAdapter(doc)
        val telemetry = if (aircraft.connect().isSuccess) aircraft.advance() else null
        val preflight = PreflightService().evaluate(
            integrity = entry.integrity,
            document = doc,
            aircraft = aircraft,
            telemetry = telemetry,
            rtk = telemetry?.rtk,
        )
        assertTrue(preflight.canStart, preflight.checks.joinToString { "${it.id}=${it.status}" })
        assertEquals(FlyStatus.PREPARED, flyStatus(buildMissionSummary(entry, raw)))
    }

    // ── Mode coherence at the consumer ─────────────────────────────────────────

    @Test
    fun `explicit NONE is never upgraded from a legacy interval block`() {
        val payload = buildJsonObject {
            put("schema_version", JsonPrimitive("1.0"))
            put("mission_type", JsonPrimitive("grid"))
            put("waypoints", JsonArray(emptyList()))
            put("capture_plan", buildJsonObject { put("mode", JsonPrimitive("NONE")) })
            put("capture_interval", buildJsonObject { put("recommended_interval_s", JsonPrimitive(3)) })
        }
        val raw = M2dWriter.serialize(M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB))
        assertEquals(CaptureMode.NONE, MissionRepository.open(raw).getOrThrow().capturePlan.mode)
    }

    @Test
    fun `malformed mode string invents nothing and stays NONE`() {
        val payload = buildJsonObject {
            put("schema_version", JsonPrimitive("1.0"))
            put("mission_type", JsonPrimitive("grid"))
            put("waypoints", JsonArray(emptyList()))
            put("capture_plan", buildJsonObject { put("mode", JsonPrimitive("EXPRESS")) })
            put("capture_interval", buildJsonObject { put("recommended_interval_s", JsonPrimitive(3)) })
        }
        val raw = M2dWriter.serialize(M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB))
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals(CaptureMode.NONE, doc.capturePlan.mode)
        assertNull(doc.capturePlan.intervalSeconds)
    }

    // ── F10 — metric distance consumed verbatim, haversine only as fallback ───

    @Test
    fun `metric distance is consumed verbatim from every real fixture`() {
        for (file in listOf("F1_area_grid_time.m2d", "F6_area_grid_none.m2d", "F7_corridor_distance.m2d")) {
            val raw = fixture(file)
            val doc = MissionRepository.open(raw).getOrThrow()
            val metric = payloadOf(raw)["metrics"]!!.jsonObject["total_distance_m"]!!.jsonPrimitive.doubleOrNull!!
            assertEquals(metric, doc.totalDistanceMeters, 1e-9, file)
            assertEquals(metric, doc.metricsTotalDistanceMeters!!, 0.0, file)
        }
    }

    @Test
    fun `haversine remains the fallback only when metrics are absent`() {
        val payload = buildJsonObject {
            put("schema_version", JsonPrimitive("1.0"))
            put("mission_type", JsonPrimitive("grid"))
            put("waypoints", JsonArray(listOf(
                buildJsonObject {
                    put("latitude", JsonPrimitive(37.35)); put("longitude", JsonPrimitive(-5.99))
                    put("altitude_m", JsonPrimitive(120.0)); put("heading_deg", JsonPrimitive(90.0))
                },
                buildJsonObject {
                    put("latitude", JsonPrimitive(37.36)); put("longitude", JsonPrimitive(-5.99))
                    put("altitude_m", JsonPrimitive(120.0)); put("heading_deg", JsonPrimitive(90.0))
                },
            )))
        }
        val raw = M2dWriter.serialize(M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB))
        val doc = MissionRepository.open(raw).getOrThrow()
        assertNull(doc.metricsTotalDistanceMeters)
        val expected = Geodesy.haversineMeters(Coordinate(37.35, -5.99), Coordinate(37.36, -5.99))
        assertEquals(expected, doc.totalDistanceMeters, 1e-9)
    }

    // ── F9 — typed validation of positions and lineage ─────────────────────────

    @Test
    fun `out-of-range or missing coordinates are rejected with typed reasons`() {
        fun firstWpMutation(mutate: (MutableMap<String, kotlinx.serialization.json.JsonElement>) -> Unit): String =
            resignWithPayload(fixture("F2_corridor_time.m2d")) { payload ->
                val arr = payload["waypoints"]!!.jsonArray.toMutableList()
                payload["waypoints"] = JsonArray(listOf(JsonObject(arr[0].jsonObject.toMutableMap().also(mutate))) + arr.drop(1))
            }

        val lat999 = firstWpMutation { it["latitude"] = JsonPrimitive(999.0) }
        val result999 = MissionRepository.open(lat999)
        assertTrue(result999.isFailure)
        assertTrue(result999.exceptionOrNull()!!.message!!.contains("latitude out of range"))

        val lat91 = firstWpMutation { it["latitude"] = JsonPrimitive(91.0) }
        assertTrue(MissionRepository.open(lat91).exceptionOrNull()!!.message!!.contains("latitude out of range"))

        val lon200 = firstWpMutation { it["longitude"] = JsonPrimitive(200.0) }
        assertTrue(MissionRepository.open(lon200).exceptionOrNull()!!.message!!.contains("longitude out of range"))

        val missingLat = firstWpMutation { it.remove("latitude") }
        val missingResult = MissionRepository.open(missingLat)
        assertTrue(missingResult.isFailure)
        assertTrue(missingResult.exceptionOrNull()!!.message!!.contains("missing latitude"))

        // Boundary values stay legal.
        val lat90 = firstWpMutation { it["latitude"] = JsonPrimitive(90.0) }
        assertTrue(MissionRepository.open(lat90).isSuccess)

        // The library stores such files gracefully but marks them INVALID.
        runTest {
            val library = newLibrary()
            val entry = library.import(lat999, "corrupt.m2d").getOrThrow()
            assertEquals(MissionIntegrity.INVALID, entry.integrity)
        }
    }

    @Test
    fun `empty lineage id is rejected with EMPTY_LINEAGE kind`() {
        val envelope = Json.decodeFromString(M2dEnvelope.serializer(), fixture("F2_corridor_time.m2d"))
        val broken = envelope.copy(mission = envelope.mission.copy(lineageId = ""))
        val result = M2dReader.read(broken)
        assertTrue(result is M2dReadResult.Invalid)
        assertEquals(M2dInvalidKind.EMPTY_LINEAGE, result.kind)
        assertEquals(MissionIntegrity.INVALID, classifyIntegrity(M2dWriter.serialize(broken)))
    }

    // ── F11 — classification driven by typed kinds, not substrings ─────────────

    @Test
    fun `integrity classification maps every invalid kind deterministically`() {
        val envelope = Json.decodeFromString(M2dEnvelope.serializer(), fixture("F2_corridor_time.m2d"))

        val flippedSha = envelope.copy(sha256 = ("0" + envelope.sha256.drop(1)).let {
            if (it == envelope.sha256) "1" + envelope.sha256.drop(1) else it
        })
        assertEquals(MissionIntegrity.CHECKSUM_ERROR, classifyIntegrity(M2dWriter.serialize(flippedSha)))

        assertEquals(
            MissionIntegrity.UNSUPPORTED_VERSION,
            classifyIntegrity(M2dWriter.serialize(envelope.copy(formatVersion = "99.0"))),
        )
        assertEquals(
            MissionIntegrity.INVALID,
            classifyIntegrity(M2dWriter.serialize(envelope.copy(format = "M1D"))),
        )
        assertEquals(
            MissionIntegrity.INVALID,
            classifyIntegrity(M2dWriter.serialize(envelope.copy(mission = envelope.mission.copy(version = 0)))),
        )
        assertEquals(MissionIntegrity.READ_ERROR, classifyIntegrity("{not json at all"))
    }

    @Test
    fun `legacy pre-fix export keeps opening after 16C hardening`() {
        val raw = fixture("Legacy_flat_nulls.m2d")
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals(9, doc.waypoints.size)
        assertEquals(CaptureMode.TIME, doc.capturePlan.mode)
        assertEquals(3.0, doc.capturePlan.intervalSeconds!!)
        // Coordinates valid → no F9 rejection; metrics present → F10 consumption.
        assertFalse(payloadOf(raw)["metrics"] is JsonNull)
        assertEquals(
            payloadOf(raw)["metrics"]!!.jsonObject["total_distance_m"]!!.jsonPrimitive.doubleOrNull!!,
            doc.totalDistanceMeters,
            1e-9,
        )
    }

    @Test
    fun `double export stability holds for the 16C fixtures through backend contract`() {
        // Backend gates cover double-export stability (pytest 16C); here we pin
        // that re-reading the same verbatim bytes yields identical documents.
        for (file in listOf("F6_area_grid_none.m2d", "F7_corridor_distance.m2d")) {
            val raw = fixture(file)
            val d1 = MissionRepository.open(raw).getOrThrow()
            val d2 = MissionRepository.open(raw).getOrThrow()
            assertEquals(d1, d2, file)
        }
    }
}
