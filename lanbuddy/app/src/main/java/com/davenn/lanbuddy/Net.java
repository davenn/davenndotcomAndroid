package com.davenn.lanbuddy;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Finds the local networks (hotspot or Wi-Fi) that guests could be on. */
final class Net {
    private Net() {}

    static final class Link {
        final NetworkInterface nif;
        final Inet4Address address;
        final int prefix;

        Link(NetworkInterface nif, Inet4Address address, int prefix) {
            this.nif = nif;
            this.address = address;
            this.prefix = prefix;
        }

        /** Changes when the interface is recreated, even with the same name. */
        String key() {
            return nif.getName() + "#" + nif.getIndex() + "/" + address.getHostAddress();
        }

        boolean contains(InetAddress other) {
            if (!(other instanceof Inet4Address)) return false;
            int mask = prefix == 0 ? 0 : -1 << (32 - prefix);
            return (toInt(address) & mask) == (toInt(other) & mask);
        }
    }

    static int toInt(InetAddress a) {
        byte[] b = a.getAddress();
        return (b[0] & 255) << 24 | (b[1] & 255) << 16 | (b[2] & 255) << 8 | (b[3] & 255);
    }

    /** Cellular, VPN and virtual interfaces: guests are never on these. */
    static boolean isGuestInterface(String name) {
        String[] skip = {"rmnet", "ccmni", "v4-", "clat", "tun", "ppp", "ipsec", "dummy", "pdp", "lo"};
        for (String s : skip) if (name.startsWith(s)) return false;
        return true;
    }

    static List<Link> links() {
        List<Link> out = new ArrayList<>();
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                try {
                    if (!nif.isUp() || nif.isLoopback() || !isGuestInterface(nif.getName())) continue;
                    for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
                        if (ia != null && ia.getAddress() instanceof Inet4Address) {
                            out.add(new Link(nif, (Inet4Address) ia.getAddress(), ia.getNetworkPrefixLength()));
                        }
                    }
                } catch (java.io.IOException ignored) {
                    // The interface vanished while we were looking at it.
                }
            }
        } catch (java.io.IOException | NullPointerException ignored) {
            // No interfaces at all.
        }
        return out;
    }
}
