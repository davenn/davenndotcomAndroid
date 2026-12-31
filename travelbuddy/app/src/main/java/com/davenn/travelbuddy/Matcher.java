package com.davenn.travelbuddy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Picks the flight that fits what the phone saw, from the flights on that route. */
final class Matcher {
    private static final long SLACK = 20 * 60; // seconds

    static final class Seen {
        final String number, airline; // "UA 389", "United"
        final long off, on;           // wheels up and down, Unix seconds; 0 while unknown

        /** Codes as the airline's two-character IATA code; codeshares like "UA5301". */
        Seen(String operator, String flight, List<String> codeshares, long off, long on) {
            String code = operator == null ? "" : operator, n = flight == null ? "" : flight;
            // A regional airline flies under a big one's name, which is what the ticket says.
            if (REGIONAL.contains(code)) {
                for (String c : codeshares) {
                    if (c.length() > 2 && SELLERS.contains(c.substring(0, 2))) {
                        code = c.substring(0, 2);
                        n = c.substring(2);
                        break;
                    }
                }
            }
            number = (code + " " + n).trim();
            String name = AIRLINES.get(code);
            airline = name == null ? "" : name;
            this.off = off;
            this.on = on;
        }
    }

    private Matcher() {}

    /** Every flight that left after the phone was last at one airport and landed before it was at the other. */
    static List<Seen> match(long lastSeen, long firstSeen, List<Seen> flights) {
        Map<String, Seen> fit = new LinkedHashMap<>();
        for (Seen s : flights) {
            if (s.number.isEmpty() || s.off <= 0 || s.on <= s.off) continue;
            if (s.off < lastSeen - SLACK || s.on > firstSeen + SLACK) continue;
            fit.put(s.number, s);
        }
        return new ArrayList<>(fit.values());
    }

    /** True while a flight that could be this one has left but has no landing time yet. */
    static boolean tooSoon(long lastSeen, long firstSeen, List<Seen> flights) {
        for (Seen s : flights) {
            if (s.on == 0 && s.off >= lastSeen - SLACK && s.off < firstSeen) return true;
        }
        return false;
    }

    private static final Set<String> SELLERS = new HashSet<>(Arrays.asList("AA", "DL", "UA", "AS", "AC", "WS"));
    private static final Set<String> REGIONAL = new HashSet<>(Arrays.asList(
            "OO", "YX", "MQ", "9E", "OH", "PT", "YV", "G7", "QX", "C5", "ZW", "QK"));
    private static final Map<String, String> AIRLINES = new HashMap<>();
    static {
        String[] list = {
            "AA|American", "DL|Delta", "UA|United", "WN|Southwest", "G4|Allegiant",
            "AS|Alaska", "B6|JetBlue", "F9|Frontier", "NK|Spirit", "HA|Hawaiian",
            "SY|Sun Country", "MX|Breeze", "XP|Avelo", "OO|SkyWest", "YX|Republic",
            "MQ|Envoy Air", "9E|Endeavor Air", "OH|PSA Airlines", "PT|Piedmont", "YV|Mesa",
            "G7|GoJet", "QX|Horizon Air", "C5|CommuteAir", "ZW|Air Wisconsin", "AC|Air Canada",
            "WS|WestJet", "QK|Jazz", "RV|Air Canada Rouge", "PD|Porter", "AM|Aeromexico",
            "Y4|Volaris", "VB|Viva", "CM|Copa", "AV|Avianca", "BA|British Airways",
            "VS|Virgin Atlantic", "EI|Aer Lingus", "FI|Icelandair", "LH|Lufthansa", "AF|Air France",
            "KL|KLM", "LX|Swiss", "OS|Austrian", "IB|Iberia", "TP|TAP Air Portugal",
            "SK|SAS", "AY|Finnair", "TK|Turkish", "FR|Ryanair", "U2|easyJet",
            "VY|Vueling", "W6|Wizz Air", "EK|Emirates", "QR|Qatar Airways", "EY|Etihad",
            "JL|Japan Airlines", "NH|ANA", "KE|Korean Air", "OZ|Asiana", "CX|Cathay Pacific",
            "SQ|Singapore Airlines", "QF|Qantas", "NZ|Air New Zealand", "LA|LATAM", "JJ|LATAM Brasil",
        };
        for (String s : list) AIRLINES.put(s.substring(0, 2), s.substring(3));
    }
}
