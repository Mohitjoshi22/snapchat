package com.example.snapchat.model

data class backendapi(
    val `data`: Data,
    val message: String,
    val statusCode: Int
)



data class Bounds(
    val northeast: Northeast,
    val southwest: Southwest
)

data class Data(
    val geocoded_waypoints: List<GeocodedWaypoint>,
    val routes: List<Route>,
    val status: String
)

data class Distance(
    val text: String,
    val value: Int
)


data class Duration(
    val text: String,
    val value: Int
)

data class Step(
    val distance: Distance,
    val duration: Duration,
    val end_location: EndLocation,
    val html_instructions: String,
    val maneuver: String,
    val polyline: Polyline,
    val start_location: StartLocation,
    val travel_mode: String
)

data class StartLocation(
    val lat: Double,
    val lng: Double
)

data class Southwest(
    val lat: Double,
    val lng: Double
)


data class Route(
    val bounds: Bounds,
    val copyrights: String,
    val legs: List<Leg>,
    val overview_polyline: OverviewPolyline,
    val summary: String,
    val warnings: List<Any?>,
    val waypoint_order: List<Any?>
)

data class Polyline(
    val points: String
)


data class OverviewPolyline(
    val points: String
)


data class Northeast(
    val lat: Double,
    val lng: Double
)

data class Leg(
    val distance: Distance,
    val duration: Duration,
    val end_address: String,
    val end_location: EndLocation,
    val start_address: String,
    val start_location: StartLocation,
    val steps: List<Step>,
    val traffic_speed_entry: List<Any?>,
    val via_waypoint: List<Any?>
)

data class GeocodedWaypoint(
    val geocoder_status: String,
    val place_id: String,
    val types: List<String>
)


data class EndLocation(
    val lat: Double,
    val lng: Double
)