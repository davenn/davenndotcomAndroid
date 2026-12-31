package com.davenn.travelbuddy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Picks the flight that fits what the phone saw, from OpenSky's list for the route. */
final class Matcher {
    private static final long SLACK = 20 * 60; // seconds

    static final class Seen {
        final String callsign, from, to; // ICAO airports, null when OpenSky could not tell
        final long first, last;          // Unix seconds

        Seen(String callsign, String from, String to, long first, long last) {
            this.callsign = callsign == null ? "" : callsign.trim();
            this.from = from; this.to = to; this.first = first; this.last = last;
        }

        String number() {
            String[] a = AIRLINES.get(callsign.substring(0, 3));
            String n = callsign.substring(3);
            return a == null ? callsign : a[0] + " " + n.replaceFirst("^0+(?=\\d)", "");
        }

        String airline() {
            String[] a = AIRLINES.get(callsign.substring(0, 3));
            return a == null ? "" : a[1];
        }
    }

    static final class Result {
        final List<Seen> options;
        /** True when there is one option and nothing about it was guessed. */
        final boolean sure;

        Result(List<Seen> options, boolean sure) { this.options = options; this.sure = sure; }
    }

    private Matcher() {}

    static Result match(String from, String to, long winStart, long winEnd, List<Seen> seen) {
        Map<String, Seen> exact = new LinkedHashMap<>(), partial = new LinkedHashMap<>();
        for (Seen s : seen) {
            if (!s.callsign.matches("[A-Z]{3}[0-9][0-9A-Z]*")) continue; // private planes
            if (s.first < winStart - SLACK || s.last > winEnd + SLACK || s.last <= s.first) continue;
            boolean f = from.equals(s.from), t = to.equals(s.to);
            if (f && t) exact.put(s.callsign, s);
            else if ((f && s.to == null) || (t && s.from == null)) partial.put(s.callsign, s);
        }
        if (!exact.isEmpty()) return new Result(new ArrayList<>(exact.values()), exact.size() == 1);
        return new Result(new ArrayList<>(partial.values()), false);
    }

    private static final Map<String, String[]> AIRLINES = new HashMap<>();
    static {
        String[] list = {
            "AAL|AA|American", "DAL|DL|Delta", "UAL|UA|United", "SWA|WN|Southwest", "AAY|G4|Allegiant",
            "ASA|AS|Alaska", "JBU|B6|JetBlue", "FFT|F9|Frontier", "NKS|NK|Spirit", "HAL|HA|Hawaiian",
            "SCX|SY|Sun Country", "MXY|MX|Breeze", "VXP|XP|Avelo", "SKW|OO|SkyWest", "RPA|YX|Republic",
            "ENY|MQ|Envoy Air", "EDV|9E|Endeavor Air", "JIA|OH|PSA Airlines", "PDT|PT|Piedmont",
            "ASH|YV|Mesa", "GJS|G7|GoJet", "QXE|QX|Horizon Air", "UCA|C5|CommuteAir", "AWI|ZW|Air Wisconsin",
            "ACA|AC|Air Canada", "WJA|WS|WestJet", "JZA|QK|Jazz", "ROU|RV|Air Canada Rouge", "POE|PD|Porter",
            "AMX|AM|Aeromexico", "VOI|Y4|Volaris", "VIV|VB|Viva", "CMP|CM|Copa", "AVA|AV|Avianca",
            "BAW|BA|British Airways", "VIR|VS|Virgin Atlantic", "EIN|EI|Aer Lingus", "ICE|FI|Icelandair",
            "DLH|LH|Lufthansa", "AFR|AF|Air France", "KLM|KL|KLM", "SWR|LX|Swiss", "AUA|OS|Austrian",
            "IBE|IB|Iberia", "TAP|TP|TAP Air Portugal", "SAS|SK|SAS", "FIN|AY|Finnair", "THY|TK|Turkish",
            "RYR|FR|Ryanair", "EZY|U2|easyJet", "VLG|VY|Vueling", "WZZ|W6|Wizz Air",
            "UAE|EK|Emirates", "QTR|QR|Qatar Airways", "ETD|EY|Etihad", "JAL|JL|Japan Airlines", "ANA|NH|ANA",
            "KAL|KE|Korean Air", "AAR|OZ|Asiana", "CPA|CX|Cathay Pacific", "SIA|SQ|Singapore Airlines",
            "QFA|QF|Qantas", "ANZ|NZ|Air New Zealand", "LAN|LA|LATAM", "TAM|JJ|LATAM Brasil"
        };
        for (String s : list) {
            String[] a = s.split("\\|");
            AIRLINES.put(a[0], new String[] {a[1], a[2]});
        }
    }
}
