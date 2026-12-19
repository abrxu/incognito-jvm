package incognito.onnx;

import java.util.List;

import incognito.onnx.CasedWordPiece.Piece;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CasedWordPieceTests {

    @Test
    void prefersTheLongestPrefixAndKeepsContinuationIdsDistinct() {
        var tokenizer = new CasedWordPiece(List.of("ab", "a", "b", "##ab", "##a", "##b"));

        assertThat(tokenizer.encode("a ababb")).containsExactly(
                new Piece(1, 0, 1), new Piece(0, 2, 7), new Piece(3, 2, 7), new Piece(5, 2, 7));
    }

    @Test
    void discardsPartialMatchesWhenTheLastPieceCannotContinueTheWord() {
        var tokenizer = new CasedWordPiece(List.of("a", "##a", "b"));

        assertThat(tokenizer.encode("a aab b")).containsExactly(
                new Piece(0, 0, 1), new Piece(100, 2, 5), new Piece(2, 6, 7));
    }

    @Test
    void keepsSupplementaryCharactersWholeWhenBoundingTheSearch() {
        var tokenizer = new CasedWordPiece(List.of("a", "##🙂", "##b"));

        assertThat(tokenizer.encode("a🙂b")).containsExactly(
                new Piece(0, 0, 4), new Piece(1, 0, 4), new Piece(2, 0, 4));
    }
}
