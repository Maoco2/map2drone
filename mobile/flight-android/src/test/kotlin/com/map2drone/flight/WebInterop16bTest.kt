package com.map2drone.flight

import com.map2drone.flight.library.FileSelectedMissionStore
import com.map2drone.flight.library.FileSystemMissionLibraryRepository
import com.map2drone.flight.library.MissionIntegrity
import com.map2drone.flight.library.buildMissionDetail
import com.map2drone.flight.library.buildMissionSummary
import com.map2drone.flight.library.classifyIntegrity
import com.map2drone.flight.library.resolveSelectedMission
import com.map2drone.flight.map.MapState
import com.map2drone.flight.mission.MissionRepository
import com.map2drone.flight.preflight.CheckStatus
import com.map2drone.flight.preflight.PreflightService
import com.map2drone.flight.ui.fly.FlyStatus
import com.map2drone.flight.ui.fly.combineFlyState
import com.map2drone.flight.ui.fly.flyStatus
import com.map2drone.flight.live.AircraftLiveState
import com.map2drone.m2d.format.M2dEnvelope
import com.map2drone.m2d.format.M2dPayload
import com.map2drone.m2d.format.M2dProducer
import com.map2drone.m2d.format.M2dReadResult
import com.map2drone.m2d.format.M2dReader
import com.map2drone.m2d.format.M2dWriter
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 16B — Web UMM contract repair, verified end-to-end on real bytes.
 *
 * Fixtures under ``/fixtures16a`` were regenerated through the REPAIRED Web
 * pipeline (planner engines now run ``build_universal_mission`` at planning
 * time; the exporter serializes a null-free normative payload):
 *
 *  - F1_area_grid_time      AREA_GRID, capture TIME (camera present)
 *  - F2_corridor_time       LINEAR_CORRIDOR, capture TIME
 *  - F3_area_grid_nocamera  AREA_GRID without camera (planner still emits an
 *                           interval — documented 16A finding)
 *  - F5_corridor_curved     LINEAR_CORRIDOR + turn_radius AUTO (curved turns)
 *  - Legacy_flat_nulls      pre-16B export kept verbatim to pin BACKWARD
 *                           compatibility of the hardened reader (explicit
 *                           JSON-null optional blocks must stay interpretable)
 *
 * 16A findings resolved in 16B: H1 (null-free contract + tolerant parser),
 * H2 (per-waypoint curve sizes applied from the engine plan), H3 (normative
 * altitude_mode), profiles/name/identity persisted from the mission row (H4).
 * H5 is reclassified by design: TIME capture is a global/segmental plan, so
 * per-waypoint photo triggers are intentionally absent while
 * ``metrics.photo_count`` carries the plan total.
 *
 * Fase 16C closes F9/F10/F11 (typed validation, metric distance, typed
 * integrity) — see [WebInterop16cTest].
 */
