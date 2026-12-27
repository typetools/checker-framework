// Test case for a prefix decrement of a byte, short, or char, whose narrowed result might wrap
// around to the type's maximum value.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.Positive;

public class DecrementWrap {
  @LTLengthOf("#2") char decrementChar(@LTLengthOf("#2") char c, int[] a) {
    // If c is 0, then --c is 65535.
    // :: error: [unary.decrement] :: error: [return]
    return --c;
  }

  @LTLengthOf("#2") char decrementPositiveChar(@Positive @LTLengthOf("#2") char c, int[] a) {
    // The decrement cannot wrap around, but if c is 1, then --c is 0, which is not @Positive.
    // :: error: [unary.decrement]
    return --c;
  }

  @LTLengthOf("#2") byte decrementByte(@LTLengthOf("#2") byte b, int[] a) {
    // If b is -128, then --b is 127.
    // :: error: [unary.decrement] :: error: [return]
    return --b;
  }

  @LTLengthOf("#2") short decrementShort(@LTLengthOf("#2") short s, int[] a) {
    // If s is -32768, then --s is 32767.
    // :: error: [unary.decrement] :: error: [return]
    return --s;
  }

  @LTLengthOf("#2") char decrementCharStatement(@LTLengthOf("#2") char c, int[] a) {
    // :: error: [unary.decrement]
    --c;
    return c;
  }

  @LTLengthOf("#2") char postfixDecrementChar(@LTLengthOf("#2") char c, int[] a) {
    // :: error: [unary.decrement]
    c--;
    return c;
  }

  @LTLengthOf("#2") int decrementInt(@LTLengthOf("#2") int i, int[] a) {
    return --i;
  }
}
