package incognito.boot;

import incognito.Scope;

/**
 * Detects and substitutes sensitive spans locally, without approving or sending the result.
 * The caller owns the scope and must close it when the request or conversation ends.
 */
@FunctionalInterface
public interface Pseudonymizer {

    /**
     * Returns a candidate for local review. Unmatched text is preserved, including the
     * entire input if no spans matched. A match does not guarantee complete coverage.
     */
    Scope.ProtectedText protect(Scope scope, String text);
}
