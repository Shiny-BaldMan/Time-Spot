package com.timespot.app

import org.json.JSONArray

/**
 * HTML pages for the Google Maps JavaScript API shown inside WebViews.
 *
 * The API key comes from BuildConfig (local.properties → MAPS_API_KEY) and is never committed.
 * Capsule data is passed as a JSON literal and every value is HTML-escaped before it is
 * shown in an info window, so a friend's capsule title cannot inject script into the WebView.
 */
object MapHtml {
    /** Base URL used with loadDataWithBaseURL; also the referrer seen by Google Maps. */
    const val BASE_URL = "https://localhost"

    fun hasApiKey() = BuildConfig.MAPS_API_KEY.isNotBlank()

    private fun apiScript() =
        """<script async defer src="https://maps.googleapis.com/maps/api/js?key=${BuildConfig.MAPS_API_KEY}&callback=initMap"></script>"""

    /** Main map: current-location marker plus capsule markers. */
    fun mainMap(): String = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <style>html, body, #map { height: 100%; margin: 0; padding: 0; }</style>
            <script>
                let map;
                let marker;
                let isMapReady = false;
                let pendingLocation = null;
                let pendingCapsules = null;
                let capsuleMarkers = [];
                let infoWindow;

                function escapeHtml(value) {
                    return String(value == null ? "" : value).replace(/[&<>"']/g, function (c) {
                        return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c];
                    });
                }

                function initMap() {
                    const defaultLocation = { lat: 37.5665, lng: 126.9780 };
                    map = new google.maps.Map(document.getElementById("map"), { zoom: 15, center: defaultLocation });
                    marker = new google.maps.Marker({ position: defaultLocation, map: map, title: "현재 위치" });
                    infoWindow = new google.maps.InfoWindow();
                    isMapReady = true;
                    if (pendingLocation) {
                        updateMapLocation(pendingLocation.lat, pendingLocation.lng);
                        pendingLocation = null;
                    }
                    if (pendingCapsules) {
                        setCapsuleMarkers(pendingCapsules);
                        pendingCapsules = null;
                    }
                }

                function updateMapLocation(lat, lng) {
                    if (!isMapReady || !map) {
                        pendingLocation = { lat: lat, lng: lng };
                        return;
                    }
                    const position = { lat: lat, lng: lng };
                    map.setCenter(position);
                    if (marker) marker.setPosition(position);
                }

                // Receives an array of { title, place, lat, lng }.
                function setCapsuleMarkers(capsules) {
                    if (!isMapReady || !map) {
                        pendingCapsules = capsules;
                        return;
                    }
                    capsuleMarkers.forEach(function (m) { m.setMap(null); });
                    capsuleMarkers = [];
                    (capsules || []).forEach(function (cap) {
                        if (!cap.lat || !cap.lng) return;
                        const capMarker = new google.maps.Marker({
                            position: { lat: cap.lat, lng: cap.lng },
                            map: map,
                            title: String(cap.title || "")
                        });
                        capMarker.addListener("click", function () {
                            infoWindow.setContent(
                                '<div style="padding:6px;color:#000;font-family:sans-serif;">' +
                                '<strong style="font-size:14px;">' + escapeHtml(cap.title) + '</strong><br>' +
                                '<span style="font-size:12px;color:#555;">📍 ' + escapeHtml(cap.place) + '</span>' +
                                '</div>'
                            );
                            infoWindow.open(map, capMarker);
                        });
                        capsuleMarkers.push(capMarker);
                    });
                }
            </script>
            ${apiScript()}
        </head>
        <body><div id="map"></div></body>
        </html>
    """.trimIndent()

    /** Small preview map used to confirm where a capsule will be buried. */
    fun preview(lat: Double, lng: Double, accuracy: Double): String = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <style>html, body, #map { height: 100%; margin: 0; padding: 0; }</style>
            <script>
                function initMap() {
                    const point = { lat: $lat, lng: $lng };
                    const map = new google.maps.Map(document.getElementById("map"), {
                        center: point, zoom: 17, disableDefaultUI: true, zoomControl: true, gestureHandling: "greedy"
                    });
                    if ($accuracy > 0) {
                        new google.maps.Circle({
                            map: map, center: point, radius: $accuracy,
                            fillColor: "#3F6557", fillOpacity: 0.12,
                            strokeColor: "#3F6557", strokeOpacity: 0.35, strokeWeight: 1
                        });
                    }
                    new google.maps.Marker({ position: point, map: map, title: "캡슐을 묻을 위치", animation: google.maps.Animation.DROP });
                }
            </script>
            ${apiScript()}
        </head>
        <body><div id="map"></div></body>
        </html>
    """.trimIndent()

    /** JavaScript call that places capsule markers. JSON is a valid JS literal, so no string quoting is needed. */
    fun setMarkersScript(capsules: JSONArray) = "setCapsuleMarkers($capsules)"
}
