package com.example

import com.example.engine.DronePhysicsEngine
import com.example.engine.DroneTelemetry
import com.example.engine.FlightSettings
import com.example.engine.FlightSpeedMode
import com.example.engine.FlightState
import com.example.engine.GeodeticMath
import com.example.engine.JoystickInput
import com.example.engine.PrecisionLandingTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DronePhysicsEngineTest {

    private fun flatGround(@Suppress("UNUSED_PARAMETER") lat: Double, @Suppress("UNUSED_PARAMETER") lng: Double): Float = 152f

    private fun simulateSeconds(
        engine: DronePhysicsEngine,
        initial: DroneTelemetry,
        joystick: JoystickInput,
        settings: FlightSettings,
        seconds: Float
    ): DroneTelemetry {
        var state = initial
        val dt = 1f / 60f
        val steps = (seconds / dt).toInt()
        repeat(steps) {
            state = engine.step(state, joystick, settings, dt, ::flatGround).first
        }
        return state
    }

    @Test
    fun precisionLanding_fliesToCheckpointHouse_andDescendsToGround() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings()
        val joystick = JoystickInput()
        val start = DroneTelemetry(
            latitude = 27.6998,
            longitude = 83.4652,
            altitudeMeters = 30f,
            flightState = FlightState.HOVER,
            batteryPercent = 100f,
            yawDeg = 0f
        )
        val house = GeodeticMath.offsetByEnuMeters(
            start.latitude, start.longitude, northMeters = 0.0, eastMeters = 80.0
        )
        var state = engine.startPrecisionLanding(
            start,
            PrecisionLandingTarget(house.latitude, house.longitude, radiusMeters = 4f)
        )
        assertEquals(FlightState.LANDING, state.flightState)

        val dt = 1f / 60f
        repeat(110 * 60) {
            if (state.flightState == FlightState.DISARMED) return@repeat
            state = engine.step(state, joystick, settings, dt, ::flatGround).first
        }

        assertEquals("Guided landing should finish on the ground", FlightState.DISARMED, state.flightState)
        assertEquals(0f, state.altitudeMeters, 0.001f)
        val distanceToHouse = GeodeticMath.distanceMeters(
            state.latitude, state.longitude, house.latitude, house.longitude
        )
        assertTrue("Drone should land on the checkpoint house pad, was ${distanceToHouse}m away", distanceToHouse <= 4.5)
    }

    @Test
    fun pitchForward_atYawZero_movesNorth() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 0f)
        val airborne = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 15f, yawDeg = 0f)

        val after = simulateSeconds(engine, airborne, JoystickInput(pitch = 1f), settings, 2.0f)

        assertTrue("Expected latitude to increase when pitching forward at yaw=0", after.latitude > airborne.latitude + 0.0001)
        assertEquals(airborne.longitude, after.longitude, 0.00001)
        assertTrue("Expected positive ground speed", after.groundSpeedMs > 5f)
    }

    @Test
    fun pitchForward_atYaw90_movesEast() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 0f)
        val airborne = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 15f, yawDeg = 90f)

        val after = simulateSeconds(engine, airborne, JoystickInput(pitch = 1f), settings, 2.0f)

        assertTrue("Expected longitude to increase when pitching forward at yaw=90", after.longitude > airborne.longitude + 0.0001)
        assertEquals(airborne.latitude, after.latitude, 0.00001)
    }

    @Test
    fun pitchBackward_atYawZero_movesSouth() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 0f)
        val airborne = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 15f, yawDeg = 0f)

        val after = simulateSeconds(engine, airborne, JoystickInput(pitch = -1f), settings, 2.0f)

        assertTrue("Expected latitude to decrease when pitching backward at yaw=0", after.latitude < airborne.latitude - 0.0001)
    }

    @Test
    fun rollLeftAndRight_strafeSymmetrically() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 0f)
        val start = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 15f, yawDeg = 0f)

        val afterRight = simulateSeconds(engine, start, JoystickInput(roll = 1f), settings, 2.0f)
        val afterLeft = simulateSeconds(engine, start, JoystickInput(roll = -1f), settings, 2.0f)

        assertTrue("Roll right should increase longitude", afterRight.longitude > start.longitude + 0.0001)
        assertTrue("Roll left should decrease longitude", afterLeft.longitude < start.longitude - 0.0001)
        val dRight = afterRight.longitude - start.longitude
        val dLeft = start.longitude - afterLeft.longitude
        assertEquals(dRight, dLeft, 0.00001)
    }

    @Test
    fun throttleUpAndDown_climbsAndDescends() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 0f)
        val start = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 20f)

        val climbed = simulateSeconds(engine, start, JoystickInput(throttle = 1f), settings, 1.5f)
        assertTrue("Throttle up should climb", climbed.altitudeMeters > start.altitudeMeters + 3f)

        val descended = simulateSeconds(engine, climbed, JoystickInput(throttle = -1f), settings, 1.5f)
        assertTrue("Throttle down should descend", descended.altitudeMeters < climbed.altitudeMeters - 3f)
    }

    @Test
    fun stickArmingFromDisarmed_armsAndClimbs() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 0f)
        val disarmed = DroneTelemetry(flightState = FlightState.DISARMED, altitudeMeters = 0f)

        val after = simulateSeconds(engine, disarmed, JoystickInput(throttle = 0.85f), settings, 1.2f)

        assertTrue("Drone should arm and become airborne after holding throttle up", after.flightState.isAirborne)
        assertTrue("Drone should climb above 0.5m after stick-arming", after.altitudeMeters > 0.5f)
    }

    @Test
    fun takingOff_respondsToHorizontalStickImmediately() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 0f)
        val takingOff = engine.startTakeoff(DroneTelemetry(flightState = FlightState.DISARMED))

        val after = simulateSeconds(engine, takingOff, JoystickInput(pitch = 1f), settings, 1.5f)

        assertTrue("Drone should move forward even while TAKING_OFF", after.latitude > takingOff.latitude + 0.00005)
        assertTrue("Drone should still climb during TAKING_OFF", after.altitudeMeters > 2f)
    }

    @Test
    fun geofence_clampsDistanceToRadius() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(
            windSpeedMs = 0f,
            geofenceRadiusMeters = 100f,
            speedMode = FlightSpeedMode.SPORT,
            maxHorizontalSpeedMs = FlightSpeedMode.SPORT.horizontalSpeedMs
        )
        val start = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 20f, yawDeg = 0f)

        val after = simulateSeconds(engine, start, JoystickInput(pitch = 1f), settings, 12.0f)

        assertTrue("Geofence warning should trigger at boundary", after.geofenceWarning)
        assertTrue("Distance from home must not exceed geofence", after.distanceFromHomeMeters <= 100.1)
    }

    @Test
    fun speedModes_produceDistinctGroundSpeeds_andBoostAmplifies() {
        val start = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 20f, yawDeg = 0f)

        val cine = simulateSeconds(
            DronePhysicsEngine(),
            start,
            JoystickInput(pitch = 1f),
            FlightSettings(windSpeedMs = 0f, speedMode = FlightSpeedMode.CINE, maxHorizontalSpeedMs = 18f),
            2.5f
        )
        val hyper = simulateSeconds(
            DronePhysicsEngine(),
            start,
            JoystickInput(pitch = 1f),
            FlightSettings(windSpeedMs = 0f, speedMode = FlightSpeedMode.HYPER, maxHorizontalSpeedMs = 220f),
            2.5f
        )
        val sportBoost = simulateSeconds(
            DronePhysicsEngine(),
            start,
            JoystickInput(pitch = 1f, boostActive = true),
            FlightSettings(windSpeedMs = 0f, speedMode = FlightSpeedMode.SPORT, maxHorizontalSpeedMs = 48f),
            2.5f
        )

        assertTrue("Hyper mode should be far faster than Cine mode", hyper.groundSpeedMs > cine.groundSpeedMs + 100f)
        assertTrue("Boost should push Sport mode past 75 m/s", sportBoost.groundSpeedMs > 75f)
    }

    @Test
    fun hoverHold_hasZeroWindMicroDrift() {
        val engine = DronePhysicsEngine()
        val settings = FlightSettings(windSpeedMs = 5f)
        val hover = DroneTelemetry(flightState = FlightState.HOVER, altitudeMeters = 30f)

        val after = simulateSeconds(engine, hover, JoystickInput(), settings, 3.0f)

        assertEquals(hover.latitude, after.latitude, 0.000001)
        assertEquals(hover.longitude, after.longitude, 0.000001)
        assertEquals(0f, after.groundSpeedMs, 0.01f)
    }
}
