package com.alma.mvp;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;

public final class AlmaLocationResolver {

    private AlmaLocationResolver() {}

    public static boolean authorized(Context context) {
        return context.checkSelfPermission(
            Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
            || context.checkSelfPermission(
            Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static Location recent(Context context) {

        if (!authorized(context)) return null;

        LocationManager manager = (LocationManager)
            context.getSystemService(Context.LOCATION_SERVICE);

        if (manager == null) return null;

        Location best = null;

        for (String provider : manager.getProviders(true)) {
            try {
                Location loc =
                    manager.getLastKnownLocation(provider);

                if (loc == null) continue;

                long age = SystemClock.elapsedRealtimeNanos()
                    - loc.getElapsedRealtimeNanos();

                if (age < 0 || age > 120000000000L)
                    continue;

                if (best == null ||
                    loc.getElapsedRealtimeNanos()
                    > best.getElapsedRealtimeNanos())
                    best = loc;

            } catch (RuntimeException ignored) {}
        }

        return best;
    }

    public static Location current(Context context) {

        if (!authorized(context)) return null;

        Location cached = recent(context);
        if (cached != null) return cached;

        if (android.os.Build.VERSION.SDK_INT < 30)
            return null;

        if (android.os.Looper.myLooper()
                == android.os.Looper.getMainLooper())
            return null;

        LocationManager manager = (LocationManager)
            context.getSystemService(Context.LOCATION_SERVICE);

        if (manager == null) return null;

        java.util.List<String> providers =
            new java.util.ArrayList<>(
                manager.getProviders(true));

        providers.remove(LocationManager.PASSIVE_PROVIDER);

        if (providers.isEmpty()) return null;

        java.util.concurrent.CountDownLatch ready =
            new java.util.concurrent.CountDownLatch(1);

        java.util.concurrent.atomic.AtomicInteger remaining =
            new java.util.concurrent.atomic.AtomicInteger(
                providers.size());

        java.util.concurrent.atomic.AtomicReference<Location> result =
            new java.util.concurrent.atomic.AtomicReference<>();

        java.util.List<android.os.CancellationSignal> signals =
            new java.util.ArrayList<>();

        try {
            for (String provider : providers) {

                android.os.CancellationSignal signal =
                    new android.os.CancellationSignal();

                signals.add(signal);

                try {
                    manager.getCurrentLocation(
                        provider, signal, Runnable::run,
                        location -> {
                            if (location != null) {
                                result.compareAndSet(null, location);
                                ready.countDown();
                            }

                            if (remaining.decrementAndGet() == 0)
                                ready.countDown();
                        });

                } catch (RuntimeException e) {
                    if (remaining.decrementAndGet() == 0)
                        ready.countDown();
                }
            }

            ready.await(10,
                java.util.concurrent.TimeUnit.SECONDS);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

        } finally {
            for (android.os.CancellationSignal signal : signals) {
                try {
                    signal.cancel();
                } catch (RuntimeException ignored) {}
            }
        }

        return authorized(context) ? result.get() : null;
    }


    public static String describeLocality(
            Context context, Location location) {

        if (!authorized(context) || location == null)
            return null;

        if (android.os.Looper.myLooper()
                == android.os.Looper.getMainLooper())
            return null;

        long age = SystemClock.elapsedRealtimeNanos()
            - location.getElapsedRealtimeNanos();

        if (age < 0 || age > 120000000000L)
            return null;

        if (!android.location.Geocoder.isPresent())
            return null;

        try {
            android.location.Geocoder geocoder =
                new android.location.Geocoder(
                    context, java.util.Locale.getDefault());

            java.util.List<android.location.Address> addresses;

            if (android.os.Build.VERSION.SDK_INT >= 33) {

                java.util.concurrent.CompletableFuture<
                    java.util.List<android.location.Address>> future =
                    new java.util.concurrent.CompletableFuture<>();

                geocoder.getFromLocation(
                    location.getLatitude(),
                    location.getLongitude(), 1,
                    new android.location.Geocoder.GeocodeListener() {
                        @Override
                        public void onGeocode(
                            java.util.List<android.location.Address> a) {
                            future.complete(a);
                        }

                        @Override
                        public void onError(String error) {
                            future.complete(null);
                        }
                    });

                addresses = future.get(5,
                    java.util.concurrent.TimeUnit.SECONDS);

            } else {
                return null;
            }

            if (!authorized(context)
                    || addresses == null
                    || addresses.isEmpty())
                return null;

            android.location.Address address =
                addresses.get(0);

            java.util.Set<String> parts =
                new java.util.LinkedHashSet<>();

            String[] values = {
                address.getLocality(),
                address.getAdminArea(),
                address.getCountryName()
            };

            for (String value : values) {
                if (value != null && !value.trim().isEmpty())
                    parts.add(value.trim());
            }

            return parts.isEmpty()
                ? null : String.join(", ", parts);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }


    public static String weatherHere(Context context) {

        Location loc = current(context);

        if (loc == null || !authorized(context))
            return "No pude verificar tu ubicacion actual.";

        long age = SystemClock.elapsedRealtimeNanos()
            - loc.getElapsedRealtimeNanos();

        if (age < 0 || age > 120000000000L)
            return "No pude obtener una ubicacion reciente.";

        return com.alma.mvp.alarm.AlmaWakeWeather
            .todaySummaryAt(
                loc.getLatitude(), loc.getLongitude());
    }

}
