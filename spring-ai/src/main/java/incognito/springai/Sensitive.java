package incognito.springai;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Classifies a String record component for a protected prompt or tool result.
 * The field target lets Kotlin propagate {@code @Sensitive} to components
 * of a {@code @JvmRecord}. Incognito reads only record components. Annotating
 * fields of an ordinary class does not provide automatic protection.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.RECORD_COMPONENT, ElementType.FIELD})
public @interface Sensitive {

    String value();
}
