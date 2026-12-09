/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import mia.parking.core.TariffSettlementPolicy;
import mia.parking.core.TariffSettlementPolicy.Tier;
import mia.parking.core.TariffSettlementPolicy.Unit;
import mia.parking.core.domain.AirportLayout;
import mia.parking.core.domain.AirportLayout.*;
import mia.parking.core.domain.FlightInfo;
import mia.parking.core.domain.ParkingSpaceCategory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/** Parses the portable airport configuration and validates its reference data. */
final class AirportXml {
    record Flight(String number, String terminal, String airline, Instant time, FlightInfo.Direction direction) { }
    record Pass(String id, Instant from, Instant until, BigDecimal monthlyAmount) { }
    record Member(String id, mia.parking.core.domain.UserCategory category, Instant from, Instant until) { }
    record Site(AirportLayout layout, Map<String, String> airlines, List<Flight> flights,
                List<Tier> rates, List<Pass> passes, List<Member> members) { }

    private AirportXml() { }

    static Site read(String xml) {
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            Element root = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
            if (!root.getTagName().equals("airport")) {
                throw new IllegalArgumentException("Expected an airport root element.");
            }
            List<Terminal> terminals = new ArrayList<>();
            List<Gate> gates = new ArrayList<>();
            List<Zone> zones = new ArrayList<>();
            List<Space> spaces = new ArrayList<>();
            Map<String, Map<String, Integer>> walks = new LinkedHashMap<>();
            Map<String, Map<String, Integer>> drives = new LinkedHashMap<>();
            Map<String, String> airlines = new LinkedHashMap<>();
            List<Flight> flights = new ArrayList<>();
            List<Tier> rates = new ArrayList<>();
            Map<String, Pass> passes = new LinkedHashMap<>();
            Map<String, Member> members = new LinkedHashMap<>();
            for (Element part : children(root)) {
                switch (part.getTagName()) {
                    case "terminal" -> terminals.add(new Terminal(attr(part, "id"), attr(part, "name")));
                    case "gate" -> gates.add(new Gate(attr(part, "id"), attr(part, "name"),
                            GateType.valueOf(attr(part, "type"))));
                    case "zone" -> {
                        String zone = attr(part, "id");
                        List<String> served = List.of(attr(part, "terminals").split("\\s+"));
                        zones.add(new Zone(zone, attr(part, "name"), served));
                        for (Element group : children(part)) {
                            if (!group.getTagName().equals("group")) {
                                throw new IllegalArgumentException("Unknown zone element " + group.getTagName());
                            }
                            String aisle = attr(group, "aisle");
                            int start = positive(group, "start");
                            int count = positive(group, "count");
                            int end = Math.addExact(start, count);
                            var category = ParkingSpaceCategory.valueOf(attr(group, "category"));
                            boolean longStay = bool(group, "longStay");
                            boolean accessible = bool(group, "accessible");
                            boolean charging = bool(group, "charging");
                            Map<String, Integer> walk = new LinkedHashMap<>();
                            Map<String, Integer> drive = new LinkedHashMap<>();
                            for (Element route : children(group)) {
                                switch (route.getTagName()) {
                                    case "walk" -> putUnique(walk, attr(route, "terminal"), positive(route, "metres"));
                                    case "drive" -> putUnique(drive, attr(route, "gate"), positive(route, "metres"));
                                    default -> throw new IllegalArgumentException("Unknown route " + route.getTagName());
                                }
                            }
                            for (int number = start; number < end; number++) {
                                String id = zone + "-" + aisle + String.format(java.util.Locale.ROOT, "%02d", number);
                                spaces.add(new Space(id, zone, aisle, Integer.toString(number), category,
                                        longStay, accessible, charging));
                                walks.put(id, walk);
                                drives.put(id, drive);
                            }
                        }
                    }
                    case "airline" -> putUnique(airlines, attr(part, "id"), attr(part, "name"));
                    case "flight" -> flights.add(new Flight(attr(part, "number"), attr(part, "terminal"),
                            attr(part, "airline"), Instant.parse(attr(part, "at")),
                            FlightInfo.Direction.valueOf(attr(part, "direction"))));
                    case "membership" -> {
                        String id = attr(part, "id");
                        Instant from = Instant.parse(attr(part, "from"));
                        Instant until = Instant.parse(attr(part, "until"));
                        var category = mia.parking.core.domain.UserCategory.valueOf(attr(part, "category"));
                        if (category == mia.parking.core.domain.UserCategory.OCCASIONAL
                                || category == mia.parking.core.domain.UserCategory.PROFESSIONAL_TRANSPORT
                                || !until.isAfter(from)) {
                            throw new IllegalArgumentException("Invalid membership " + id);
                        }
                        putUnique(members, id, new Member(id, category, from, until));
                    }
                    case "transportPass" -> {
                        String id = attr(part, "id");
                        Instant from = Instant.parse(attr(part, "from"));
                        Instant until = Instant.parse(attr(part, "until"));
                        BigDecimal monthly = new BigDecimal(attr(part, "monthlyAmount"));
                        if (!until.isAfter(from) || monthly.signum() <= 0 || monthly.scale() > 2
                                || monthly.precision() - monthly.scale() > 10) {
                            throw new IllegalArgumentException("Invalid transport pass term or monthly amount.");
                        }
                        putUnique(passes, id, new Pass(id, from, until, monthly));
                    }
                    case "rate" -> {
                        String unit = attr(part, "unit");
                        BigDecimal amount = new BigDecimal(attr(part, "amount"));
                        if (!List.of("HOUR", "DAY", "WEEK").contains(unit) || amount.signum() < 0
                                || amount.scale() > 2 || amount.precision() - amount.scale() > 10) {
                            throw new IllegalArgumentException("Invalid rate " + unit);
                        }
                        rates.add(new Tier(Unit.valueOf(unit), positive(part, "through"), amount));
                    }
                    default -> throw new IllegalArgumentException("Unknown airport element " + part.getTagName());
                }
            }
            if (terminals.isEmpty() || zones.isEmpty() || gates.isEmpty() || spaces.isEmpty()) {
                throw new IllegalArgumentException("At least one terminal, zone, gate and space is required.");
            }
            new TariffSettlementPolicy(rates, passes.values().stream().findFirst()
                    .map(Pass::monthlyAmount).orElse(BigDecimal.ZERO), (entry, at) -> false);
            if (passes.values().stream().map(Pass::monthlyAmount).distinct().count() > 1) {
                throw new IllegalArgumentException("All transport passes in one airport must use the same monthly rate.");
            }
            if (passes.keySet().stream().anyMatch(members::containsKey)) {
                throw new IllegalArgumentException("A membership ID cannot identify two subscription types.");
            }
            for (Flight flight : flights) {
                if (!airlines.containsKey(flight.airline())
                        || terminals.stream().noneMatch(terminal -> terminal.id().equals(flight.terminal()))) {
                    throw new IllegalArgumentException("Invalid airline or terminal for flight " + flight.number());
                }
            }
            var layout = new AirportLayout(attr(root, "id"), attr(root, "name"), terminals, zones, gates,
                    spaces, walks, drives, Map.of(), List.of());
            return new Site(layout, airlines, flights, rates, List.copyOf(passes.values()),
                    List.copyOf(members.values()));
        } catch (Exception failure) {
            throw new IllegalArgumentException("Invalid airport XML: " + failure.getMessage(), failure);
        }
    }

    private static <T> void putUnique(Map<String, T> map, String key, T value) {
        if (map.putIfAbsent(key, value) != null) {
            throw new IllegalArgumentException("Duplicate reference " + key);
        }
    }

    private static List<Element> children(Element parent) {
        List<Element> elements = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                elements.add(element);
            }
        }
        return elements;
    }

    private static String attr(Element element, String name) {
        String value = element.getAttribute(name).trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException(element.getTagName() + " requires " + name);
        }
        return value;
    }

    private static int positive(Element element, String name) {
        int value = Integer.parseInt(attr(element, name));
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive.");
        }
        return value;
    }

    private static boolean bool(Element element, String name) {
        return switch (element.getAttribute(name)) {
            case "", "false" -> false;
            case "true" -> true;
            default -> throw new IllegalArgumentException(name + " must be true or false.");
        };
    }
}
