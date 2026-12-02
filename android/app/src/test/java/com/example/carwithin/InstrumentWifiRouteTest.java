package com.example.carwithin;

import org.junit.Test;
import java.net.Inet4Address;
import java.net.InetAddress;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class InstrumentWifiRouteTest {
    @Test public void narrowHotspotSubnetUsesAnAddressInsideThePrefix() throws Exception {
        assertEquals("192.168.43.129", fallback("192.168.43.150", 25).getHostAddress());
        assertEquals("192.168.43.17", fallback("192.168.43.22", 28).getHostAddress());
    }

    @Test public void fallbackAvoidsSendingToThePhonesOwnAddress() throws Exception {
        assertEquals("192.168.43.1", fallback("192.168.43.2", 24).getHostAddress());
        assertEquals("192.168.43.2", fallback("192.168.43.1", 24).getHostAddress());
        assertNull(fallback("192.168.43.1", 32));
    }

    @Test public void instrumentAddressMustBeAnEligibleHostInTheLocalSubnet() throws Exception {
        Inet4Address local = ipv4("192.168.43.150");
        Inet4Address inside = ipv4("192.168.43.129");
        Inet4Address outside = ipv4("192.168.43.1");
        assertTrue(InstrumentWifiRoute.usable(local, 25, inside));
        assertFalse(InstrumentWifiRoute.usable(local, 25, outside));
        assertTrue(InstrumentWifiRoute.usable(local, 0, outside));
        assertFalse(InstrumentWifiRoute.usable(local, 32, inside));
        assertFalse(InstrumentWifiRoute.usable(local, 25, local));
    }

    private Inet4Address fallback(String local, int prefix) throws Exception {
        return InstrumentWifiRoute.fallbackAddress(ipv4(local), prefix);
    }

    private Inet4Address ipv4(String address) throws Exception {
        return (Inet4Address) InetAddress.getByName(address);
    }
}
