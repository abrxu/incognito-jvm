package incognito;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class IpAddressTests {

    private final Detector detector = new IpAddressDetector();

    static Stream<Arguments> addresses() {
        return Stream.of(
                arguments("ip:", "2001:db8::17", "."),
                arguments("IPv6:", "::1", ""),
                arguments("ip=", "::ffff:192.0.2.1", ""),
                arguments("https://[", "::FFFF:192.0.2.254", "]:443/api"),
                arguments("🔌 ", "2001:0DB8:0000:0000:0000:0000:198.51.100.23", "/96"),
                arguments("address: ", "2001:db8::192[.]0[.]2[.]5", " today"),
                arguments("source ", "2001:0db8:0000:0000:0000:0000:0000:ffff", ";"),
                arguments("ip:", "192.0.2.41", ":8080"),
                arguments("origem ", "203[.]0[.]113[.]8", "."),
                arguments("from ", "0.0.0.0", "/0"));
    }

    @ParameterizedTest
    @MethodSource("addresses")
    void protectsWholeAddressWithoutConsumingLabelsPortsOrPunctuation(String prefix, String address, String suffix) {
        assertThat(detector.detect(prefix + address + suffix))
                .containsExactly(new Detector.Hit("IP_ADDRESS", prefix.length(), prefix.length() + address.length()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"08:10:42", "12:34", "id:123", "08:13:00:21:00:04", "example.org",
            "999.1.2.3", "192.0.2.256", "version 1.2.3.4.5", "build 1[.]2[.]3[.]4[.]5",
            "2001::db8::1", "2001:db8:::1", "12345:db8::1", "1:2:3:4:5:6:7:8:9",
            "1:2:3:4:5:6::192.0.2.1", "::ffff:192.0.2.256", "abc192.0.2.7xyz"})
    void skipsInvalidAddressesAndUnrelatedNumbers(String text) {
        assertThat(detector.detect(text)).isEmpty();
    }

    @Test
    void resumesAfterLongInvalidCandidates() {
        String prefix = "f:".repeat(50_000) + " ";
        assertThat(detector.detect(prefix + "192.0.2.1"))
                .containsExactly(new Detector.Hit("IP_ADDRESS", prefix.length(), prefix.length() + 9));
    }
}
