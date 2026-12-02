package com.example.carwithin;

import android.content.Context;
import android.net.Network;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;

import java.net.Inet4Address;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

record EasyConnEndpoint(int port, String packageName) {
    private static final String SERVICE_TYPE = "_EasyConn._tcp";

    static EasyConnEndpoint find(Context context, Network network, Inet4Address expected) throws InterruptedException {
        NsdManager manager = context.getSystemService(NsdManager.class);
        if (manager == null) return null;
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<EasyConnEndpoint> endpoint = new AtomicReference<>();
        NsdManager.DiscoveryListener discovery = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) {}
            @Override public void onDiscoveryStopped(String type) {}
            @Override public void onStopDiscoveryFailed(String type, int code) {}
            @Override public void onStartDiscoveryFailed(String type, int code) { finished.countDown(); }
            @Override public void onServiceLost(NsdServiceInfo info) {}
            @Override public void onServiceFound(NsdServiceInfo info) {
                if (finished.getCount() == 0) return;
                try {
                    manager.resolveService(info, new NsdManager.ResolveListener() {
                        @Override public void onResolveFailed(NsdServiceInfo service, int code) {}
                        @Override public void onServiceResolved(NsdServiceInfo result) {
                            if (!expected.equals(result.getHost())) return;
                            byte[] raw = result.getAttributes().get("packagename");
                            if (raw == null || raw.length == 0 || raw.length > 255 || result.getPort() < 1) return;
                            String pkg = new String(raw, StandardCharsets.UTF_8);
                            if (!pkg.matches("[A-Za-z0-9_.]+")) return;
                            endpoint.compareAndSet(null, new EasyConnEndpoint(result.getPort(), pkg));
                            finished.countDown();
                        }
                    });
                } catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
                    // Discovery is optional. The caller also tries the original fixed port.
                }
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 33 && network != null) {
                manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, network, Runnable::run, discovery);
            } else {
                manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery);
            }
            finished.await(4, TimeUnit.SECONDS);
            return endpoint.get();
        } catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
            return null;
        } finally {
            finished.countDown();
            try { manager.stopServiceDiscovery(discovery); }
            catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {}
        }
    }
}