class WebInterop16bTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader.getResource("fixtures16a/$name")) { "missing fixture $name" }
            .readBytes().decodeToString()

    private fun payloadOf(raw: String): JsonObject =
        Json.parseToJsonElement(raw).jsonObject["payload"]!!.jsonObject

    private fun newLibrary(): FileSystemMissionLibraryRepository =
        FileSystemMissionLibraryRepository(Files.createTempDirectory("m2dlib16b").toFile().apply { deleteOnExit() })

    // ── Real Web exports are Flight-ready on VERBATIM bytes ──────────────────

    @Test
    fun `real web exports open end-to-end with zero null blocks`() {
        val expected = mapOf(
            "F1_area_grid_time.m2d" to 140,
            "F2_corridor_time.m2d" to 9,
            "F3_area_grid_nocamera.m2d" to 140,
            "F5_corridor_curved.m2d" to 12,
        )
        for ((file, count) in expected) {
            val raw = fixture(file)
            assertTrue(M2dReader.read(raw) is M2dReadResult.Success, "$file envelope should validate")
            val doc = MissionRepository.open(raw).getOrThrow()
            assertEquals(count, doc.waypoints.size, "$file waypoints")
            // Contract: the .m2d payload contains NO explicit JSON nulls anywhere.
            assertTrue(
                payloadOf(raw).values.none { it is JsonNull },
                "$file top-level payload must be null-free",
            )
        }
    }

    @Test
    fun `library imports real web missions as VALID with names and provenance`() = runTest {
        val library = newLibrary()
        val expected = mapOf(
            "F1_area_grid_time.m2d" to ("grid" to 140),
            "F2_corridor_time.m2d" to ("linear_corridor" to 9),
            "F3_area_grid_nocamera.m2d" to ("grid" to 140),
            "F5_corridor_curved.m2d" to ("linear_corridor" to 12),
        )
        for ((file, typeAndCount) in expected) {
            val entry = library.import(fixture(file), file).getOrThrow()
            assertEquals(MissionIntegrity.VALID, entry.integrity, file)
            assertEquals("MAP2DRONE_WEB", entry.producer, file)
            assertEquals(1, entry.missionVersion, file)
            assertTrue(entry.lineageId.isNotBlank(), file)
            assertEquals(typeAndCount.first, entry.missionType, file)
            assertEquals(typeAndCount.second, entry.waypointCount, file)
        }
        assertEquals(expected.size, library.list().size)
    }

    // ── Legacy backward compatibility: pre-16B exports keep working ──────────

    @Test
    fun `legacy pre-fix export with null blocks still opens and flies after hardening`() {
        val raw = fixture("Legacy_flat_nulls.m2d")
        assertTrue(M2dReader.read(raw) is M2dReadResult.Success)
        assertEquals(JsonNull, payloadOf(raw)["capture_plan"], "legacy fixture keeps its null block")
        assertEquals(JsonNull, payloadOf(raw)["drone_profile"])
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals(9, doc.waypoints.size)
        assertEquals(CaptureMode.TIME, doc.capturePlan.mode, "reader derives TIME from legacy capture_interval")
        assertEquals(3.0, doc.capturePlan.intervalSeconds!!)
        assertNull(doc.capturePlan.spacingMeters)
        assertEquals("Mission", doc.name, "legacy payload has no name -> documented literal fallback")
        assertEquals(6.85, doc.speedMps, "mission-level speed comes from flat parameters.speed_ms")
        assertEquals(0.0, doc.waypoints.first().speedMps, "legacy per-waypoint speeds were null -> parser default")
    }

    @Test
    fun `legacy pre-fix export imports into the library as VALID`() = runTest {
        val library = newLibrary()
        val entry = library.import(fixture("Legacy_flat_nulls.m2d"), "legacy.m2d").getOrThrow()
        assertEquals(MissionIntegrity.VALID, entry.integrity)
        assertEquals("MAP2DRONE_WEB", entry.producer)
        assertEquals(9, entry.waypointCount)
        val summary = buildMissionSummary(entry, library.readMissionRaw(entry.id).getOrThrow())
        assertNull(summary.droneName, "pre-fix payload carried null profiles -> placeholders")
        assertNull(summary.cameraName)
    }

    // ── Field-by-field parity (verbatim copies, no derivation) ────────────────

    @Test
    fun `document copies waypoint fields verbatim including per-waypoint speed`() {
        for (file in listOf("F1_area_grid_time.m2d", "F2_corridor_time.m2d", "F5_corridor_curved.m2d")) {
            val raw = fixture(file)
            val doc = MissionRepository.open(raw).getOrThrow()
            val wps = payloadOf(raw)["waypoints"]!!.jsonArray
            assertEquals(wps.size, doc.waypoints.size, file)
            wps.forEachIndexed { i, el ->
                val wp = el.jsonObject
                val mw = doc.waypoints[i]
                assertEquals(wp["latitude"]!!.jsonPrimitive.doubleOrNull!!, mw.latitude, "$file wp$i lat")
                assertEquals(wp["longitude"]!!.jsonPrimitive.doubleOrNull!!, mw.longitude, "$file wp$i lon")
                assertEquals(wp["altitude_m"]!!.jsonPrimitive.doubleOrNull!!, mw.altitudeMslMeters, "$file wp$i alt")
                assertEquals(wp["heading_deg"]!!.jsonPrimitive.doubleOrNull!!, mw.headingDeg, "$file wp$i hdg")
                assertEquals(wp["speed_mps"]!!.jsonPrimitive.doubleOrNull!!, mw.speedMps, "$file wp$i speed")
                assertEquals(wp["curve_size_m"]!!.jsonPrimitive.doubleOrNull!!, mw.turnRadiusMeters, "$file wp$i curve")
            }
        }
    }

    @Test
    fun `speed comes from parameters and rich capture TIME plan travels complete`() {
        val area = MissionRepository.open(fixture("F1_area_grid_time.m2d")).getOrThrow()
        assertEquals(8.22, area.speedMps)
        assertEquals(CaptureMode.TIME, area.capturePlan.mode)
        assertEquals(3.648, area.capturePlan.intervalSeconds!!, "scientific interval is the planner value")
        assertEquals(24.648, area.capturePlan.spacingMeters!!)

        val corridor = MissionRepository.open(fixture("F2_corridor_time.m2d")).getOrThrow()
        assertEquals(6.85, corridor.speedMps)
        assertEquals(CaptureMode.TIME, corridor.capturePlan.mode)
        assertEquals(3.648, corridor.capturePlan.intervalSeconds!!)
        assertEquals(20.54, corridor.capturePlan.spacingMeters!!)
    }

    @Test
    fun `corridor geometry is carried opaquely and not interpreted`() {
        val raw = fixture("F2_corridor_time.m2d")
        val p = payloadOf(raw)
        assertTrue(p["geometry"]!!.jsonObject.containsKey("centerline_geojson"))
        assertTrue(p.containsKey("flight_lines_geojson"))
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals(9, doc.waypoints.size)
        assertEquals("linear_corridor", doc.missionType)
    }

    @Test
    fun `curved-turn AUTO radius reaches waypoints as real curve sizes`() {
        val raw = fixture("F5_corridor_curved.m2d")
        val doc = MissionRepository.open(raw).getOrThrow()
        val trr = payloadOf(raw)["turn_radius_result"]!!.jsonObject
        assertEquals("AUTO", trr["mode"]!!.jsonPrimitive.content)
        assertEquals(13.021057521235083, trr["radius_m"]!!.jsonPrimitive.doubleOrNull!!, 1e-9)
        val pcs = trr["per_waypoint_curve_size"]!!.jsonObject
        assertEquals(6, pcs.size)
        // Every planned turn index carries its engine value verbatim...
        for ((idx, value) in pcs) {
            val wp = doc.waypoints[idx.toInt()]
            assertEquals(value.jsonPrimitive.doubleOrNull!!, wp.turnRadiusMeters, "turn wp$idx")
        }
        // ...and the repaired save path applied the full turn surface (12 wps).
        assertEquals(12, doc.waypoints.count { it.turnRadiusMeters > 0.0 })
        assertEquals(13.021057521235083, doc.waypoints.first { it.turnRadiusMeters > 0.0 }.turnRadiusMeters, 1e-9)
    }

    @Test
    fun `profiles and name travel from the mission row so detail renders real values`() = runTest {
        val library = newLibrary()
        val raw = fixture("F2_corridor_time.m2d")
        val entry = library.import(raw, "f2.m2d").getOrThrow()
        val summary = buildMissionSummary(entry, library.readMissionRaw(entry.id).getOrThrow())
        assertEquals("Phantom 4 RTK", summary.droneName)
        assertEquals("1\" CMOS 20 MP", summary.cameraName)
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals("AUDIT F2_corridor_time Mission", doc.name)
        val detail = buildMissionDetail(entry, doc)
        assertEquals("Phantom 4 RTK", detail.droneName)
        assertEquals("1\" CMOS 20 MP", detail.cameraName)
        assertFalse(detail.droneName.isNullOrBlank())
    }

    @Test
    fun `photo triggers stay absent because TIME is a global plan - photo_count is authoritative`() {
        val raw = fixture("F1_area_grid_time.m2d")
        val doc = MissionRepository.open(raw).getOrThrow()
        assertTrue(doc.waypoints.none { it.isPhotoTrigger })
        assertEquals(CaptureMode.TIME, doc.capturePlan.mode)
        assertEquals(10290.0, payloadOf(raw)["metrics"]!!.jsonObject["photo_count"]!!.jsonPrimitive.doubleOrNull!!)
    }

    @Test
    fun `distance shown on Flight comes from the persisted engine metric`() {
        // Cerrado en Fase 16C (F10): the document consumes metrics.total_distance_m.
        val raw = fixture("F2_corridor_time.m2d")
        val doc = MissionRepository.open(raw).getOrThrow()
        val metricDistance = payloadOf(raw)["metrics"]!!.jsonObject["total_distance_m"]!!.jsonPrimitive.doubleOrNull!!
        assertEquals(metricDistance, doc.totalDistanceMeters, 1e-9)
    }

    @Test
    fun `gsd displayed on Flight is copied verbatim from metrics`() = runTest {
        val library = newLibrary()
        val raw = fixture("F2_corridor_time.m2d")
        val entry = library.import(raw, "f2.m2d").getOrThrow()
        val detail = buildMissionDetail(entry, MissionRepository.open(library.readMissionRaw(entry.id).getOrThrow()).getOrThrow())
        assertEquals(2.7386, detail.gsdCm!!, 1e-9)
    }

    // ── Detail / Preflight / Fly preparation (no DJI hardware needed) ─────────

    @Test
    fun `web mission passes preflight and reaches PREPARED with visible geometry`() = runTest {
        val library = newLibrary()
        val raw = fixture("F2_corridor_time.m2d")
        val entry = library.import(raw, "f2.m2d").getOrThrow()
        val doc = MissionRepository.open(library.readMissionRaw(entry.id).getOrThrow()).getOrThrow()

        val detail = buildMissionDetail(entry, doc)
        assertEquals("TIME", detail.captureMode)
        assertEquals(100.0, detail.altitudeMeters!!)
        assertEquals(9, detail.waypoints.size)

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
        assertEquals(CheckStatus.PASS, preflight.checks.first { it.id == "waypoints" }.status)

        val summary = buildMissionSummary(entry, raw)
        assertEquals(FlyStatus.PREPARED, flyStatus(summary))
        val flyState = combineFlyState(summary, AircraftLiveState())
        assertEquals(entry.id, flyState.mission?.entry?.id)

        val mapState = MapState.of(summary.waypoints, home = summary.waypoints.first(), position = null, currentWaypointIndex = null, nextWaypointIndex = null, headingDeg = null)
        assertEquals(9, mapState.waypoints.size)
    }

    @Test
    fun `selected mission store round-trips a web import`() = runTest {
        val library = newLibrary()
        val raw = fixture("F2_corridor_time.m2d")
        val entry = library.import(raw, "f2.m2d").getOrThrow()
        val storeFile = Files.createTempDirectory("sel16b").resolve("selected.txt").toFile().apply { deleteOnExit() }
        val store = FileSelectedMissionStore(storeFile)
        store.set(entry.id)
        assertEquals(entry.id, store.get())
        val resolved = resolveSelectedMission(library, store.get())
        assertEquals(entry.id, resolved?.entry?.id)
        assertEquals(9, resolved?.waypoints?.size)
        store.clear()
        assertNull(store.get())
    }

    // ── Round-trip structural: reader → writer → reader ───────────────────────

    @Test
    fun `round trip through M2dWriter preserves lineage version chain and checksum`() {
        val raw = fixture("F1_area_grid_time.m2d")
        val envelope = Json.decodeFromString(M2dEnvelope.serializer(), raw)
        val originalSha = envelope.sha256

        val next = M2dWriter.writeNewVersion(
            previous = envelope,
            newPayload = envelope.payload,
            producer = M2dProducer.MAP2DRONE_FLIGHT,
            modificationReason = "16b round-trip",
        )
        assertEquals(envelope.mission.lineageId, next.mission.lineageId)
        assertEquals(2, next.mission.version)
        assertEquals(1, next.mission.parentVersion)
        assertEquals(originalSha, next.sha256)
        assertEquals(originalSha, M2dPayload(envelope.payload).sha256)

        val serialized = M2dWriter.serialize(next)
        assertTrue(M2dReader.read(serialized) is M2dReadResult.Success)
        val reopened = MissionRepository.open(serialized).getOrThrow()
        assertEquals(envelope.mission.lineageId, reopened.lineageId)
        assertEquals(140, reopened.waypoints.size)

        val initial = M2dWriter.writeInitial(envelope.payload, M2dProducer.MAP2DRONE_WEB)
        assertEquals(envelope.mission.lineageId, initial.mission.lineageId, "mission_id anchors lineage")
        assertEquals(originalSha, initial.sha256)
    }

    // ── Negative cases: reject or accept strictly by contract ─────────────────

    @Test
    fun `tampered checksum is rejected as CHECKSUM_ERROR`() {
        val env = Json.decodeFromString(M2dEnvelope.serializer(), fixture("F1_area_grid_time.m2d"))
        val flipped = if (env.sha256[0] != '0') '0' else '1'
        val tampered = env.copy(sha256 = flipped + env.sha256.drop(1))
        assertNotEquals(env.sha256, tampered.sha256)
        val raw = M2dWriter.serialize(tampered)
        val result = M2dReader.read(raw)
        assertTrue(result is M2dReadResult.Invalid)
        assertTrue(result.reason.contains("sha256 mismatch"))
        assertEquals(MissionIntegrity.CHECKSUM_ERROR, classifyIntegrity(raw))
    }

    @Test
    fun `wrong format marker is rejected`() {
        val env = Json.decodeFromString(M2dEnvelope.serializer(), fixture("F1_area_grid_time.m2d"))
        val raw = M2dWriter.serialize(env.copy(format = "M1D"))
        val result = M2dReader.read(raw)
        assertTrue(result is M2dReadResult.Invalid)
        assertTrue(result.reason.contains("format"))
        assertEquals(MissionIntegrity.INVALID, classifyIntegrity(raw))
    }

    @Test
    fun `future format_version is UNSUPPORTED_VERSION not silently accepted`() {
        val env = Json.decodeFromString(M2dEnvelope.serializer(), fixture("F1_area_grid_time.m2d"))
        val raw = M2dWriter.serialize(env.copy(formatVersion = "99.0"))
        val result = M2dReader.read(raw)
        assertTrue(result is M2dReadResult.Invalid)
        assertEquals(MissionIntegrity.UNSUPPORTED_VERSION, classifyIntegrity(raw))
    }

    @Test
    fun `payload without waypoints stays checksum-valid but yields empty plan`() {
        val envelope = Json.decodeFromString(M2dEnvelope.serializer(), fixture("F2_corridor_time.m2d"))
        val stripped = JsonObject(envelope.payload.jsonObject.filterKeys { it != "waypoints" })
        val raw = M2dWriter.serialize(
            M2dEnvelope(envelope.format, envelope.formatVersion, envelope.mission, stripped, M2dPayload(stripped).sha256),
        )
        assertEquals(MissionIntegrity.VALID, classifyIntegrity(raw))
        val doc = MissionRepository.open(raw).getOrThrow()
        assertEquals(0, doc.waypoints.size)
    }

    // Fase 16C: the reader now validates coordinates and lineage (F9) and
    // classifies rejections by typed kind (F11) — those cases moved to
    // WebInterop16cTest.

    @Test
    fun `missions without camera profile or turn plan open fine`() {
        val raw = syntheticPayloadEnvelope(captureInterval = false)
        val doc = MissionRepository.open(raw).getOrThrow()
        val detail = buildMissionDetail(libraryEntryPlaceholder(), doc)
        assertNull(detail.cameraName)
        assertNull(detail.turnRadiusMeters)
    }

    @Test
    fun `NONE capture is preserved verbatim and never upgraded to TIME`() {
        val doc = MissionRepository.open(syntheticPayloadEnvelope(captureInterval = false)).getOrThrow()
        assertEquals(CaptureMode.NONE, doc.capturePlan.mode)
        assertNull(doc.capturePlan.intervalSeconds)
        assertNull(doc.capturePlan.spacingMeters)
    }

    @Test
    fun `DISTANCE mode declared in a rich capture_plan is honored without derivation`() {
        val payload = buildJsonObject {
            put("schema_version", JsonPrimitive("1.0"))
            put("mission_type", JsonPrimitive("grid"))
            put("waypoints", JsonArray(emptyList()))
            put("capture_plan", buildJsonObject {
                put("mode", JsonPrimitive("DISTANCE"))
                put("photo_spacing_m", JsonPrimitive(20.5))
            })
        }
        val doc = MissionRepository.open(M2dWriter.serialize(M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB))).getOrThrow()
        assertEquals(CaptureMode.DISTANCE, doc.capturePlan.mode)
        assertEquals(20.5, doc.capturePlan.spacingMeters!!)
        assertNull(doc.capturePlan.intervalSeconds)
    }

    // ── helpers ────────────────────────────────────────────────────────────────

    private fun syntheticPayloadEnvelope(captureInterval: Boolean): String {
        val wp = { lat: Double, lon: Double ->
            buildJsonObject {
                put("latitude", JsonPrimitive(lat))
                put("longitude", JsonPrimitive(lon))
                put("altitude_m", JsonPrimitive(120.0))
                put("heading_deg", JsonPrimitive(90.0))
                put("speed_mps", JsonPrimitive(5.0))
                put("curve_size_m", JsonPrimitive(0.0))
                put("action_type", JsonPrimitive(0))
            }
        }
        val payload = buildJsonObject {
            put("schema_version", JsonPrimitive("1.0"))
            put("mission_type", JsonPrimitive("grid"))
            put("name", JsonPrimitive("NONE capture audit"))
            put("waypoints", JsonArray(listOf(wp(37.35, -5.99), wp(37.36, -5.98))))
            if (captureInterval) {
                put("capture_interval", buildJsonObject { put("recommended_interval_s", JsonPrimitive(3)) })
            }
        }
        return M2dWriter.serialize(M2dWriter.writeInitial(payload, M2dProducer.MAP2DRONE_WEB))
    }

    private fun libraryEntryPlaceholder() = com.map2drone.flight.library.LibraryEntry(
        id = "audit",
        fileName = "audit.m2d",
        name = "audit",
        lineageId = "audit",
        missionVersion = 1,
        producer = "MAP2DRONE_WEB",
        missionType = "grid",
        waypointCount = 2,
        integrity = MissionIntegrity.VALID,
        importedAtEpochMs = 0L,
    )
}
