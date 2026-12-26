package incognito;

import java.util.List;
import java.util.regex.Pattern;

final class IpAddressDetector implements Detector {

    private static final String OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|0?\\d?\\d)";
    private static final String DOT = "(?:\\.|\\[\\.\\])";
    private static final String IPV4 = OCTET + "(?:" + DOT + OCTET + "){3}";
    private static final String LABEL = "(?:(?:ip(?:v6)?|address|host|client|source|src|dst):)?";
    private static final String IPV6 = "[0-9a-f]{0,4}:[0-9a-f]{0,4}:[0-9a-f:]{0,37}";
    private static final Pattern ADDRESS = Pattern.compile("(?i)(?<![a-z0-9])(?<!\\d" + DOT + ")(?:"
            + IPV4 + "|(?<!:)" + LABEL + "(?<ipv6>" + IPV6 + ")(?<tail>(?<=:)" + IPV4 + ")?(?!:))"
            + "(?![a-z0-9]|" + DOT + "\\d)");

    @Override
    public List<Hit> detect(String text) {
        // IPv4 needs three dots (including [.] separators), IPv6 at least two colons.
        if (text.indexOf('.') == text.lastIndexOf('.') && text.indexOf(':') == text.lastIndexOf(':')) {
            return List.of();
        }
        return ADDRESS.matcher(text).results()
                .filter(match -> match.start("ipv6") < 0 || isIpv6(match.group("ipv6"), match.start("tail") >= 0))
                .map(match -> new Hit("IP_ADDRESS", Math.max(match.start(), match.start("ipv6")), match.end()))
                .toList();
    }

    private static boolean isIpv6(String candidate, boolean hasIpv4Tail) {
        if (hasIpv4Tail) {
            candidate += "0:0";
        }
        if (candidate.contains(":::")
                || candidate.startsWith(":") && !candidate.startsWith("::")
                || candidate.endsWith(":") && !candidate.endsWith("::")) {
            return false;
        }
        int compressed = candidate.indexOf("::");
        if (compressed != candidate.lastIndexOf("::")) {
            return false;
        }
        int groups = 0;
        for (String group : candidate.split(":")) {
            if (group.length() > 4) {
                return false;
            }
            if (!group.isEmpty()) {
                groups++;
            }
        }
        return compressed < 0 ? groups == 8 : groups < 8;
    }
}
