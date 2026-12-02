package com.example.carwithin

import org.junit.Assert.*
import org.junit.Test

class MotoPlayCodeTest {
    @Test fun carbitPairingDecodesSsidAndPasswordLocally() {
        val code = MotoPlayCode.parse("http://www.carbit.com.cn/pair?action=9&ssid=CFMOTO%2BA1&pwd=example%2B123&auth=wpa2-psk")
            as MotoPlayCode.Hotspot
        assertEquals("CFMOTO+A1", code.ssid)
        assertEquals("example+123", code.password)
        assertEquals(MotoPlayCode.Security.WPA2, code.security)
    }

    @Test fun wifiQrSupportsEscapedAndHiddenSsid() {
        val code = MotoPlayCode.parse("WIFI:T:WPA;S:CFMOTO\\;A1;P:example123;H:true;;") as MotoPlayCode.Hotspot
        assertEquals("CFMOTO;A1", code.ssid)
        assertTrue(code.hidden)
    }

    @Test fun reportsDirectAndPhoneHotspotSeparately() {
        assertEquals(MotoPlayCode.Direct, MotoPlayCode.parse("http://www.carbit.com.cn/pair?action=8&mac=00:11:22:33:44:55"))
        assertEquals(MotoPlayCode.PhoneHotspot, MotoPlayCode.parse("http://www.carbit.com.cn/pair?action=128&bm=001122334455"))
        assertEquals(MotoPlayCode.Unrecognized, MotoPlayCode.parse("https://www.carbit.com.cn/download"))
    }
}
