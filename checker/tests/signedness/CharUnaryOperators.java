import org.checkerframework.checker.signedness.qual.SignedPositive;

// Unary numeric promotion widens a char to an @SignedPositive int.  Unary plus preserves the
// value, but negation and complement can produce a negative int, as in ~(char) 1 == -2.
public class CharUnaryOperators {

  @SignedPositive int primitivePlus(char c) {
    return +c;
  }

  @SignedPositive int primitiveMinus(char c) {
    // :: error: [return]
    return -c;
  }

  @SignedPositive int primitiveComplement(char c) {
    // :: error: [return]
    return ~c;
  }

  @SignedPositive int boxedPlus(Character c) {
    return +c;
  }

  @SignedPositive int boxedMinus(Character c) {
    // :: error: [return]
    return -c;
  }

  @SignedPositive int boxedComplement(Character c) {
    // :: error: [return]
    return ~c;
  }

  <T extends Character> @SignedPositive int typeVarPlus(T c) {
    return +c;
  }

  <T extends Character> @SignedPositive int typeVarMinus(T c) {
    // :: error: [return]
    return -c;
  }

  <T extends Character> @SignedPositive int typeVarComplement(T c) {
    // :: error: [return]
    return ~c;
  }

  void assignment() {
    char c = 1;
    // :: error: [assignment]
    @SignedPositive int bad = ~c;
  }

  // The Value Checker proves that these negations are non-negative.

  @SignedPositive int minusZeroLiteral() {
    return -(char) 0;
  }

  void minusZeroVariable() {
    char c = 0;
    @SignedPositive int ok = -c;
  }
}
