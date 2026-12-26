// An offset that is not a valid expression leads to an error message, not to a crash.

import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.SubstringIndexFor;

public class MalformedOffset {

  // :: error: [expression.unparsable]
  void unknownIdentifier(int[] a, @LTLengthOf(value = "#1", offset = "bad") int p) {}

  // The offset is outside the range of `int`.
  // :: error: [expression.unparsable]
  void outOfRange(int[] a, @LTLengthOf(value = "#1", offset = "99999999999") int p) {}

  void oneMalformedOffset(
      int[] a,
      int[] b,
      @LTLengthOf(
              value = {"#1", "#2"},
              offset = {"0", "bad"})
          // :: error: [expression.unparsable]
          int p) {}

  // :: error: [expression.unparsable]
  void substringIndex(String s, @SubstringIndexFor(value = "#1", offset = "bad") int p) {}

  // :: error: [expression.unparsable]
  int use(int[] a, @LTLengthOf(value = "#1", offset = "bad") int p, boolean b) {
    int q = p;
    if (b) {
      q = p + 1;
    }
    // :: error: [array.access.unsafe.high]
    // :: error: [array.access.unsafe.low]
    return a[q];
  }

  void client(int[] a, int i) {
    // The error is reported at the declaration of `unknownIdentifier`, not here.
    unknownIdentifier(a, i);
  }
}
