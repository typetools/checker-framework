import org.checkerframework.checker.index.qual.IndexFor;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.common.value.qual.DoubleVal;

// A cast to char preserves an upper bound only if the operand is non-negative.  For example, -1 is
// less than the length of every array, but (char) -1 is 65535.
public class CharCastUpperBound {
  int possiblyNegative(@LTLengthOf("#2") int i, int[] a) {
    // :: error: [array.access.unsafe.high.range]
    return a[(char) i];
  }

  int possiblyNegativeByte(@LTLengthOf("#2") byte b, int[] a) {
    // :: error: [array.access.unsafe.high.range]
    return a[(char) b];
  }

  int possiblyNegativeBoxed(@LTLengthOf("#2") Integer i, int[] a) {
    // :: error: [array.access.unsafe.high.range]
    return a[(char) (int) i];
  }

  int possiblyNegativeVariable(int i, int[] a) {
    if (i < a.length) {
      char c = (char) i;
      // :: error: [array.access.unsafe.high.range]
      return a[c];
    }
    return 0;
  }

  char possiblyNegativeCharAt(int i, String s) {
    if (i < s.length()) {
      // :: error: [argument]
      return s.charAt((char) i);
    }
    return 'a';
  }

  int possiblyNegativeLessThan(int i, @IndexFor("#3") int j, int[] a) {
    if (i < j) {
      // :: error: [array.access.unsafe.high.range]
      return a[(char) i];
    }
    return 0;
  }

  int nonNegative(@NonNegative @LTLengthOf("#2") int i, int[] a) {
    return a[(char) i];
  }

  int nonNegativeRefined(int i, int[] a) {
    if (i >= 0 && i < a.length) {
      return a[(char) i];
    }
    return 0;
  }

  int fromChar(@LTLengthOf("#2") char c, int[] a) {
    return a[(char) c];
  }

  // The value 0.5 makes the cast yield `@NonNegative char`.  If the cast yielded `@Positive char`,
  // then the Lower Bound Checker would issue a cast.unsafe warning, which is irrelevant here.
  void nonNegativeDouble(int limit, @DoubleVal({0.5, 100.5}) double d) {
    if (d < limit) {
      @LessThan("limit") char c = (char) d;
    }
  }

  void possiblyNegativeDouble(int limit, @DoubleVal({-1.0, 0.5}) double d) {
    if (d < limit) {
      // :: error: [assignment]
      @LessThan("limit") char c = (char) d;
    }
  }

  void unknownDouble(int limit, double d) {
    if (d < limit) {
      // :: error: [assignment]
      @LessThan("limit") char c = (char) d;
    }
  }
}
