package com.example.campusnavigator;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptor;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.gms.maps.model.Polyline;
import com.google.android.gms.maps.model.PolylineOptions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

public class MapsActivity extends AppCompatActivity implements
        OnMapReadyCallback,
        TextToSpeech.OnInitListener,
        GoogleMap.InfoWindowAdapter {

    private GoogleMap mMap;
    private Spinner locationSpinner;
    private HashMap<String, CampusLocation> campusLocations;
    private HashMap<String, CampusLocation> markerLocationMap;
    private LatLng campusCenter;
    private static final int LOCATION_PERMISSION_REQUEST = 1;

    // Enhanced location tracking with BLINKING DOT
    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback locationCallback;
    private Location currentLocation;
    private Location lastLocation;
    private Marker currentLocationMarker;
    private Polyline currentPolyline;
    private Handler blinkHandler;
    private boolean isBlinking = false;
    private Runnable blinkRunnable;

    // TTS and navigation
    private TextToSpeech textToSpeech;
    private boolean ttsReady = false;
    private long lastDistanceAnnouncement = 0;
    private long lastDirectionAnnouncement = 0;

    // Navigation state
    private LatLng destinationLocation;
    private boolean isNavigating = false;

    private static final int LOCATION_UPDATE_INTERVAL = 2000;
    private static final int FASTEST_UPDATE_INTERVAL = 1000;
    private static final float ARRIVAL_DISTANCE = 15f;
    private static final long ANNOUNCEMENT_INTERVAL = 10000;
    private static final int BLINK_INTERVAL = 500; // Blink every 500ms
    private long arrivalStartTime = 0;
    private boolean isNearDestination = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_maps);

        markerLocationMap = new HashMap<>();
        blinkHandler = new Handler(Looper.getMainLooper());
        textToSpeech = new TextToSpeech(this, this);
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);

        initializeCampusLocations();

        SupportMapFragment mapFragment = (SupportMapFragment) getSupportFragmentManager()
                .findFragmentById(R.id.map);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }

        locationSpinner = findViewById(R.id.locationSpinner);
        setupLocationSpinner();
        setupLocationCallback();
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            int result = textToSpeech.setLanguage(Locale.US);
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e("TTS", "Language not supported");
            } else {
                ttsReady = true;
                textToSpeech.setSpeechRate(0.9f);
            }
        }
    }

    private void speak(String text) {
        if (ttsReady && textToSpeech != null) {
            textToSpeech.speak(text, TextToSpeech.QUEUE_ADD, null, "nav_" + System.currentTimeMillis());
        }
    }

    // BLINKING DOT ANIMATION
    private void startBlinking() {
        if (isBlinking || currentLocationMarker == null) return;

        isBlinking = true;
        blinkRunnable = new Runnable() {
            boolean alphaVisible = true;
            @Override
            public void run() {
                if (currentLocationMarker != null && isBlinking) {
                    // Toggle visibility for blinking effect
                    if (alphaVisible) {
                        currentLocationMarker.setAlpha(1.0f);
                    } else {
                        currentLocationMarker.setAlpha(0.3f);
                    }
                    alphaVisible = !alphaVisible;
                    blinkHandler.postDelayed(this, BLINK_INTERVAL);
                }
            }
        };
        blinkHandler.post(blinkRunnable);
    }

    private void stopBlinking() {
        isBlinking = false;
        blinkHandler.removeCallbacks(blinkRunnable);
        if (currentLocationMarker != null) {
            currentLocationMarker.setAlpha(1.0f);
        }
    }

    // InfoWindow methods (unchanged)
    @Override
    public View getInfoWindow(@NonNull Marker marker) { return null; }

    @Override
    public View getInfoContents(@NonNull Marker marker) {
        CampusLocation location = markerLocationMap.get(marker.getId());
        if (location == null) return null;

        View view = getLayoutInflater().inflate(R.layout.custom_info_window, null);
        ImageView imageView = view.findViewById(R.id.info_window_image);
        TextView titleView = view.findViewById(R.id.info_window_title);
        TextView descriptionView = view.findViewById(R.id.info_window_description);

        imageView.setImageResource(location.getImageResource());
        titleView.setText(location.getName());
        descriptionView.setText(location.getDescription());
        return view;
    }

    private void initializeCampusLocations() {
        campusLocations = new HashMap<>();
        campusCenter = new LatLng(29.0150, 77.7650);

        campusLocations.put("Main Gate", new CampusLocation(
                "Main Gate",
                new LatLng(29.0148, 77.7648),
                "Main entrance",
                R.drawable.main_gate));

        campusLocations.put("Library", new CampusLocation(
                "Library",
                new LatLng(29.0152, 77.7652),
                "Central Library",
                R.drawable.library));

        campusLocations.put("Cafeteria", new CampusLocation(
                "Cafeteria",
                new LatLng(29.0150, 77.7655),
                "Student cafeteria",
                R.drawable.cafeteria));

        campusLocations.put("Admin Block", new CampusLocation(
                "Admin Block",
                new LatLng(29.0154, 77.7650),
                "Admin offices",
                R.drawable.admin));

        campusLocations.put("Engineering Block", new CampusLocation(
                "Engineering Block",
                new LatLng(29.0156, 77.7658),
                "Engineering dept",
                R.drawable.engineering));

        campusLocations.put("Hostel Block A", new CampusLocation(
                "Hostel Block A",
                new LatLng(29.0145, 77.7652),
                "Student hostel",
                R.drawable.hostel));

        campusLocations.put("Sports Complex", new CampusLocation(
                "Sports Complex",
                new LatLng(29.0158, 77.7660),
                "Sports facilities",
                R.drawable.sports));

        campusLocations.put("Medical Center", new CampusLocation(
                "Medical Center",
                new LatLng(29.071253, 77.713909),
                "Campus clinic",
                R.drawable.medical));
    }

    private void setupLocationCallback() {
        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                if (locationResult == null) return;

                for (Location location : locationResult.getLocations()) {
                    if (location != null) {
                        lastLocation = currentLocation;
                        currentLocation = location;
                        updateCurrentLocationMarker();

                        if (isNavigating) {
                            checkNavigationProgress();
                        }
                    }
                }
            }
        };
    }



    private void checkNavigationProgress() {
        if (currentLocation == null || destinationLocation == null) return;

        LatLng currentLatLng = new LatLng(currentLocation.getLatitude(), currentLocation.getLongitude());
        float[] results = new float[3];

        Location.distanceBetween(
                currentLatLng.latitude, currentLatLng.longitude,
                destinationLocation.latitude, destinationLocation.longitude,
                results
        );

        float distanceToDestination = results[0];
        float bearingToDestination = results[1];
        float currentBearing = currentLocation.hasBearing() ? currentLocation.getBearing() : 0;

        // IMPROVED ARRIVAL DETECTION - NO MORE FALSE ARRIVALS
        if (distanceToDestination < 35f) {  // Increased from 15m to 35m
            if (!isNearDestination) {
                arrivalStartTime = System.currentTimeMillis();
                isNearDestination = true;
            }

            // Must be within 35m for 5 seconds to confirm arrival
            long timeNearDestination = System.currentTimeMillis() - arrivalStartTime;
            if (timeNearDestination > 5000) {  // 5 seconds confirmation
                speak("You have arrived at your destination!");
                isNavigating = false;
                stopBlinking();
                if (currentPolyline != null) currentPolyline.remove();
                isNearDestination = false;
                arrivalStartTime = 0;
                return;
            }
        } else {
            // Reset arrival timer if moving away
            isNearDestination = false;
            arrivalStartTime = 0;
        }

        // DISTANCE ANNOUNCEMENTS (only for distances > 50m)
        long currentTime = System.currentTimeMillis();
        if (distanceToDestination > 50 &&
                ((int)distanceToDestination % 100 < 20 ||
                        (currentTime - lastDistanceAnnouncement > ANNOUNCEMENT_INTERVAL))) {

            int meters = Math.round(distanceToDestination);
            speak(meters + " meters remaining");
            lastDistanceAnnouncement = currentTime;
        }

        // DIRECTION GUIDANCE (only when moving and far from destination)
        if (currentTime - lastDirectionAnnouncement > 5000 && distanceToDestination > 30) {
            float bearingDiff = Math.abs(normalizeBearing(bearingToDestination - currentBearing));
            String direction = getDirectionInstruction(bearingDiff, bearingToDestination, currentBearing);
            if (!direction.isEmpty()) {
                speak(direction);
                lastDirectionAnnouncement = currentTime;
            }
        }
    }


    private String getDirectionInstruction(float bearingDiff, float targetBearing, float currentBearing) {
        if (bearingDiff < 15) return "Go straight";
        else if (bearingDiff < 45) {
            return normalizeBearing(targetBearing - currentBearing) > 0 ? "Turn slightly right" : "Turn slightly left";
        } else if (bearingDiff < 90) {
            return normalizeBearing(targetBearing - currentBearing) > 0 ? "Turn right" : "Turn left";
        } else if (bearingDiff < 135) {
            return normalizeBearing(targetBearing - currentBearing) > 0 ? "Turn sharply right" : "Turn sharply left";
        }
        return "";
    }

    private float normalizeBearing(float bearing) {
        while (bearing >= 360) bearing -= 360;
        while (bearing < 0) bearing += 360;
        return bearing;
    }

    private void setupLocationSpinner() {
        List<String> locationNames = new ArrayList<>(campusLocations.keySet());
        locationNames.add(0, "Select destination");

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, locationNames);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        locationSpinner.setAdapter(adapter);

        locationSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position > 0) navigateToLocation(locationNames.get(position));
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        mMap = googleMap;
        mMap.getUiSettings().setZoomControlsEnabled(true);
        mMap.getUiSettings().setCompassEnabled(true);
        mMap.setInfoWindowAdapter(this);

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startLocationUpdates();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, LOCATION_PERMISSION_REQUEST);
        }

        mMap.moveCamera(CameraUpdateFactory.newLatLngZoom(campusCenter, 17f));
        mMap.setOnMapLongClickListener(latLng ->
                Toast.makeText(this, "Campus: " + latLng.latitude + ", " + latLng.longitude, Toast.LENGTH_LONG).show());

        addAllMarkers();
    }

    private void startLocationUpdates() {
        LocationRequest locationRequest = new LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY, LOCATION_UPDATE_INTERVAL)
                .setMinUpdateIntervalMillis(FASTEST_UPDATE_INTERVAL)
                .setMaxUpdateDelayMillis(3000)
                .build();

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper());
        }
    }

    // BLINKING GOOGLE MAPS-STYLE DOT MARKER
    private void updateCurrentLocationMarker() {
        if (currentLocation != null && mMap != null) {
            LatLng currentLatLng = new LatLng(currentLocation.getLatitude(), currentLocation.getLongitude());

            if (currentLocationMarker != null) {
                currentLocationMarker.remove();
            }

            // Create SMALL BLINKING BLUE DOT like Google Maps
            currentLocationMarker = mMap.addMarker(new MarkerOptions()
                    .position(currentLatLng)
                    .title("You are here")
                    .anchor(0.5f, 0.5f) // Center the dot
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
                    .zIndex(100));

            // Start blinking effect
            startBlinking();

            if (isNavigating) {
                mMap.animateCamera(CameraUpdateFactory.newLatLngZoom(currentLatLng, 18f));
            }
        }
    }

    private void addAllMarkers() {
        for (CampusLocation location : campusLocations.values()) {
            Marker marker = mMap.addMarker(new MarkerOptions()
                    .position(location.getLatLng())
                    .title(location.getName())
                    .snippet(location.getDescription())
                    .icon(BitmapDescriptorFactory.defaultMarker(getMarkerColor(location.getName()))));

            if (marker != null) markerLocationMap.put(marker.getId(), location);
        }
    }

    private float getMarkerColor(String locationName) {
        if (locationName.contains("Library")) return BitmapDescriptorFactory.HUE_BLUE;
        if (locationName.contains("Cafeteria")) return BitmapDescriptorFactory.HUE_ORANGE;
        if (locationName.contains("Admin")) return BitmapDescriptorFactory.HUE_RED;
        if (locationName.contains("Engineering")) return BitmapDescriptorFactory.HUE_GREEN;
        if (locationName.contains("Hostel")) return BitmapDescriptorFactory.HUE_VIOLET;
        if (locationName.contains("Sports")) return BitmapDescriptorFactory.HUE_YELLOW;
        if (locationName.contains("Medical")) return BitmapDescriptorFactory.HUE_CYAN;
        return BitmapDescriptorFactory.HUE_RED;
    }

    private void navigateToLocation(String locationName) {
        CampusLocation destination = campusLocations.get(locationName);
        if (destination != null && currentLocation != null) {
            LatLng origin = new LatLng(currentLocation.getLatitude(), currentLocation.getLongitude());
            destinationLocation = destination.getLatLng();

            isNavigating = true;
            lastDistanceAnnouncement = 0;
            lastDirectionAnnouncement = 0;

            drawCampusPath(origin, destinationLocation);

            float[] results = new float[1];
            Location.distanceBetween(origin.latitude, origin.longitude, destinationLocation.latitude, destinationLocation.longitude, results);
            speak("Walk " + Math.round(results[0]) + " meters to " + locationName);
        }
    }

    private void drawCampusPath(LatLng origin, LatLng destination) {
        if (currentPolyline != null) currentPolyline.remove();

        List<LatLng> points = createSmoothPath(origin, destination);
        currentPolyline = mMap.addPolyline(new PolylineOptions()
                .addAll(points).width(14).color(Color.BLUE).geodesic(true));

        LatLngBounds.Builder builder = new LatLngBounds.Builder();
        builder.include(origin).include(destination);
        mMap.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 100));
    }

    private List<LatLng> createSmoothPath(LatLng origin, LatLng destination) {
        List<LatLng> path = new ArrayList<>();
        double latDiff = destination.latitude - origin.latitude;
        double lngDiff = destination.longitude - origin.longitude;
        for (int i = 0; i <= 30; i++) {
            double ratio = (double) i / 30;
            path.add(new LatLng(origin.latitude + (latDiff * ratio), origin.longitude + (lngDiff * ratio)));
        }
        return path;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startLocationUpdates();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        blinkHandler.removeCallbacksAndMessages(null);
        stopBlinking();
        if (fusedLocationClient != null && locationCallback != null) {
            fusedLocationClient.removeLocationUpdates(locationCallback);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startLocationUpdates();
        }
    }

    @Override
    protected void onDestroy() {
        blinkHandler.removeCallbacksAndMessages(null);
        stopBlinking();
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
        }
        super.onDestroy();
    }

    private static class CampusLocation {
        private String name; private LatLng latLng; private String description; private int imageResource;
        CampusLocation(String name, LatLng latLng, String description, int imageResource) {
            this.name = name; this.latLng = latLng; this.description = description; this.imageResource = imageResource;
        }
        public String getName() { return name; }
        public LatLng getLatLng() { return latLng; }
        public String getDescription() { return description; }
        public int getImageResource() { return imageResource; }
    }
}
