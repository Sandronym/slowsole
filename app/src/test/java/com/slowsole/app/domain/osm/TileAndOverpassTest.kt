package com.slowsole.app.domain.osm

import com.slowsole.app.domain.geo.GeoMath
import com.slowsole.app.domain.model.GeoPoint
import com.slowsole.app.domain.model.RadarType
import com.slowsole.app.domain.model.RoadSpeedSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileAndOverpassTest {

    @Test
    fun tileBoundingBoxIsApproximately15x15KmAtGermanLatitude() {
        val munichLat = 48.1351
        val munichLon = 11.5820
        val tile = GeoMath.tileKeyFor(munichLat, munichLon)
        val bbox = GeoMath.tileBoundingBox(tile)

        assertTrue(munichLat in bbox.south..bbox.north)
        assertTrue(munichLon in bbox.west..bbox.east)

        val heightMeters = GeoMath.haversineDistanceMeters(bbox.south, munichLon, bbox.north, munichLon)
        val midLat = (bbox.south + bbox.north) / 2.0
        val widthMeters = GeoMath.haversineDistanceMeters(midLat, bbox.west, midLat, bbox.east)

        assertTrue("Expected ~15 km height, got $heightMeters m", heightMeters in 14_500.0..15_500.0)
        assertTrue("Expected ~15 km width, got $widthMeters m", widthMeters in 14_500.0..15_500.0)

        val neighbors = GeoMath.neighborTileKeys(munichLat, munichLon)
        assertTrue(neighbors.contains(tile))
        assertTrue("Expected at least 8 unique neighborhood tiles, got ${neighbors.size}", neighbors.size >= 8)
    }

    @Test
    fun parsesGermanOsmMaxSpeedTokensCorrectly() {
        assertEquals(50, OverpassResponseParser.parseMaxSpeedKmh("DE:urban"))
        assertEquals(100, OverpassResponseParser.parseMaxSpeedKmh("DE:rural"))
        assertEquals(30, OverpassResponseParser.parseMaxSpeedKmh("DE:zone:30"))
        assertEquals(7, OverpassResponseParser.parseMaxSpeedKmh("DE:living_street"))
        assertEquals(80, OverpassResponseParser.parseMaxSpeedKmh("50 mph"))
        assertEquals(120, OverpassResponseParser.parseMaxSpeedKmh("120"))
        assertNull(OverpassResponseParser.parseMaxSpeedKmh("none"))
    }

    @Test
    fun parsesOverpassCamerasEnforcementRelationsAndRoads() {
        val sampleJson = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 101,
                  "lat": 48.1400,
                  "lon": 11.5800,
                  "tags": { "highway": "speed_camera", "maxspeed": "60", "direction": "N" }
                },
                {
                  "type": "node",
                  "id": 201,
                  "lat": 48.1300,
                  "lon": 11.5800
                },
                {
                  "type": "node",
                  "id": 202,
                  "lat": 48.1310,
                  "lon": 11.5800
                },
                {
                  "type": "relation",
                  "id": 301,
                  "tags": { "type": "enforcement", "enforcement": "traffic_signals", "maxspeed": "50" },
                  "members": [
                    { "type": "node", "ref": 201, "role": "from" },
                    { "type": "node", "ref": 202, "role": "device" }
                  ]
                },
                {
                  "type": "way",
                  "id": 401,
                  "tags": { "highway": "primary", "name": "Leopoldstraße", "maxspeed": "DE:urban" },
                  "geometry": [
                    { "lat": 48.1350, "lon": 11.5820 },
                    { "lat": 48.1360, "lon": 11.5820 }
                  ]
                }
              ]
            }
        """.trimIndent()

        val payload = OverpassResponseParser.parse(sampleJson, fetchedAtMs = 5_000L)
        assertEquals(2, payload.cameras.size)
        assertEquals(1, payload.roadSegments.size)

        val fixed = payload.cameras.first { it.id == "osm_node_101" }
        assertEquals(60, fixed.speedLimitKmh)
        assertEquals(0f, fixed.directionDegrees)

        val redLight = payload.cameras.first { it.id == "osm_rel_301" }
        assertEquals(RadarType.RED_LIGHT, redLight.type)
        assertEquals(50, redLight.speedLimitKmh)
        assertNotNull(redLight.directionDegrees)
        assertTrue("Expected ~0° North bearing from 201->202", GeoMath.angularDifferenceDegrees(0.0, redLight.directionDegrees!!.toDouble()) < 5.0)

        val road = payload.roadSegments.first()
        assertEquals(50, road.speedLimitKmh)
        assertEquals("Leopoldstraße", road.roadName)
    }

    @Test
    fun roadLookupPrefersHeadingAlignedRoadOverCrossStreet() {
        val northSouthRoad = RoadSpeedSegment(
            id = "ns",
            points = listOf(GeoPoint(48.1345, 11.5820), GeoPoint(48.1355, 11.5820)),
            speedLimitKmh = 70,
            roadName = "Hauptstraße"
        )
        val eastWestCross = RoadSpeedSegment(
            id = "ew",
            points = listOf(GeoPoint(48.1350, 11.5815), GeoPoint(48.1350, 11.5825)),
            speedLimitKmh = 30,
            roadName = "Seitenstraße"
        )

        val matched = GeoMath.findBestRoadSpeedLimit(
            lat = 48.13502,
            lon = 11.58202,
            headingDegrees = 0f,
            segments = listOf(eastWestCross, northSouthRoad)
        )
        assertEquals("ns", matched?.id)
        assertEquals(70, matched?.speedLimitKmh)
    }

    @Test
    fun parsesMultiDirectionAsOmnidirectionalAndDetectsRedLightNode() {
        assertNull(OverpassResponseParser.parseDirectionDegrees("130;170"))
        assertNull(OverpassResponseParser.parseDirectionDegrees("both"))
        assertEquals(30f, OverpassResponseParser.parseDirectionDegrees("30"))

        val json = """
            {
              "elements": [
                {
                  "type": "node",
                  "id": 7878580198,
                  "lat": 48.1432914,
                  "lon": 11.5735538,
                  "tags": {
                    "highway": "speed_camera",
                    "maxspeed": "50",
                    "direction": "130;170",
                    "speed_camera": "traffic_signals"
                  }
                }
              ]
            }
        """.trimIndent()
        val parsed = OverpassResponseParser.parse(json, 1_000L)
        assertEquals(1, parsed.cameras.size)
        assertEquals(RadarType.RED_LIGHT, parsed.cameras[0].type)
        assertNull(parsed.cameras[0].directionDegrees)
    }

    @Test
    fun approachingNeighborTiles_emptyInCenter_detectsNextTileNearBorder() {
        val tile = GeoMath.tileKeyFor(48.1351, 11.5820)
        val bbox = GeoMath.tileBoundingBox(tile)
        val centerLat = (bbox.south + bbox.north) / 2.0
        val centerLon = (bbox.west + bbox.east) / 2.0

        // Center of 15x15 km tile: 7.5 km away from every edge -> no border prefetch needed yet
        assertTrue(GeoMath.approachingNeighborTileKeys(centerLat, centerLon, headingDegrees = 0f, edgeMarginMeters = 3_000.0).isEmpty())
        assertEquals(1, GeoMath.tilesWithinMargin(centerLat, centerLon, marginMeters = 150.0).size)

        // 1 km south of northern border heading North -> proactively prefetches northern neighbor tile
        val (nearNorthLat, nearNorthLon) = GeoMath.projectPoint(bbox.north, centerLon, 180.0, 1_000.0)
        val approaching = GeoMath.approachingNeighborTileKeys(nearNorthLat, nearNorthLon, headingDegrees = 0f, edgeMarginMeters = 3_000.0)
        assertTrue("Expected approaching northern neighbor tile", approaching.isNotEmpty())
        assertTrue(approaching.any { it.latIndex == tile.latIndex + 1 })
    }
}
