package incognito.boot;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.ObjectProvider;

final class MeterRegistries {

    private MeterRegistries() {}

    static MeterRegistry select(ObjectProvider<MeterRegistry> registries) {
        try {
            return registries.getIfUnique();
        }
        catch (NoUniqueBeanDefinitionException ambiguous) {
            // getIfUnique() still throws for competing primary registries.
            return null;
        }
    }
}
