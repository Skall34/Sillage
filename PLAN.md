# Sillage Android App Plan

## Goal

Create an Android sailing-navigation app with a live instruments screen and a
map screen using OpenSeaMap.

## Assumptions

- Build a native Android app in Kotlin.
- Read speed and position from Android location updates; derive heading from
  the device compass when available.
- Show clear permission and sensor/location-unavailable states rather than
  presenting stale values as current.
- Display the OpenSeaMap website in an in-app map screen.

## Implementation steps

- [x] Establish the Android project structure and a minimal app entry point.
- [x] Add navigation between an instruments screen and a map screen.
- [x] Implement live speed and heading presentation, including runtime location
  permission handling and unavailable states.
- [x] Embed OpenSeaMap in the map screen and handle loading/network errors.
- [x] Add focused tests and run the Android build checks.
- [x] Run tests and build an unsigned release APK on published releases or
  manual workflow dispatch.

The local unit tests and debug/release APK builds pass with the Gradle wrapper.

## Initial scope

The first increment is a usable two-screen app foundation. It does not include
route planning, offline charts, waypoint management, or safety-critical
navigation guidance.
