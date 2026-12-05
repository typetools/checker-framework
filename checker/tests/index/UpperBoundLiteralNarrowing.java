// Test case for narrowing conversions of values whose upper-bound type is an exact literal.  A
// narrowing conversion can change the value, as in (char) -1, which is 65535.  The result must not
// have the literal type of the original value.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.UpperBoundLiteral;

public class UpperBoundLiteralNarrowing {
  void charOfNegative(int[] a) {
    // :: warning: [cast.unsafe]
    // :: warning: [cast.unsafe]
    char c = (char) -1;
    // c is 65535.
    // :: error: [assignment]
    @UpperBoundLiteral(-1) int minusOne = c;
    // :: error: [assignment]
    @LTLengthOf("#1") int i = c;
  }

  void charOfLarge() {
    // :: warning: [cast.unsafe]
    char c = (char) 70000;
    // c is 4464.
    // :: error: [assignment]
    @UpperBoundLiteral(70000) int notC = c;
  }

  void byteOfLarge() {
    byte b = (byte) 200;
    // b is -56.
    // :: error: [assignment]
    @UpperBoundLiteral(200) int notB = b;
  }

  void shortOfLarge() {
    int big = 70000;
    short s = (short) big;
    // s is 4464.
    // :: error: [assignment]
    @UpperBoundLiteral(70000) int notS = s;
  }

  // The parameters, unlike literals, give the Value Checker and the Lower Bound Checker no
  // reason to warn about the casts.
  void castToLiteralType(@UpperBoundLiteral(-1) int minusOne, @UpperBoundLiteral(5) int five) {
    // (char) minusOne is 65535, which @UpperBoundLiteral(-1) does not describe.
    // :: warning: [cast.unsafe]
    char c = (@UpperBoundLiteral(-1) char) minusOne;
    // (char) five is 5.
    char d = (@UpperBoundLiteral(5) char) five;
  }

  void assignmentNarrowing() {
    // An assignment narrows a constant only if the constant is representable in the target type,
    // so the narrowing keeps the literal type.
    char c = 5;
    @UpperBoundLiteral(5) int i = c;
    Character boxed = 5;
    @UpperBoundLiteral(5) int j = boxed;
  }

  void unchanged() {
    // A narrowing conversion that does not change the value keeps the literal type.
    @UpperBoundLiteral(5) int c = (char) 5;
    @UpperBoundLiteral(-1) int b = (byte) -1;
    @UpperBoundLiteral(-1) int s = (short) -1;
    long eight = 8;
    @UpperBoundLiteral(8) int i = (int) eight;
  }
}
