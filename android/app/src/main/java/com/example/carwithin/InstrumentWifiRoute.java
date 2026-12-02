package com.example.carwithin;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Build;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;

record InstrumentWifiRoute(Network network, Inet4Address local, Inet4Address remote) {
    enum Decision {
        NO_WIFI("系统没有可用的 Wi-Fi 网络"), NO_LINK_PROPERTIES("Wi-Fi 链路属性还未就绪"),
        NO_IPV4("Wi-Fi 没有 IPv4 地址"), LINK_LOCAL_ONLY("只有链路本地 IPv4 地址"),
        MANUAL_ADDRESS_REJECTED("手填地址不可用或与手机不在同一子网"),
        NO_INSTRUMENT_ADDRESS("网关、DHCP 和推算地址均不可用"),
        MANUAL("手填地址"), GATEWAY("默认网关"), DHCP("DHCP 服务地址"), FALLBACK("按子网推算地址");

        final String detail;

        Decision(String detail) { this.detail = detail; }
    }

    record Selection(InstrumentWifiRoute route, Decision decision) {}

    static Selection fromWifi(Context context, String address) throws UnknownHostException {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Decision failure = Decision.NO_WIFI;
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            LinkProperties links = manager.getLinkProperties(network);
            Selection selection = links == null ? new Selection(null, Decision.NO_LINK_PROPERTIES) : fromNetwork(network, links, address);
            if (selection.route() != null) return selection;
            if (selection.decision().ordinal() > failure.ordinal()) failure = selection.decision();
        }
        return new Selection(null, failure);
    }

    static Selection fromNetwork(Network network, LinkProperties links, String address) throws UnknownHostException {
        String value = address.trim();
        Inet4Address specified = value.isEmpty() ? null : parseAddress(value);
        Decision failure = Decision.NO_IPV4;
        for (LinkAddress link : links.getLinkAddresses()) {
            if (!(link.getAddress() instanceof Inet4Address local)) continue;
            if (local.isLinkLocalAddress()) {
                if (failure == Decision.NO_IPV4) failure = Decision.LINK_LOCAL_ONLY;
                continue;
            }
            int prefixLength = link.getPrefixLength();
            if (specified != null) {
                if (usable(local, prefixLength, specified)) return new Selection(new InstrumentWifiRoute(network, local, specified), Decision.MANUAL);
                failure = Decision.MANUAL_ADDRESS_REJECTED;
                continue;
            }
            for (RouteInfo route : links.getRoutes()) {
                if (route.isDefaultRoute() && route.getGateway() instanceof Inet4Address gateway && usable(local, prefixLength, gateway)) {
                    return new Selection(new InstrumentWifiRoute(network, local, gateway), Decision.GATEWAY);
                }
            }
            Inet4Address dhcp = Build.VERSION.SDK_INT >= 30 ? links.getDhcpServerAddress() : null;
            if (usable(local, prefixLength, dhcp)) return new Selection(new InstrumentWifiRoute(network, local, dhcp), Decision.DHCP);
            Inet4Address fallback = fallbackAddress(local, prefixLength);
            if (usable(local, prefixLength, fallback)) return new Selection(new InstrumentWifiRoute(network, local, fallback), Decision.FALLBACK);
            failure = Decision.NO_INSTRUMENT_ADDRESS;
        }
        return new Selection(null, failure);
    }

    static boolean usable(Inet4Address local, int prefixLength, Inet4Address address) {
        if (address == null || address.isAnyLocalAddress() || address.isMulticastAddress() || local.equals(address)) {
            return false;
        }
        int mask = prefixMask(prefixLength);
        int localNetwork = ByteBuffer.wrap(local.getAddress()).getInt() & mask;
        return (ByteBuffer.wrap(address.getAddress()).getInt() & mask) == localNetwork;
    }

    static Inet4Address fallbackAddress(Inet4Address local, int prefixLength) throws UnknownHostException {
        if (prefixLength < 1 || prefixLength > 30) return null;
        int address = ByteBuffer.wrap(local.getAddress()).getInt();
        int mask = prefixMask(prefixLength);
        int network = address & mask;
        int preferred = (address & 0xFFFFFF00) | 1;
        if ((preferred & mask) != network || preferred == (network | ~mask) || preferred == address) preferred = network + 1;
        if (preferred == address) preferred++;
        return (Inet4Address) InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(preferred).array());
    }

    private static int prefixMask(int prefixLength) {
        return prefixLength == 0 ? 0 : -1 << (Integer.SIZE - prefixLength);
    }

    private static Inet4Address parseAddress(String address) throws UnknownHostException {
        String[] octets = address.split("\\.", -1);
        byte[] bytes = new byte[4];
        if (octets.length != bytes.length) throw new IllegalArgumentException("请输入有效的 IPv4 仪表地址");
        for (int i = 0; i < bytes.length; i++) {
            if (!octets[i].matches("[0-9]{1,3}") || Integer.parseInt(octets[i]) > 255) {
                throw new IllegalArgumentException("请输入有效的 IPv4 仪表地址");
            }
            bytes[i] = (byte) Integer.parseInt(octets[i]);
        }
        Inet4Address parsed = (Inet4Address) InetAddress.getByAddress(bytes);
        if (parsed.isAnyLocalAddress() || parsed.isLoopbackAddress() || parsed.isMulticastAddress()) {
            throw new IllegalArgumentException("请输入有效的 IPv4 仪表地址");
        }
        return parsed;
    }
}
